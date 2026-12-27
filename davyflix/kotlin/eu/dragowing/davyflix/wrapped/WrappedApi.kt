package eu.dragowing.davyflix.wrapped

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
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.network.authScope
import org.siloserver.silo.network.resolveArtworkUrl
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Client for DavyFlix Wrapped (`/api/v2/history/wrapped`, see docs/history-api.md
// in DragoWing/DavyFlix). The server counts and picks; the app only draws.

data class WrappedTitle(
    val title: String,
    val kind: String,
    val year: Int,
    val posterUrl: String?,
    val backdropUrl: String?,
    val watchSeconds: Double,
    val episodes: Int,
    val day: LocalDate?,
    val month: Int,
    val watches: Int,
)

data class WrappedImport(val source: String, val completedOn: LocalDate)

data class WrappedReport(
    val year: Int,
    val tz: String,
    val watchSeconds: Double,
    val estimated: Boolean = false,
    val activeDays: Int = 0,
    val busiestDay: LocalDate? = null,
    val busiestDaySeconds: Double = 0.0,
    val months: List<Double> = List(12) { 0.0 },
    val movies: Int = 0,
    val episodes: Int = 0,
    val firstWatchedOn: LocalDate? = null,
    val imports: List<WrappedImport> = emptyList(),
    val firstTitle: WrappedTitle? = null,
    val latestTitle: WrappedTitle? = null,
    val episodeRun: WrappedTitle? = null,
    val rewatch: WrappedTitle? = null,
    val topMovies: List<WrappedTitle> = emptyList(),
    val topSeries: List<WrappedTitle> = emptyList(),
    val monthlyWinners: List<WrappedTitle> = emptyList(),
    val originTitle: WrappedTitle? = null,
    val actor: String? = null,
    val actorPhotoUrl: String? = null,
    val actorTitles: Int = 0,
    val actorWorks: List<WrappedTitle> = emptyList(),
    val genre: String? = null,
    val genreTitle: WrappedTitle? = null,
    val decade: Int = 0,
    val decadeTitle: WrappedTitle? = null,
    val longestStreak: Int = 0,
    val streakStart: LocalDate? = null,
    val streakTitle: WrappedTitle? = null,
    val usualHour: Int? = null,
    val premiereTitle: WrappedTitle? = null,
    val premiereEpisodes: Int = 0,
    val seasonTitle: WrappedTitle? = null,
    val seasonNumber: Int = 0,
    val seasonDays: Int = 0,
    val series: Int = 0,
    val seriesSampled: Int = 0,
    val weekday: Int = 0,
    val weekdaySeconds: Double = 0.0,
)

data class WrappedCapabilities(val available: Boolean, val invitations: Boolean)

/** A failed call. [status] is the HTTP status, or 0 when there was no response. */
class WrappedException(val status: Int) : Exception("Wrapped request failed ($status)")

object WrappedApi {
    private const val PATH = "/api/v2/history/wrapped"

    private val client: HttpClient get() = GlobalContext.get().get<HttpClient>()
    private val tokens: TokenManager get() = GlobalContext.get().get<TokenManager>()

    /** A server without Wrapped answers 404, which is simply "not available". */
    suspend fun capabilities(): WrappedCapabilities = try {
        val (o, _) = call(HttpMethod.Get, "$PATH/capabilities")
        val available = o.optString("state") == "available"
        WrappedCapabilities(available, available && o.optBoolean("invitations"))
    } catch (e: WrappedException) {
        if (e.status == 0 || e.status >= 500) throw e
        WrappedCapabilities(available = false, invitations = false)
    }

    suspend fun report(year: Int): WrappedReport {
        val (o, serverUrl) = call(
            HttpMethod.Get,
            PATH,
            query = mapOf("year" to year.toString(), "tz" to ZoneId.systemDefault().id),
        )
        return parseWrappedReport(o) { resolveArtworkUrl(it, serverUrl) }
    }

    /**
     * Asks for this profile's one invitation of [year]. The server grants it
     * once, whichever of the website, the phone or the TV asks first.
     */
    suspend fun claimInvitation(year: Int): Boolean {
        val body = JSONObject()
            .put("year", year)
            .put("tz", ZoneId.systemDefault().id)
            .put("action", "claim")
        return call(HttpMethod.Post, "$PATH/invitation", body).first.optString("state") == "prompt"
    }

    private suspend fun call(
        method: HttpMethod,
        path: String,
        body: JSONObject? = null,
        query: Map<String, String> = emptyMap(),
    ): Pair<JSONObject, String> = try {
        val scope = tokens.snapshotCurrentScope() ?: throw WrappedException(0)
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
        if (!response.status.isSuccess()) throw WrappedException(response.status.value)
        JSONObject(response.bodyAsText()) to scope.serverUrl
    } catch (e: CancellationException) {
        throw e
    } catch (e: WrappedException) {
        throw e
    } catch (_: Exception) {
        throw WrappedException(0)
    }
}

internal fun parseWrappedReport(o: JSONObject, artwork: (String) -> String): WrappedReport {
    fun title(t: JSONObject) = WrappedTitle(
        title = t.optString("title"),
        kind = t.optString("kind"),
        year = t.optInt("year"),
        posterUrl = t.text("poster_url")?.let(artwork),
        backdropUrl = t.text("backdrop_url")?.let(artwork),
        watchSeconds = t.optDouble("watch_seconds", 0.0),
        episodes = t.optInt("episodes"),
        day = t.date("day"),
        month = t.optInt("month"),
        watches = t.optInt("watches"),
    )
    fun one(name: String) = o.optJSONObject(name)?.let(::title)
    fun many(name: String) = o.optJSONArray(name).objects().map(::title)
    return WrappedReport(
        year = o.optInt("year"),
        tz = o.optString("tz"),
        watchSeconds = o.optDouble("watch_seconds", 0.0),
        estimated = o.optBoolean("estimated"),
        activeDays = o.optInt("active_days"),
        busiestDay = o.date("busiest_day"),
        busiestDaySeconds = o.optDouble("busiest_day_seconds", 0.0),
        months = List(12) { o.optJSONArray("months")?.optDouble(it, 0.0) ?: 0.0 },
        movies = o.optInt("movies"),
        episodes = o.optInt("episodes"),
        firstWatchedOn = o.instantDate("first_watched_at"),
        imports = o.optJSONArray("imports").objects().mapNotNull { i ->
            i.instantDate("completed_at")?.let { WrappedImport(i.optString("source"), it) }
        },
        firstTitle = one("first_title"),
        latestTitle = one("latest_title"),
        episodeRun = one("episode_run"),
        rewatch = one("rewatch"),
        topMovies = many("top_movies"),
        topSeries = many("top_series"),
        monthlyWinners = many("monthly_winners"),
        originTitle = one("origin_title"),
        actor = o.text("actor"),
        actorPhotoUrl = o.text("actor_photo_url")?.let(artwork),
        actorTitles = o.optInt("actor_titles"),
        actorWorks = many("actor_works"),
        genre = o.text("genre"),
        genreTitle = one("genre_title"),
        decade = o.optInt("decade"),
        decadeTitle = one("decade_title"),
        longestStreak = o.optInt("longest_streak"),
        streakStart = o.date("streak_start"),
        streakTitle = one("streak_title"),
        usualHour = if (o.isNull("usual_hour")) null else o.optInt("usual_hour"),
        premiereTitle = one("premiere_title"),
        premiereEpisodes = o.optInt("premiere_episodes"),
        seasonTitle = one("season_title"),
        seasonNumber = o.optInt("season_number"),
        seasonDays = o.optInt("season_days"),
        series = o.optInt("series"),
        seriesSampled = o.optInt("series_sampled"),
        weekday = o.optInt("weekday"),
        weekdaySeconds = o.optDouble("weekday_seconds", 0.0),
    )
}

private fun JSONObject.text(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

private fun JSONObject.date(name: String): LocalDate? =
    text(name)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun JSONObject.instantDate(name: String): LocalDate? =
    text(name)?.let { runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull() }

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
