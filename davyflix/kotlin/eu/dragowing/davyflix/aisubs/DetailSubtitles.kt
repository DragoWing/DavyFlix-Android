package eu.dragowing.davyflix.aisubs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import org.koin.core.context.GlobalContext
import org.siloserver.silo.common.ui.LanguageNames
import org.siloserver.silo.model.catalog.SubtitleTrack
import org.siloserver.silo.model.playback.PlayerSubtitleInfo
import org.siloserver.silo.model.subtitles.DownloadedSubtitle
import org.siloserver.silo.model.subtitles.SubtitleDownloadRequest
import org.siloserver.silo.model.subtitles.SubtitleResult
import org.siloserver.silo.model.subtitles.SubtitleSearchRequest
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.repository.SubtitlesRepository

/**
 * Extra rows for the subtitle pop-up on a film or episode page (see CLAUDE.md,
 * "Ondertitels op het detailscherm"). The catalog only lists the tracks the
 * server probed in the file, so a stream that is probed at playback, or a
 * subtitle the server downloaded (OpenSubtitles, the automatic Dutch search),
 * is missing there. This adds:
 *
 * - every subtitle the server stored for the file (`GET /subtitles/{id}`),
 *   reloaded once the automatic Dutch download ([DutchAutoSubtitles.prefetch]) is done;
 * - the subtitle search results ("Ondertitels zoeken": OpenSubtitles and the
 *   other providers) in Dutch and the profile's language, searched when the
 *   page opens; picking one downloads it;
 * - when the catalog lists no tracks: every track the player showed for the
 *   file earlier in this app session.
 *
 * Picking one of these rows starts playback on Auto and remembers the pick;
 * the player then switches that track on as soon as it is loaded
 * ([DutchAutoSubtitlesEffect]). Picking Off on the page keeps subtitles off,
 * also the automatic Dutch ones.
 */
object DetailSubtitles {
    /** One extra row. [key] is stable per file. */
    data class Row(
        val key: String,
        val title: String,
        val detail: String,
        val language: String?,
        val label: String?,
        val downloadId: Int?,
        /** A search result that is not downloaded yet; picking it downloads it. */
        val result: SubtitleResult? = null,
    )

    /** Search results shown per language. */
    private const val RESULTS_PER_LANGUAGE = 8

    /** Longest wait in the player for a picked track to show up. */
    const val PICK_WAIT_MS = 30_000L

    private val seen = mutableStateMapOf<Int, List<PlayerSubtitleInfo>>()
    private val stored = mutableStateMapOf<Int, List<DownloadedSubtitle>>()
    private val picks = mutableStateMapOf<Int, Row>()
    private val off = mutableStateMapOf<Int, Boolean>()
    private val results = mutableStateMapOf<Int, List<SubtitleResult>>()
    private val searches = ConcurrentHashMap<Int, Deferred<List<SubtitleResult>>>()
    private val pendingDownloads = ConcurrentHashMap<Int, Deferred<Int?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun repository(): SubtitlesRepository? =
        runCatching { GlobalContext.get().getOrNull<SubtitlesRepository>() }.getOrNull()

    /**
     * The subtitle search for [mediaFileId] in Dutch and the profile's
     * language. Runs once per file per app process; the automatic Dutch
     * download uses the same results, so the providers are asked once.
     */
    fun search(mediaFileId: Int): Deferred<List<SubtitleResult>> =
        searches.computeIfAbsent(mediaFileId) { fileId ->
            scope.async {
                val repository = repository() ?: return@async emptyList()
                val profile = DutchAiSubtitles.normalize(DutchAutoSubtitles.profileSubtitleLanguage())
                val languages = listOf(DutchAiSubtitles.LANGUAGE, profile).filter { it.isNotBlank() }.distinct()
                val found = when (val r = runCatching { repository.search(SubtitleSearchRequest(mediaFileId = fileId, languages = languages)) }.getOrNull()) {
                    is ApiResult.Success -> r.data.results
                    else -> {
                        // A failed search may be tried again by the next page visit.
                        searches.remove(fileId)
                        emptyList()
                    }
                }
                results[fileId] = found
                found
            }
        }

