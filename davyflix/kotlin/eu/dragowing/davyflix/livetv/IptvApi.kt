package eu.dragowing.davyflix.livetv

import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.AuthScopeSnapshot
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.network.authScope
import org.siloserver.silo.network.resolveArtworkUrl
import java.time.Instant

// Client for the DavyFlix server's Live TV API (`/api/v2/iptv/*`, see
// docs/architecture/live-tv.md in DragoWing/DavyFlix). Requests go through the
// app's shared Ktor client pinned to the active server and profile, so the
// bearer token, profile headers and token refresh work as for every other call.
// Every IPTV source belongs to the active profile.

data class IptvProgramme(
    val title: String,
    val subtitle: String?,
    val description: String?,
    val category: String?,
    val startMs: Long,
    val endMs: Long,
    /** A picture of the programme; only DavyFlix Live channels have one. */
    val imageUrl: String? = null,
) {
    fun isOnAir(nowMs: Long): Boolean = nowMs in startMs until endMs

    fun progress(nowMs: Long): Float {
        val length = (endMs - startMs).coerceAtLeast(1L)
        return ((nowMs - startMs).toFloat() / length).coerceIn(0f, 1f)
    }
}

data class IptvChannel(
    val id: String,
    val number: Int,
    val name: String,
    val logoUrl: String?,
    val categoryId: String,
    val hasGuide: Boolean,
    val now: IptvProgramme?,
    val next: IptvProgramme?,
    /** Marked as a favourite by the active profile; the same list the web app shows. */
    val isFavorite: Boolean = false,
    /** A DavyFlix Live channel, built from the server's library ([LiveTvFeed] plays it). */
    val isLibrary: Boolean = false,
    /** The channel's own colour (`#rrggbb`), for behind its logo. */
    val color: String? = null,
) {
    /** Now and next as of [nowMs]: the server's "now" may have ended since the list loaded. */
    fun nowAndNext(nowMs: Long): Pair<IptvProgramme?, IptvProgramme?> {
        val current = now
        val following = next
        return when {
            current != null && current.endMs > nowMs -> current to following
            following != null && following.isOnAir(nowMs) -> following to null
            else -> null to (following?.takeIf { it.startMs > nowMs })
        }
    }
}

data class IptvCategory(
    val id: String,
    val name: String,
    val region: String?,
    val channelCount: Int,
)

data class IptvCategories(
    val items: List<IptvCategory>,
    val regions: List<String>,
)

data class IptvGuideRow(
    val channelId: String,
    val programmes: List<IptvProgramme>,
)

data class IptvGuide(
    val rows: List<IptvGuideRow>,
    val startMs: Long,
    val endMs: Long,
)

data class IptvStream(
    val channelId: String,
    val hlsUrl: String?,
    val tsUrl: String?,
    /** HLS of what aired in the last [timeshiftSeconds], filled while [tsUrl] plays. */
    val timeshiftUrl: String? = null,
    val timeshiftSeconds: Int = 0,
    /** A DavyFlix Live channel: no provider stream, the server's library plays. */
    val library: Boolean = false,
) {
    /** Rewinding needs the server to keep [tsUrl], so that one goes first then. */
    val prefersTs: Boolean get() = tsUrl != null && (hlsUrl == null || timeshiftUrl != null)

    fun url(ts: Boolean): String? = if (ts) tsUrl else hlsUrl
}

/** What a DavyFlix Live channel plays right now, and how far in it is. */
data class LiveOnAir(
    val onAir: Boolean,
    val programme: IptvProgramme?,
    val next: IptvProgramme?,
    val fileId: Int,
    val startPosition: Double,
    /** Until this answer changes, in milliseconds from now. */
    val untilInMs: Long,
)

data class IptvSource(
    val configured: Boolean,
    val kind: String?,
    val serverUrl: String?,
    val username: String?,
    val hasPassword: Boolean,
    val hasM3uUrl: Boolean,
    val m3uHost: String?,
    val hasXmltvUrl: Boolean,
    val xmltvHost: String?,
    val updatedAtMs: Long?,
)

/**
 * A source to save or test. A null secret is left out of the request, so the
 * server keeps the stored value; an empty [xmltvUrl] clears it (the provider's
 * own guide is used then).
 */
