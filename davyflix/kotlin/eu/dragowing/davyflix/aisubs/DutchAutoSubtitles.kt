package eu.dragowing.davyflix.aisubs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import org.siloserver.silo.model.playback.PlayerSubtitleInfo
import org.siloserver.silo.model.subtitles.SubtitleResult
import org.siloserver.silo.model.subtitles.SubtitleSearchRequest
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.repository.SubtitlesRepository

/**
 * Dutch subtitles without pressing anything (see CLAUDE.md, "Nederlandse
 * ondertitels automatisch"). When a film or episode starts and the profile's
 * preferred subtitle language is Dutch:
 *
 * 1. a Dutch track the file already has (embedded, external or downloaded
 *    earlier) is switched on when no Dutch track is on yet;
 * 2. otherwise the server's subtitle search ("Ondertitels zoeken") runs in the
 *    background and the best Dutch result is downloaded. The player's own
 *    download path then adds it to the player and selects it.
 *
 * The search starts at once, while the player is still starting, so a result
 * is usually ready when the session is. It runs once per media file per player
 * screen, so a viewer who switches the subtitles off afterwards keeps them off.
 */
object DutchAutoSubtitles {
    /**
     * Longest wait, once the session is there, for the track list to arrive.
     * The check runs as soon as the list is there, so usually there is no wait.
     */
    const val TRACKS_WAIT_MS = 1_000L

    /**
     * The best Dutch search result: the highest match score (the server scores
     * release name and file hash), then not hearing-impaired, then the most
     * downloads. Null when no result is Dutch.
     */
    fun best(results: List<SubtitleResult>): SubtitleResult? =
        results
            .filter { DutchAiSubtitles.isDutch(it.language) }
            .sortedWith(
                compareByDescending<SubtitleResult> { it.score }
                    .thenBy { it.hearingImpaired }
                    .thenByDescending { it.downloads },
            )
            .firstOrNull()

    /** Searches the server's subtitle providers for Dutch subtitles for [mediaFileId]. */
    suspend fun search(mediaFileId: Int): List<SubtitleResult> {
        val repository = runCatching { GlobalContext.get().getOrNull<SubtitlesRepository>() }.getOrNull() ?: return emptyList()
        val request = SubtitleSearchRequest(mediaFileId = mediaFileId, languages = listOf(DutchAiSubtitles.LANGUAGE))
        return when (val r = repository.search(request)) {
            is ApiResult.Success -> r.data.results
            else -> emptyList()
        }
    }
}

/**
 * Runs [DutchAutoSubtitles] for the playing file. [tracks] are the player's
 * subtitle rows; [selectedServerIndex] is the server index of the track that
 * is on (null when off or unknown); [onSelect] switches a row on by its server
 * index; [onDownload] hands a search result to the player's download path,
 * which loads and selects it.
 */
@Composable
fun DutchAutoSubtitlesEffect(
    mediaFileId: Int?,
    sessionId: String?,
    preferredLanguage: String?,
    tracks: List<PlayerSubtitleInfo>,
    selectedServerIndex: Int?,
    onSelect: (Int) -> Unit,
    onDownload: (SubtitleResult) -> Unit,
) {
    val latestSession by rememberUpdatedState(sessionId)
    val latestTracks by rememberUpdatedState(tracks)
    val latestSelected by rememberUpdatedState(selectedServerIndex)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestDownload by rememberUpdatedState(onDownload)
    val wantsDutch = DutchAiSubtitles.isDutch(preferredLanguage)

    LaunchedEffect(mediaFileId, wantsDutch) {
        val fileId = mediaFileId ?: return@LaunchedEffect
        if (!wantsDutch) return@LaunchedEffect
        // Search right away, in parallel with the player starting up. A file
        // that already has a Dutch track discards the result.
        val search = async { DutchAutoSubtitles.best(DutchAutoSubtitles.search(fileId)) }
        // Offline playback has no session, so nothing gets loaded.
        snapshotFlow { latestSession }.first { it != null }
        withTimeoutOrNull(DutchAutoSubtitles.TRACKS_WAIT_MS) {
            snapshotFlow { latestTracks }.first { it.isNotEmpty() }
        }

        val playable = latestTracks.filterNot { it.unplayable }
        val dutch = playable.filter { DutchAiSubtitles.isDutch(it.language) }
        if (dutch.isNotEmpty()) {
            search.cancel()
            val selected = latestSelected
            if (selected == null || dutch.none { it.index == selected }) {
                // Full tracks before forced ones, which only cover foreign lines.
                latestSelect((dutch.firstOrNull { it.forced != true } ?: dutch.first()).index)
            }
            return@LaunchedEffect
        }
        val result = search.await() ?: return@LaunchedEffect
        // A Dutch track may have appeared while the search ran (another device, the AI button).
        if (latestTracks.any { !it.unplayable && DutchAiSubtitles.isDutch(it.language) }) return@LaunchedEffect
        latestDownload(result)
    }
}