    /** Called by the player with the tracks it shows for [mediaFileId]. */
    fun recordPlayerTracks(mediaFileId: Int, tracks: List<PlayerSubtitleInfo>) {
        val playable = tracks.filterNot { it.unplayable }
        if (playable.isNotEmpty() && seen[mediaFileId] != playable) seen[mediaFileId] = playable
    }

    /** Loads the subtitles the server stored for [mediaFileId]. */
    suspend fun loadStored(mediaFileId: Int) {
        val repository = repository() ?: return
        val result = runCatching { repository.list(mediaFileId) }.getOrNull()
        if (result is ApiResult.Success) stored[mediaFileId] = result.data.subtitles
    }

    /** The extra rows for [mediaFileId], given the tracks the catalog already lists. */
    fun rows(mediaFileId: Int?, catalogTracks: List<SubtitleTrack>): List<Row> {
        val fileId = mediaFileId ?: return emptyList()
        val rows = mutableListOf<Row>()
        val fromPlayer = seen[fileId].orEmpty().filter { catalogTracks.isEmpty() || it.downloadId != null }
        val providers = stored[fileId].orEmpty().associate { it.id to it.provider }
        fromPlayer.forEach { track ->
            rows += Row(
                key = "player-${track.downloadId ?: track.index}",
                title = languageTitle(track.language),
                detail = listOfNotNull(
                    (track.catalogLabel ?: track.label)?.takeIf { it.isNotBlank() },
                    track.downloadId?.let { id -> providers[id]?.let(::downloadedLabel) }
                        ?: sourceLabel(track.source, track.downloadId != null),
                ).distinct().joinToString(" · "),
                language = track.language,
                label = track.catalogLabel ?: track.label,
                downloadId = track.downloadId,
            )
        }
        val shownDownloads = fromPlayer.mapNotNull { it.downloadId }.toSet()
        stored[fileId].orEmpty().filter { it.id !in shownDownloads }.forEach { subtitle ->
            rows += Row(
                key = "stored-${subtitle.id}",
                title = languageTitle(subtitle.language),
                detail = listOfNotNull(
                    subtitle.releaseName.takeIf { it.isNotBlank() },
                    downloadedLabel(subtitle.provider),
                ).joinToString(" · "),
                language = subtitle.language,
                label = subtitle.releaseName,
                downloadId = subtitle.id,
            )
        }
        // Search results the server did not download yet, best first per language.
        val storedSubtitles = stored[fileId].orEmpty()
        results[fileId].orEmpty()
            .filterNot { result ->
                storedSubtitles.any { it.provider == result.provider && it.releaseName == result.releaseName }
            }
            .groupBy { DutchAiSubtitles.normalize(it.language) }
            .values
            .flatMap { sameLanguage ->
                sameLanguage.sortedWith(
                    compareByDescending<SubtitleResult> { it.score }
                        .thenBy { it.hearingImpaired }
                        .thenByDescending { it.downloads },
                ).take(RESULTS_PER_LANGUAGE)
            }
            .forEach { result ->
                rows += Row(
                    key = "result-${result.provider}-${result.id}",
                    title = languageTitle(result.language),
                    detail = listOfNotNull(
                        providerName(result.provider),
                        result.releaseName.takeIf { it.isNotBlank() },
                        "${result.downloads} downloads".takeIf { result.downloads > 0 },
                        "SDH".takeIf { result.hearingImpaired },
                    ).joinToString(" · "),
                    language = result.language,
                    label = result.releaseName,
                    downloadId = null,
                    result = result,
                )
            }
        // Dutch first, like the catalog rows; the order within stays.
        return rows.sortedByDescending { DutchAiSubtitles.isDutch(it.language) }
    }

    /** The row picked for [mediaFileId] on its page, if any. */
    fun pick(mediaFileId: Int?): Row? = mediaFileId?.let { picks[it] }

    /** True when the page set subtitles to Off for [mediaFileId]. */
    fun isOff(mediaFileId: Int?): Boolean = mediaFileId?.let { off[it] } == true