data class IptvSourceUpdate(
    val kind: String,
    val serverUrl: String = "",
    val username: String = "",
    val password: String? = null,
    val m3uUrl: String? = null,
    val xmltvUrl: String? = null,
)

data class IptvTestResult(
    val ok: Boolean,
    val message: String,
    val channelCount: Int,
    val categoryCount: Int,
    val hasGuide: Boolean,
    val accountStatus: String?,
    val expiresAtMs: Long?,
    val maxConnections: Int,
    val activeConnections: Int,
)

/** A failed IPTV call. [status] is the HTTP status, or 0 when there was no response. */
class IptvException(val status: Int, message: String) : Exception(message) {
    /** The profile has no IPTV source and no DavyFlix Live channel (409 capability_not_configured). */
    val notConfigured: Boolean get() = status == 409
}

object IptvApi {
    const val KIND_XTREAM = "xtream"
    const val KIND_M3U = "m3u"

    /** The guide endpoint accepts at most this many channels per request. */
    const val GUIDE_MAX_CHANNELS = 300

    /** The provider of the profile's own source did not answer the last channel list. */
    @Volatile
    var providerUnavailable: Boolean = false
        private set

    private val client: HttpClient get() = GlobalContext.get().get<HttpClient>()
    private val tokens: TokenManager get() = GlobalContext.get().get<TokenManager>()

    suspend fun source(): IptvSource = parseSource(call(HttpMethod.Get, "/api/v2/iptv/source").json)

    suspend fun saveSource(update: IptvSourceUpdate): IptvSource =
        parseSource(call(HttpMethod.Put, "/api/v2/iptv/source", body = update.toJson()).json)

    suspend fun deleteSource() {
        call(HttpMethod.Delete, "/api/v2/iptv/source")
    }

    /** Tests [update], or the stored source when it is null. Nothing is saved. */
    suspend fun testSource(update: IptvSourceUpdate?): IptvTestResult {
        val o = call(HttpMethod.Post, "/api/v2/iptv/source/test", body = update?.toJson()).json
        return IptvTestResult(
            ok = o.optBoolean("ok"),
            message = o.str("message").orEmpty(),
            channelCount = o.optInt("channel_count"),
            categoryCount = o.optInt("category_count"),
            hasGuide = o.optBoolean("has_guide"),
            accountStatus = o.str("account_status"),
            expiresAtMs = o.instant("expires_at"),
            maxConnections = o.optInt("max_connections"),
            activeConnections = o.optInt("active_connections"),
        )
    }

