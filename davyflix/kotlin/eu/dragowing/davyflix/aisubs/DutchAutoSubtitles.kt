package eu.dragowing.davyflix.aisubs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import org.siloserver.silo.model.catalog.FileVersion
import org.siloserver.silo.model.catalog.ItemDetail
import org.siloserver.silo.model.playback.PlayerSubtitleInfo
import org.siloserver.silo.model.subtitles.SubtitleDownloadRequest
import org.siloserver.silo.model.subtitles.SubtitleResult
import org.siloserver.silo.model.subtitles.SubtitleSearchRequest
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.repository.ProfileRepository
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
 * The work starts before playback: opening a film or episode page already
 * downloads the best Dutch subtitle to the server ([prefetch]), so the player
 * finds it as an existing track. Without that, the search starts at once,
 * while the player is still starting. It runs once per media file per player
 * screen, so a viewer who switches the subtitles off afterwards keeps them off.
 */
object DutchAutoSubtitles {
    /**
     * Longest wait, once the session is there, for the track list to arrive.
     * The check runs as soon as the list is there, so usually there is no wait.
     */
    const val TRACKS_WAIT_MS = 1_000L

    /**
     * How long a selection gets to show up as the player's committed track
     * before it is sent once more. A request that reached the player while it
     * was still attaching or remounting could be dropped without a trace.
     */
    const val SELECT_CONFIRM_MS = 5_000L

    /** How long [DutchAutoSubtitlesEffect] keeps making sure the track is really on. */
    const val ENSURE_ON_MS = 120_000L

    /** How often the guard asks again for a track that is still not on. */
    const val ENSURE_ON_ATTEMPTS = 4

    /**
     * The best Dutch search result: the highest match score (the server scores
     * release name and file hash), then not hearing-impaired, then the most
     * downloads. Null when no result is Dutch.
     */
    fun best(results: List<SubtitleResult>, language: String = DutchAiSubtitles.LANGUAGE): SubtitleResult? =
        results
            .filter { DutchAiSubtitles.normalize(it.language) == language }
            .sortedWith(
                compareByDescending<SubtitleResult> { it.score }
                    .thenBy { it.hearingImpaired }
                    .thenByDescending { it.downloads },
            )
            .firstOrNull()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefetches = ConcurrentHashMap<Int, Deferred<Int?>>()

    private fun repository(): SubtitlesRepository? =
        runCatching { GlobalContext.get().getOrNull<SubtitlesRepository>() }.getOrNull()

    /**
     * Makes sure the server holds a Dutch subtitle for [mediaFileId]: one it
     * downloaded earlier, else the [best] search result, downloaded now. The
     * result is the stored subtitle's id, or null. Runs once per file per app
     * process; a later call gets the same job.
     */
    fun prefetch(mediaFileId: Int): Deferred<Int?> =
        prefetches.computeIfAbsent(mediaFileId) { fileId ->
            scope.async {
                val storedId = runCatching {
                    val repository = repository() ?: return@runCatching null
                    val stored = (repository.list(fileId) as? ApiResult.Success)?.data?.subtitles.orEmpty()
                    stored.firstOrNull { DutchAiSubtitles.isDutch(it.language) }?.let { return@runCatching it.id }
                    // The page's subtitle search, shared with the pop-up's rows.
                    val best = best(DetailSubtitles.search(fileId).await()) ?: return@runCatching null
                    val request = SubtitleDownloadRequest(
                        mediaFileId = fileId,
                        provider = best.provider,
                        subtitleId = best.id,
                        language = best.language,
                        releaseName = best.releaseName,
                        format = best.format,
                        score = best.score,
                        hearingImpaired = best.hearingImpaired,
                    )
                    (repository.download(request) as? ApiResult.Success)?.data?.subtitle?.id
                }.getOrNull()
                // The page's subtitle pop-up lists it from now on.
                if (storedId != null) DetailSubtitles.loadStored(fileId)
                storedId
            }
        }