    /**
     * Remembers an extra row as the pick for [mediaFileId]. A search result
     * is downloaded to the server first; the pick then names that download.
     */
    fun choose(mediaFileId: Int, row: Row) {
        picks[mediaFileId] = row
        off.remove(mediaFileId)
        val result = row.result
        if (result == null) {
            pendingDownloads.remove(mediaFileId)
            return
        }
        pendingDownloads[mediaFileId] = scope.async {
            val repository = repository() ?: return@async null
            val request = SubtitleDownloadRequest(
                mediaFileId = mediaFileId,
                provider = result.provider,
                subtitleId = result.id,
                language = result.language,
                releaseName = result.releaseName,
                format = result.format,
                score = result.score,
                hearingImpaired = result.hearingImpaired,
            )
            val id = (runCatching { repository.download(request) }.getOrNull() as? ApiResult.Success)?.data?.subtitle?.id
            if (id != null) {
                loadStored(mediaFileId)
                if (picks[mediaFileId]?.key == row.key) {
                    picks[mediaFileId] = row.copy(key = "stored-$id", downloadId = id, result = null)
                }
            }
            id
        }
    }

    /** The download a pick of a search result started for [mediaFileId], if any. */
    fun pendingDownload(mediaFileId: Int?): Deferred<Int?>? = mediaFileId?.let { pendingDownloads[it] }

    /**
     * Called when the page's own rows are used: [selection] is the upstream
     * value (null Auto, -1 Off, else a catalog track).
     */
    fun chooseUpstream(mediaFileId: Int?, selection: Int?) {
        val fileId = mediaFileId ?: return
        picks.remove(fileId)
        pendingDownloads.remove(fileId)
        if (selection == -1) off[fileId] = true else off.remove(fileId)
    }

    /** The player track that matches [row], or null. */
    fun match(row: Row, tracks: List<PlayerSubtitleInfo>): PlayerSubtitleInfo? {
        val playable = tracks.filterNot { it.unplayable }
        row.downloadId?.let { id -> playable.firstOrNull { it.downloadId == id }?.let { return it } }
        val language = DutchAiSubtitles.normalize(row.language)
        val sameLanguage = playable.filter { DutchAiSubtitles.normalize(it.language) == language }
        return sameLanguage.firstOrNull { (it.catalogLabel ?: it.label) == row.label } ?: sameLanguage.firstOrNull()
    }

    private fun languageTitle(code: String?): String {
        if (code.isNullOrBlank()) return "Onbekende taal"
        val name = runCatching { LanguageNames.displayName(code) }.getOrNull()
        return name?.takeIf { it.isNotBlank() } ?: code?.takeIf { it.isNotBlank() } ?: "Onbekende taal"
    }

    /** "OpenSubtitles" and the other providers by their own name, as the server's key is lower case. */
    fun providerName(provider: String?): String? = when (provider?.trim()?.lowercase()?.replace("_", "")?.replace("-", "")) {
        null, "" -> null
        "opensubtitles", "opensubtitlescom", "opensubtitlesorg" -> "OpenSubtitles"
        "subdl" -> "SubDL"
        "subsource" -> "SubSource"
        "podnapisi" -> "Podnapisi"
        "addic7ed" -> "Addic7ed"
        "ai", "aitranslate", "gemini", "whisper" -> "AI-ondertiteling"
        else -> provider?.trim()?.replaceFirstChar { it.uppercase() }
    }

    private fun downloadedLabel(provider: String?): String =
        providerName(provider)?.let { "Gedownload van $it" } ?: "Gedownload"

    private fun sourceLabel(source: String?, downloaded: Boolean): String? = when {
        downloaded || source.equals("downloaded", ignoreCase = true) -> "Gedownload"
        source.equals("embedded", ignoreCase = true) -> "Ingebouwd"
        source.equals("external", ignoreCase = true) -> "Extern"
        else -> null
    }
}

/**
 * Loads [DetailSubtitles] for [mediaFileId] while a page shows it. The
 * automatic Dutch download reloads it again when it finishes.
 */
@Composable
fun DetailSubtitlesEffect(mediaFileId: Int?) {
    LaunchedEffect(mediaFileId) {
        val fileId = mediaFileId ?: return@LaunchedEffect
        DetailSubtitles.search(fileId)
        DetailSubtitles.loadStored(fileId)
    }
}