    suspend fun categories(): IptvCategories {
        val o = call(HttpMethod.Get, "/api/v2/iptv/categories").json
        val items = o.optJSONArray("items").objects().map { c ->
            IptvCategory(
                id = c.str("id").orEmpty(),
                name = c.str("name").orEmpty(),
                region = c.str("region")?.takeIf { it.isNotBlank() },
                channelCount = c.optInt("channel_count"),
            )
        }
        val regionArray = o.optJSONArray("regions")
        val regions = buildList {
            if (regionArray != null) {
                for (i in 0 until regionArray.length()) {
                    regionArray.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        return IptvCategories(items, regions)
    }

    /** All live channels of the active profile, with logos resolved to absolute URLs. */
    suspend fun channels(): List<IptvChannel> {
        val result = call(HttpMethod.Get, "/api/v2/iptv/channels")
        val serverUrl = result.scope.serverUrl
        providerUnavailable = result.json.optBoolean("provider_unavailable")
        return result.json.optJSONArray("items").objects().map { c ->
            IptvChannel(
                id = c.str("id").orEmpty(),
                number = c.optInt("number"),
                name = c.str("name").orEmpty(),
                logoUrl = c.str("logo_url")?.let { absolute(it, serverUrl) },
                categoryId = c.str("category_id").orEmpty(),
                hasGuide = c.optBoolean("has_guide"),
                now = c.optJSONObject("now")?.let { parseProgramme(it, serverUrl) },
                next = c.optJSONObject("next")?.let { parseProgramme(it, serverUrl) },
                isFavorite = c.optBoolean("is_favorite"),
                isLibrary = c.str("kind") == "library",
                color = c.str("color"),
            )
        }
    }

    suspend fun guide(channelIds: List<String>, hours: Int): IptvGuide {
        val ids = channelIds.take(GUIDE_MAX_CHANNELS)
        val result = call(
            HttpMethod.Get,
            "/api/v2/iptv/guide",
            query = mapOf("channel_ids" to ids.joinToString(","), "hours" to hours.coerceIn(1, 36).toString()),
        )
        val o = result.json
        val rows = o.optJSONArray("items").objects().map { row ->
            IptvGuideRow(
                channelId = row.str("channel_id").orEmpty(),
                programmes = row.optJSONArray("programmes").objects()
                    .mapNotNull { parseProgramme(it, result.scope.serverUrl) },
            )
        }
        val now = System.currentTimeMillis()
        return IptvGuide(
            rows = rows,
            startMs = o.instant("start") ?: now,
            endMs = o.instant("end") ?: (now + hours * 3_600_000L),
        )
    }

    /** Playable absolute URLs for [channelId]. They carry their own short-lived token. */
    suspend fun stream(channelId: String): IptvStream {
        val result = call(HttpMethod.Get, "/api/v2/iptv/channels/${encodePath(channelId)}/stream")
        val serverUrl = result.scope.serverUrl
        val o = result.json
        return IptvStream(
            channelId = o.str("channel_id") ?: channelId,
            hlsUrl = o.str("hls_url")?.takeIf { it.isNotBlank() }?.let { absolute(it, serverUrl) },
            tsUrl = o.str("ts_url")?.takeIf { it.isNotBlank() }?.let { absolute(it, serverUrl) },
            timeshiftUrl = o.str("timeshift_url")?.takeIf { it.isNotBlank() }?.let { absolute(it, serverUrl) },
            timeshiftSeconds = o.optInt("timeshift_seconds"),
        )
    }

    /**
     * What the DavyFlix Live channel [channelId] plays now, or with [upcoming]
     * what it plays next, as if that had just started.
     */
    suspend fun onAir(channelId: String, upcoming: Boolean = false): LiveOnAir {
        val query = if (upcoming) "?upcoming=true" else ""
        val result = call(HttpMethod.Get, "/api/v2/iptv/channels/${encodePath(channelId)}/on-air$query")
        val o = result.json
        val serverUrl = result.scope.serverUrl
        val until = o.instant("until")
        val serverTime = o.instant("server_time")
        return LiveOnAir(
            onAir = o.str("status") == "on_air",
            programme = o.optJSONObject("programme")?.let { parseProgramme(it, serverUrl) },
            next = o.optJSONObject("next")?.let { parseProgramme(it, serverUrl) },
            // Ids are strings on the wire; optInt reads those too.
            fileId = o.optInt("file_id"),
            startPosition = o.optDouble("start_position", 0.0),
            untilInMs = if (until != null && serverTime != null) (until - serverTime).coerceAtLeast(0L) else 60_000L,
        )
    }

    /**
     * Marks or unmarks a favourite channel. Favourites are stored on the server
     * per profile, so the web app and the other Android devices see them too.
     */
    suspend fun setFavorite(channelId: String, favorite: Boolean) {
        call(
            if (favorite) HttpMethod.Put else HttpMethod.Delete,
            "/api/v2/iptv/favorites/${encodePath(channelId)}",
        )
    }

    /**
     * The channel ids the active profile watched last, newest first; the same
     * list the web app shows. Empty on a server without this endpoint.
     */
    suspend fun recents(): List<String> {
        val o = try {
            call(HttpMethod.Get, "/api/v2/iptv/recent").json
        } catch (e: IptvException) {
            if (e.status == 404 || e.status == 405) return emptyList()
            throw e
        }
        return o.optJSONArray("items").objects().mapNotNull { it.str("channel_id")?.takeIf(String::isNotBlank) }
    }

    /** Records that [channelId] was watched, after it played a few seconds. */
    suspend fun markWatched(channelId: String) {
        call(HttpMethod.Put, "/api/v2/iptv/recent/${encodePath(channelId)}")
    }

    /** Empties the active profile's "Recent bekeken" list. */
    suspend fun clearRecents() {
        call(HttpMethod.Delete, "/api/v2/iptv/recent")
    }

    // --- plumbing ------------------------------------------------------------

    private class CallResult(val scope: AuthScopeSnapshot, val json: JSONObject)

    private suspend fun call(
        method: HttpMethod,
        path: String,
        body: JSONObject? = null,
        query: Map<String, String> = emptyMap(),
    ): CallResult {
        val scope = try {
            tokens.snapshotCurrentScope()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: throw IptvException(0, "Je bent niet aangemeld bij een DavyFlix-server.")

        val response: HttpResponse = try {
            client.request(scope.serverUrl.trimEnd('/') + path) {
                this.method = method
                authScope(scope)
                query.forEach { (key, value) -> parameter(key, value) }
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseException) {
            e.response
        } catch (e: Exception) {
            throw IptvException(0, "Geen verbinding met de server: ${e.message ?: e.javaClass.simpleName}")
        }

        val text = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }
        val status = response.status.value
        if (!response.status.isSuccess()) {
            throw IptvException(status, problemMessage(status, text))
        }
        val json = if (text.isBlank()) {
            JSONObject()
        } else {
            try {
                JSONObject(text)
            } catch (e: JSONException) {
                throw IptvException(status, "De server gaf een onverwacht antwoord.")
            }
        }
        return CallResult(scope, json)
    }

    private fun problemMessage(status: Int, text: String): String {
        val problem = try {
            JSONObject(text)
        } catch (e: JSONException) {
            null
        }
        val detail = problem?.str("detail")?.takeIf { it.isNotBlank() }
            ?: problem?.str("title")?.takeIf { it.isNotBlank() }
        return when {
            status == 409 -> "Er zijn nog geen zenders voor dit profiel."
            status == 401 -> "Je sessie is verlopen. Meld je opnieuw aan."
            status == 404 -> detail ?: "Niet gevonden op de server."
            status == 503 -> detail?.let { "Provider niet bereikbaar: $it" }
                ?: "De IPTV-provider of Live is nu niet bereikbaar. Probeer het zo opnieuw."
            detail != null -> detail
            else -> "Serverfout ($status)."
        }
    }

    private fun IptvSourceUpdate.toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        if (kind == KIND_XTREAM) {
            put("server_url", serverUrl.trim())
            put("username", username.trim())
            password?.let { put("password", it) }
        } else {
            m3uUrl?.let { put("m3u_url", it.trim()) }
        }
        xmltvUrl?.let { put("xmltv_url", it.trim()) }
    }

    private fun parseSource(o: JSONObject) = IptvSource(
        configured = o.optBoolean("configured"),
        kind = o.str("kind"),
        serverUrl = o.str("server_url"),
        username = o.str("username"),
        hasPassword = o.optBoolean("has_password"),
        hasM3uUrl = o.optBoolean("has_m3u_url"),
        m3uHost = o.str("m3u_host"),
        hasXmltvUrl = o.optBoolean("has_xmltv_url"),
        xmltvHost = o.str("xmltv_host"),
        updatedAtMs = o.instant("updated_at"),
    )

    private fun parseProgramme(o: JSONObject, serverUrl: String): IptvProgramme? {
        val start = o.instant("start") ?: return null
        val end = o.instant("end") ?: return null
        return IptvProgramme(
            title = o.str("title").orEmpty(),
            subtitle = o.str("subtitle")?.takeIf { it.isNotBlank() },
            description = o.str("description")?.takeIf { it.isNotBlank() },
            category = o.str("category")?.takeIf { it.isNotBlank() },
            startMs = start,
            endMs = end,
            imageUrl = o.str("image_url")?.takeIf { it.isNotBlank() }?.let { absolute(it, serverUrl) },
        )
    }

    private fun absolute(path: String, serverUrl: String): String =
        try {
            resolveArtworkUrl(path, serverUrl)
        } catch (e: Exception) {
            serverUrl.trimEnd('/') + path
        }

    private fun encodePath(segment: String): String =
        java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun JSONObject.str(key: String): String? = if (isNull(key)) null else optString(key)

    private fun JSONObject.instant(key: String): Long? {
        val value = str(key)?.takeIf { it.isNotBlank() } ?: return null
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) optJSONObject(i)?.let(::add)
        }
    }
}