    /** The [prefetch] job for [mediaFileId], when a page started one. */
    fun prefetched(mediaFileId: Int): Deferred<Int?>? = prefetches[mediaFileId]

    /** The server's AI subtitle features, or null when it can't say. */
    suspend fun aiStatus(): org.siloserver.silo.model.subtitles.SubtitleAiStatus? {
        val repository = repository() ?: return null
        return (runCatching { repository.aiStatus() }.getOrNull() as? ApiResult.Success)?.data
    }

    /** The active profile's subtitle language, for pages whose detail carries none. */
    suspend fun profileSubtitleLanguage(): String? =
        runCatching { GlobalContext.get().getOrNull<ProfileRepository>()?.getActiveProfile()?.subtitleLanguage }
            .getOrNull()

    // --- Release match (the website's davyflixPreferredSubtitle.ts) ---

    private val sourceTags = listOf(
        Regex("""\bremux\b""") to "remux",
        Regex("""\b(blu-?ray|bdrip|brrip|bdremux|bd)\b""") to "bluray",
        Regex("""\bweb-?dl\b""") to "webdl",
        Regex("""\bweb-?rip\b""") to "webrip",
        Regex("""\bweb\b""") to "webdl",
        Regex("""\b(hdtv|pdtv)\b""") to "hdtv",
        Regex("""\b(dvdrip|dvd)\b""") to "dvd",
    )

    /** Source, release group and resolution read from a release or file name. */
    data class ReleaseTags(val source: String, val group: String, val resolution: String)

    fun releaseTags(name: String?): ReleaseTags {
        val base = name.orEmpty().trim()
            .substringAfterLast('/').substringAfterLast('\\')
            // A downloaded track's label is "release (provider)".
            .replace(Regex("""\s*\([^)]*\)$"""), "")
            .replace(Regex("""\.(srt|vtt|ass|ssa|sub|mkv|mp4|avi|m4v|ts)$""", RegexOption.IGNORE_CASE), "")
        val lower = base.lowercase().replace(Regex("[._ ]+"), " ")
        val source = sourceTags.firstOrNull { (pattern, _) -> pattern.containsMatchIn(lower) }?.second.orEmpty()
        val resolution = Regex("""\b(2160p|1080p|720p|576p|480p)\b""").find(lower)?.groupValues?.get(1).orEmpty()
        val group = Regex("""-([a-z0-9]+)(\[[^\]]*\])?$""", RegexOption.IGNORE_CASE).find(base)
            ?.groupValues?.get(1)?.lowercase().orEmpty()
        return ReleaseTags(source, group, resolution)
    }

    /**
     * The release name to match subtitles against. A virtual (AIOStreams)
     * version's file name is only the tail of its `virtual://` path (an IMDb
     * id, say), so its `edition_raw`, the resolved release name, is used
     * instead; a local file uses its own name, as the website does.
     */
    fun playingRelease(version: FileVersion?): String? {
        if (version == null) return null
        val virtual = version.filePath?.trim()?.startsWith("virtual://", ignoreCase = true) == true
        val fileName = version.fileName?.takeIf(String::isNotBlank)
        val edition = version.editionRaw?.takeIf(String::isNotBlank)
        return if (virtual) edition else fileName ?: edition
    }

    /**
     * How well a subtitle's name matches the playing release: the group
     * outweighs the source (WEB-DL, BluRay…), which outweighs the resolution.
     * A subtitle timed for the same release is in sync; 0 means no evidence.
     */
    fun releaseMatchScore(subtitleName: String?, playingRelease: String?): Int {
        if (playingRelease.isNullOrBlank()) return 0
        val sub = releaseTags(subtitleName)
        val play = releaseTags(playingRelease)
        var score = 0
        if (sub.group.isNotEmpty() && sub.group == play.group) score += 4
        if (sub.source.isNotEmpty() && sub.source == play.source) score += 2
        if (sub.resolution.isNotEmpty() && sub.resolution == play.resolution) score += 1
        return score
    }

