package eu.dragowing.davyflix.tour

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
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.AuthScopeSnapshot
import org.siloserver.silo.network.authScope
import org.siloserver.silo.network.resolveArtworkUrl
import java.io.IOException
import java.net.URLEncoder

/** One poster in the picker. */
data class TasteItem(
    val id: String,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val isFavorite: Boolean,
)

data class TastePage(val items: List<TasteItem>, val nextCursor: String?)

/**
 * The taste picker's calls, the same ones the website's picker makes. Every
 * call is pinned to the profile the picker opened for ([AuthScopeSnapshot]).
 */
interface TasteApi {
    suspend fun page(cursor: String?): TastePage

    /** The titles the profile already has as a favourite (the first page is enough to count). */
    suspend fun favoriteIds(): Set<String>

    /** Records the picks as favourites; the server refreshes the recommendations before it answers. */
    suspend fun add(ids: List<String>)

    suspend fun remove(id: String)
}

class ServerTasteApi(private val scope: AuthScopeSnapshot) : TasteApi {
    private val client: HttpClient get() = GlobalContext.get().get()

    override suspend fun page(cursor: String?): TastePage {
        val json = call(
            HttpMethod.Get,
            "/api/v2/recommendations/taste-seed/items",
            query = buildMap {
                put("limit", PAGE_SIZE.toString())
                put("poster_width", POSTER_WIDTH.toString())
                cursor?.let { put("cursor", it) }
            },
        )
        return parseTastePage(json, scope.serverUrl)
    }

    override suspend fun favoriteIds(): Set<String> =
        call(HttpMethod.Get, "/api/v2/favorites").optJSONArray("items").objects()
            .mapNotNullTo(LinkedHashSet()) { it.text("content_id") }

    override suspend fun add(ids: List<String>) {
        ids.chunked(MAX_PICKS_PER_REQUEST).forEach { batch ->
            call(
                HttpMethod.Post,
                "/api/v2/recommendations/taste-seed",
                body = JSONObject().put("item_ids", JSONArray(batch)),
            )
        }
    }

    override suspend fun remove(id: String) {
        call(HttpMethod.Delete, "/api/v2/favorites/" + URLEncoder.encode(id, "UTF-8").replace("+", "%20"))
    }

    private suspend fun call(
        method: HttpMethod,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
    ): JSONObject {
        val response: HttpResponse = try {
            client.request(scope.serverUrl.trimEnd('/') + path) {
                this.method = method
                authScope(scope)
                query.forEach { (key, value) -> parameter(key, value) }
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        } catch (e: ResponseException) {
            e.response
        }
        if (!response.status.isSuccess()) throw IOException("HTTP ${response.status.value}")
        val text = response.bodyAsText()
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private companion object {
        const val PAGE_SIZE = 60
        const val POSTER_WIDTH = 342
        const val MAX_PICKS_PER_REQUEST = 200
    }
}

internal fun parseTastePage(json: JSONObject, serverUrl: String): TastePage = TastePage(
    items = json.optJSONArray("items").objects().mapNotNull { o ->
        TasteItem(
            id = o.text("content_id") ?: return@mapNotNull null,
            title = o.text("title") ?: return@mapNotNull null,
            year = o.optInt("year").takeIf { it > 0 },
            posterUrl = o.text("poster_url")?.let { resolveArtworkUrl(it, serverUrl) },
            isFavorite = o.optJSONObject("user_state")?.optBoolean("is_favorite") == true,
        )
    },
    nextCursor = json.optJSONObject("page")?.text("next_cursor"),
)

private fun JSONObject.text(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