    private fun trackName(track: PlayerSubtitleInfo): String? = track.label ?: track.catalogLabel

    /**
     * The Dutch track to show: embedded first (muxed with the video, so in
     * sync), then the one whose name best matches [playingRelease].
     */
    fun bestTrack(tracks: List<PlayerSubtitleInfo>, playingRelease: String?): PlayerSubtitleInfo? =
        tracks.sortedWith(
            compareBy<PlayerSubtitleInfo> { it.source != "embedded" }
                .thenByDescending { releaseMatchScore(trackName(it), playingRelease) },
        ).firstOrNull()

    /**
     * Whether [best] should replace the Dutch track [current] that is on: only
     * a track of the same source whose name matches the release better, as the
     * website refines its pick, or an embedded one over a download.
     */
    fun shouldReplace(current: PlayerSubtitleInfo, best: PlayerSubtitleInfo, playingRelease: String?): Boolean {
        if (current.index == best.index) return false
        if (best.source == "embedded" && current.source != "embedded") return true
        return best.source == current.source &&
            releaseMatchScore(trackName(best), playingRelease) > releaseMatchScore(trackName(current), playingRelease)
    }

    /**
     * The profile's subtitle language as a real language code, or null: blank,
     * `und` and other non-languages never start a search.
     */
    fun targetLanguage(preferred: String?): String? =
        DutchAiSubtitles.normalize(preferred).takeIf { it.length in 2..3 && it.all(Char::isLetter) && it != "und" }

    /**
     * True when [language] is a real language code (en, eng, nl, dut…). An
     * unnamed track ("Subtitle 2", `und`, no code) is never switched on by
     * itself and does not count as a subtitle that is on.
     */
    fun hasLanguage(language: String?): Boolean = targetLanguage(language) != null

    /** Searches the server's subtitle providers in [language] for [mediaFileId]. */
    suspend fun search(mediaFileId: Int, language: String = DutchAiSubtitles.LANGUAGE): List<SubtitleResult> {
        val repository = repository() ?: return emptyList()
        val request = SubtitleSearchRequest(mediaFileId = mediaFileId, languages = listOf(language))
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
 * which loads and selects it; [onStored] reloads the track list and selects
 * the subtitle the server stored with that id (from a page's [DutchAutoSubtitles.prefetch]).
 *
 * The safety net (step 3 of the server's Dutch chain): when no provider has a
 * Dutch subtitle, [onAiPlan] gets the AI job to start without a click, the
 * same plan as the website's `startAutoDutchAiSubtitles` (translate a text
 * subtitle, embedded first, else transcribe and translate the audio [audio]).
 * The player's own AI path then selects the track when the server is done.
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
    onStored: (Int) -> Unit,
    audio: List<DutchAiSubtitles.Source> = emptyList(),
    onAiPlan: ((DutchAiSubtitles.Plan) -> Unit)? = null,
    /** The playing release (file or release name), to prefer a subtitle timed for it. */
    playingRelease: String? = null,
    /**
     * Changes each time the player reports a subtitle that failed to load
     * (TV: `subtitleFailureId`). A preferred-language track that fails right
     * after it was switched on does not count, and the search runs instead.
     */
    failureNonce: Long? = null,
    /** The profile's subtitle mode; "off" means no automatic subtitles at all. */
    subtitleMode: String? = null,
    /**
     * False until the player shows its first frame. Selections wait for it:
     * the TV player can drop a mount asked for before its backend is attached.
     */
    playerReady: Boolean = true,
    /**
     * Languages of full text tracks the player found in the stream that no
     * server row in [tracks] stands for (TV). One in the language counts as an
     * existing subtitle: no search, no download, no AI.
     */
    playerOnlyLanguages: List<String?> = emptyList(),
    /** One of those player-only tracks is on (TV): a subtitle is already showing. */
    playerOnlySelected: Boolean = false,
) {
    val latestPlayerOnly by rememberUpdatedState(playerOnlyLanguages)
    val latestPlayerOnlySelected by rememberUpdatedState(playerOnlySelected)
    val latestSession by rememberUpdatedState(sessionId)
    val latestTracks by rememberUpdatedState(tracks)
    val latestSelected by rememberUpdatedState(selectedServerIndex)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestDownload by rememberUpdatedState(onDownload)
    val latestStored by rememberUpdatedState(onStored)
    val latestAudio by rememberUpdatedState(audio)
    val latestAiPlan by rememberUpdatedState(onAiPlan)
    val latestRelease by rememberUpdatedState(playingRelease)
    val latestReady by rememberUpdatedState(playerReady)
    val latestFailure by rememberUpdatedState(failureNonce)
    // Any preferred language gets the search; Dutch also gets the prefetch and the AI safety net.
    val target = DutchAutoSubtitles.targetLanguage(preferredLanguage)
        ?.takeUnless { subtitleMode?.trim()?.lowercase() == "off" }
    val wantsDutch = target == DutchAiSubtitles.LANGUAGE

    // The track that is on, unless it has no real language: an unnamed track
    // ("Subtitle 2", `und`) the player switched on at start counts as nothing,
    // so the right subtitle still replaces it as soon as it is there.
    fun selectedKnown(): Int? = latestSelected?.takeUnless { index ->
        latestTracks.firstOrNull { it.index == index }?.let { !DutchAutoSubtitles.hasLanguage(it.language) } == true
    }

    // The page's subtitle pop-up lists what the player loaded.
    LaunchedEffect(mediaFileId, tracks) {
        mediaFileId?.let { DetailSubtitles.recordPlayerTracks(it, tracks) }
    }

    // A pick from the page's subtitle pop-up that the catalog did not list:
    // switch it on as soon as the player has loaded it.
    LaunchedEffect(mediaFileId) {
        if (DetailSubtitles.pick(mediaFileId) == null) return@LaunchedEffect
        snapshotFlow { latestSession }.first { it != null }
        // A search result picked on the page is downloaded first.
        val downloadedId = DetailSubtitles.pendingDownload(mediaFileId)?.await()
        val pick = DetailSubtitles.pick(mediaFileId) ?: return@LaunchedEffect
        if (downloadedId != null && latestTracks.none { it.downloadId == downloadedId }) {
            // Downloaded after the session listed its tracks: reload and select it.
            latestStored(downloadedId)
            return@LaunchedEffect
        }
        val track = withTimeoutOrNull(DetailSubtitles.PICK_WAIT_MS) {
            snapshotFlow { latestTracks }.first { DetailSubtitles.match(pick, it) != null }
        }?.let { DetailSubtitles.match(pick, it) } ?: return@LaunchedEffect
        if (latestSelected != track.index) latestSelect(track.index)
    }

    // Guard: once a full track in the language exists, it must really end up on.
    // The TV player could drop the selection (the next episode in the same player,
    // a mount before the backend attached), and the subtitle then stayed off. Until
    // the track is on, keep asking; once it is on, or the viewer picked another
    // track, stop, so switching it off afterwards stays off.
    LaunchedEffect(mediaFileId, target) {
        val fileId = mediaFileId ?: return@LaunchedEffect
        val language = target ?: return@LaunchedEffect
        if (DetailSubtitles.isOff(fileId) || DetailSubtitles.pick(fileId) != null) return@LaunchedEffect
        snapshotFlow { latestSession }.first { it != null }
        snapshotFlow { latestReady }.first { it }
        var asked = 0
        withTimeoutOrNull(DutchAutoSubtitles.ENSURE_ON_MS) {
            while (true) {
                val full = latestTracks.filter {
                    !it.unplayable && it.forced != true && DutchAiSubtitles.normalize(it.language) == language
                }
                val selected = selectedKnown()
                if (selected != null || latestPlayerOnlySelected) return@withTimeoutOrNull
                if (latestPlayerOnly.any { DutchAiSubtitles.normalize(it) == language }) return@withTimeoutOrNull
                val best = DutchAutoSubtitles.bestTrack(full, latestRelease)
                if (best != null) {
                    if (asked >= DutchAutoSubtitles.ENSURE_ON_ATTEMPTS) return@withTimeoutOrNull
                    asked++
                    latestSelect(best.index)
                    withTimeoutOrNull(DutchAutoSubtitles.SELECT_CONFIRM_MS) {
                        snapshotFlow { selectedKnown() }.first { it != null }
                    }
                } else {
                    kotlinx.coroutines.delay(1_000)
                }
            }
        }
    }

    LaunchedEffect(mediaFileId, target) {
        val fileId = mediaFileId ?: return@LaunchedEffect
        val language = target ?: return@LaunchedEffect
        // Off or another track picked on the page wins over the automatic Dutch ones.
        if (DetailSubtitles.isOff(fileId) || DetailSubtitles.pick(fileId) != null) return@LaunchedEffect
        // Search right away, in parallel with the player starting up. A file
        // that already has a Dutch track discards the result.
        // A page that opened this title may already be downloading one.
        val prefetch = if (wantsDutch) DutchAutoSubtitles.prefetched(fileId) else null
        val search = async {
            if (prefetch != null) return@async null
            // The page's search covers Dutch and the profile's language; ask
            // for the language on its own when it found nothing in it.
            DutchAutoSubtitles.best(DetailSubtitles.search(fileId).await(), language)
                ?: DutchAutoSubtitles.best(DutchAutoSubtitles.search(fileId, language), language)
        }
        // Offline playback has no session, so nothing gets loaded.
        snapshotFlow { latestSession }.first { it != null }
        snapshotFlow { latestReady }.first { it }
        withTimeoutOrNull(DutchAutoSubtitles.TRACKS_WAIT_MS) {
            snapshotFlow { latestTracks }.first { it.isNotEmpty() }
        }

        // The stream already has a full track in the language that only the
        // player knows (TV), or one of those is on: nothing to search or download.
        fun inPlayer() = latestPlayerOnly.any { DutchAiSubtitles.normalize(it) == language }
        if (latestPlayerOnlySelected || inPlayer()) {
            search.cancel()
            return@LaunchedEffect
        }

        // Forced tracks only cover foreign lines, so only a full track counts.
        // Only a real language code counts: "Subtitle 2" or `und` is not a
        // subtitle in the preferred language, and neither is one that failed.
        val failed = mutableSetOf<Int>()
        fun fullDutch() = latestTracks.filter {
            !it.unplayable && it.forced != true && it.index !in failed &&
                DutchAiSubtitles.normalize(it.language) == language
        }
        val dutch = fullDutch()
        if (dutch.isNotEmpty()) {
            // Embedded first, then the best match with the playing release.
            val best = DutchAutoSubtitles.bestTrack(dutch, latestRelease) ?: return@LaunchedEffect
            val current = dutch.firstOrNull { it.index == latestSelected }
            if (current != null && !DutchAutoSubtitles.shouldReplace(current, best, latestRelease)) {
                search.cancel()
                return@LaunchedEffect
            }
            val failureBefore = latestFailure
            latestSelect(best.index)
            // Not on after a while (the request got lost in a remount): ask once more.
            // Failed to load: it is no subtitle, so search instead.
            // A failure can come after the track shows as selected, so wait the whole window for one.
            if (failureBefore != null) {
                withTimeoutOrNull(DutchAutoSubtitles.SELECT_CONFIRM_MS) {
                    snapshotFlow { latestFailure }.first { it != failureBefore }
                }
            } else {
                withTimeoutOrNull(DutchAutoSubtitles.SELECT_CONFIRM_MS) {
                    snapshotFlow { latestSelected }.first { it == best.index }
                }
            }
            val loadFailed = failureBefore != null && latestFailure != failureBefore
            if (!loadFailed) {
                if (selectedKnown() == null) latestSelect(best.index)
                search.cancel()
                return@LaunchedEffect
            }
            failed += best.index
            if (fullDutch().isNotEmpty()) {
                search.cancel()
                fullDutch().let { DutchAutoSubtitles.bestTrack(it, latestRelease) }?.let { latestSelect(it.index) }
                return@LaunchedEffect
            }
        }

        // No Dutch subtitle at any provider: let the server's AI make one.
        suspend fun safetyNet() {
            if (!wantsDutch) return
            val start = latestAiPlan ?: return
            if (fullDutch().isNotEmpty()) return
            val status = DutchAutoSubtitles.aiStatus() ?: return
            val playable = latestTracks.filterNot { it.unplayable }
            val plan = DutchAiSubtitles.plan(
                translateEnabled = status.enabled,
                transcribeEnabled = status.transcribeEnabled,
                subtitles = playable.map(DutchAiSubtitles::source),
                translatable = playable.filter(DutchAiSubtitles::isTextSource).map(DutchAiSubtitles::source),
                audio = latestAudio,
            ) ?: return
            if (plan.kind != DutchAiSubtitles.KIND_EXISTING) start(plan)
        }

        // A track in the language arrived while waiting (another device, the AI
        // button, a late inventory): switch it on now, during playback.
        fun selectArrived() {
            if (selectedKnown() != null || latestPlayerOnlySelected) return
            DutchAutoSubtitles.bestTrack(fullDutch(), latestRelease)?.let { latestSelect(it.index) }
        }

        if (prefetch != null) {
            val storedId = prefetch.await()
            if (inPlayer()) return@LaunchedEffect
            if (fullDutch().isNotEmpty()) {
                selectArrived()
                return@LaunchedEffect
            }
            if (storedId == null) safetyNet() else latestStored(storedId)
            return@LaunchedEffect
        }
        val result = search.await()
        // A Dutch track may have appeared while the search ran (another device, the AI button).
        if (inPlayer() || latestPlayerOnlySelected) return@LaunchedEffect
        if (fullDutch().isNotEmpty()) {
            selectArrived()
            return@LaunchedEffect
        }
        if (result == null) safetyNet() else latestDownload(result)
    }
}

/**
 * Starts [DutchAutoSubtitles.prefetch] as soon as a film or episode page shows
 * [detail], when the profile's subtitle language is Dutch and the file has no
 * Dutch track. The file is the one last played, else the first version.
 */
@Composable
fun DutchSubtitlePrefetchEffect(detail: ItemDetail?) {
    val target = detail?.takeIf { it.type == "movie" || it.type == "episode" }
    val version = target?.let { d ->
        d.versions.firstOrNull { it.fileId == d.userData?.lastFileId } ?: d.versions.firstOrNull()
    }
    val fileId = version?.fileId
    // Only a full track counts, as on the website: a forced Dutch track covers
    // foreign-language lines, not the dialogue.
    val hasDutch = version?.subtitleTracks.orEmpty().any { !it.forced && DutchAiSubtitles.isDutch(it.language) }
    val detailLanguage = target?.effectiveSubtitleLanguage?.takeIf { it.isNotBlank() }
    LaunchedEffect(fileId, hasDutch, detailLanguage) {
        if (fileId == null || hasDutch) return@LaunchedEffect
        val language = detailLanguage ?: DutchAutoSubtitles.profileSubtitleLanguage()
        if (DutchAiSubtitles.isDutch(language)) DutchAutoSubtitles.prefetch(fileId)
    }
}
