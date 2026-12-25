package eu.dragowing.davyflix.aisubs

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import eu.dragowing.davyflix.audio.PreferredAudioLanguage
import eu.dragowing.davyflix.audio.PreferredAudioTrackEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.siloserver.silo.model.playback.SubtitleIdentity
import org.siloserver.silo.tv.ui.screens.player.AiJobPhase
import org.siloserver.silo.tv.ui.screens.player.AiTranslateUiState
import org.siloserver.silo.tv.ui.screens.player.TvPlayerViewModel
import org.siloserver.silo.tv.ui.screens.player.TvSubtitleRefreshSource
import org.siloserver.silo.tv.ui.screens.player.selectedServerAudioTrackIndex

/**
 * The TV player's side of [DutchAiSubtitles] (TV app only; see the DavyFlix
 * block in androidTvApp/build.gradle.kts). [TvPlayerViewModel.submitAiTranslate]
 * sends, polls and selects the finished track; this picks the request, names
 * the HUD row and shows the progress card.
 */
object TvDutchAiSubtitles {
    /** The request for this file, or null when the server can't make Dutch subtitles for it. */
    fun plan(state: TvPlayerViewModel.UiState, ai: AiTranslateUiState): DutchAiSubtitles.Plan? {
        if (state.mediaFileId == null) return null
        val playable = state.subtitleUrls.filterNot { it.unplayable }
        return DutchAiSubtitles.plan(
            translateEnabled = ai.status.enabled,
            transcribeEnabled = ai.status.transcribeEnabled,
            subtitles = playable.map(DutchAiSubtitles::source),
            translatable = playable.filter(DutchAiSubtitles::isTextSource).map(DutchAiSubtitles::source),
            audio = audioSources(state),
            // "AI Nederlands maken (synchroon)" also replaces a Dutch track that runs out of sync.
            replaceExisting = true,
        )
    }

    /**
     * Audio sources as the server numbers them: the position in the file's
     * own audio list, as the website sends it. The player's track entries
     * number only what Media3 exposes (one group for a transcode), so their
     * index can name another track on the server. Those are the fallback when
     * the file's list is unknown.
     */
    internal fun audioSources(state: TvPlayerViewModel.UiState): List<DutchAiSubtitles.Source> {
        val fileId = state.selectedFileId ?: state.mediaFileId
        val serverTracks = state.fileVersions.firstOrNull { it.fileId == fileId }?.audioTracks.orEmpty()
        if (serverTracks.isNotEmpty()) {
            return serverTracks.mapIndexed { i, track ->
                DutchAiSubtitles.Source(i, track.language, isDefault = track.isDefault)
            }
        }
        return state.audioTracks.map { DutchAiSubtitles.Source(it.index, it.language, isDefault = it.isSelected) }
    }

    /** The HUD row's text, with progress while a job runs; null hides the row. */
    fun label(state: TvPlayerViewModel.UiState, ai: AiTranslateUiState): String? {
        val plan = plan(state, ai) ?: return null
        return when (val phase = ai.phase) {
            AiJobPhase.Submitting -> DutchAiSubtitles.STARTING_LABEL
            is AiJobPhase.Running -> DutchAiSubtitles.progressLabel(phase.progress, null)
            else -> DutchAiSubtitles.buttonLabel(plan)
        }
    }

    /**
     * Starts the Dutch job unless one is already running. Returns the
     * completion counter to compare against, or null when nothing started.
     */
    fun start(viewModel: TvPlayerViewModel, state: TvPlayerViewModel.UiState, ai: AiTranslateUiState): Int? {
        val plan = plan(state, ai) ?: return null
        if (plan.kind == DutchAiSubtitles.KIND_EXISTING) {
            // A Dutch track already exists (or the server made one earlier): select it.
            viewModel.selectSubtitleOption(plan.sourceIndex)
            return null
        }
        if (ai.phase is AiJobPhase.Submitting || ai.phase is AiJobPhase.Running) return null
        if (ai.phase is AiJobPhase.Failed) viewModel.clearAiTranslateError()
        // The server picks the source (embedded first); the app's plan is the fallback.
        val request = if (plan.kind == "translate") DutchAiSubtitles.serverPickPlan() else plan
        fallback = plan.takeIf { request !== plan }
        viewModel.submitAiTranslate(request.kind, request.sourceIndex, request.sourceLanguage, request.targetLanguage, davyflixPlaysOn = true)
        return ai.completedNonce
    }

    /** The app's own plan, tried once when the server refuses source_index -1. */
    internal var fallback: DutchAiSubtitles.Plan? = null

    /** Sends [fallback] after a failure; true when it did. */
    internal fun retryWithFallback(viewModel: TvPlayerViewModel): Boolean {
        val plan = fallback ?: return false
        fallback = null
        viewModel.clearAiTranslateError()
        viewModel.submitAiTranslate(plan.kind, plan.sourceIndex, plan.sourceLanguage, plan.targetLanguage, davyflixPlaysOn = true)
        return true
    }
}

/**
 * Progress card for a Dutch job started from the HUD row. [startNonce] is what
 * [TvDutchAiSubtitles.start] returned; [onFinished] runs when the card is done
 * (Dutch track on, error read, or job cancelled) with whether it failed.
 */
@Composable
fun BoxScope.TvDutchAiSubtitleOverlay(
    ai: AiTranslateUiState,
    startNonce: Int?,
    visible: Boolean,
    onFinished: (failed: Boolean) -> Unit,
    /** Started by the safety net (no Dutch subtitle found), not the HUD row. */
    preparing: Boolean = false,
    /** Lets a refused `source_index` -1 request fall back to the app's own plan. */
    viewModel: TvPlayerViewModel? = null,
) {
    if (startNonce == null) return
    val phase = ai.phase
    val done = phase is AiJobPhase.Idle && ai.completedNonce > startNonce
    val failed = phase is AiJobPhase.Failed
    val cancelled = phase is AiJobPhase.Idle && !done
    LaunchedEffect(done, failed, cancelled) {
        when {
            done -> { TvDutchAiSubtitles.fallback = null; delay(4_000); onFinished(false) }
            failed -> {
                if (viewModel != null && !preparing && TvDutchAiSubtitles.retryWithFallback(viewModel)) return@LaunchedEffect
                delay(10_000); onFinished(true)
            }
            cancelled -> onFinished(false)
        }
    }
    if (!visible || cancelled) return
    DutchAiSubtitleProgressCard(
        progress = (phase as? AiJobPhase.Running)?.progress,
        message = (phase as? AiJobPhase.Running)?.message,
        error = (phase as? AiJobPhase.Failed)?.message,
        done = done,
        preparing = preparing,
        quietFontSize = 14.sp,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 40.dp, start = 48.dp, end = 48.dp)
            .zIndex(5f),
    )
}

/**
 * [DutchAutoSubtitlesEffect] for the TV player: switches on an existing Dutch
 * track, or downloads and selects the best "Ondertitels zoeken" result, when
 * the profile prefers Dutch. Without any Dutch subtitle at the providers it
 * starts the AI job itself and reports its completion counter to [onAutoAi],
 * so the screen shows "Nederlandse ondertitel wordt klaargezet…".
 */
@Composable
fun TvDutchAutoSubtitles(
    viewModel: TvPlayerViewModel,
    state: TvPlayerViewModel.UiState,
    ai: AiTranslateUiState? = null,
    onAutoAi: (Int) -> Unit = {},
) {
    val latestAi by androidx.compose.runtime.rememberUpdatedState(ai)
    val selected = when (val identity = state.committedSubtitleIdentity) {
        is SubtitleIdentity.ServerSidecar -> identity.serverIndex
        is SubtitleIdentity.ServerBurnIn -> identity.serverIndex
        // The stream's own copy of an embedded row (TvInBandSubtitles) is that row.
        is SubtitleIdentity.LocalMedia3 -> TvInBandSubtitles.twins(state.subtitleUrls, state.subtitleTracks)
            .entries.firstOrNull { (_, track) -> track.trackId != null && track.trackId == identity.media.trackId }?.key
        else -> null
    }
    // The stream's own tracks that no server row stands for: they count as
    // existing subtitles, so one in the language stops the search and download.
    val playerOnly = TvInBandSubtitles.playerOnly(state.subtitleUrls, state.subtitleTracks)
    val scope = rememberCoroutineScope()
    // DavyFlix: the preferred audio language's track in a multi-audio stream,
    // and without a dub, subtitles in that language (audio/PreferredAudioLanguage.kt).
    val audioFileId = state.selectedFileId ?: state.mediaFileId
    val catalogAudio = state.fileVersions.firstOrNull { it.fileId == audioFileId }?.audioTracks.orEmpty()
    val selectedAudio = state.desiredAudioOrdinal ?: selectedServerAudioTrackIndex(
        selectedPlayerOrdinal = state.audioTracks.firstOrNull { it.isSelected }?.index,
        catalogAudioTracks = catalogAudio,
        currentPlanTrackIndex = state.playbackPlan?.selectedTracks?.audioIndex,
    )
    val subtitleTarget = PreferredAudioLanguage.subtitleTarget(
        subtitleLanguage = state.preferredTextLanguage,
        audioPreference = state.preferredAudioLanguage,
        playingAudioLanguage = selectedAudio?.let(catalogAudio::getOrNull)?.language
            ?: state.audioTracks.firstOrNull { it.isSelected }?.language,
    )
    // Only a stream track in the wanted language counts as "already on". The
    // player itself may switch on a track the file flags as default at start
    // (an unnamed "Subtitle 2", or another language); that one must not stop
    // the right subtitle from being found and switched on.
    val targetCode = DutchAutoSubtitles.targetLanguage(subtitleTarget)
    val playerOnlySelected = targetCode != null && playerOnly
        .filter { DutchAiSubtitles.normalize(it.language) == targetCode }
        .any { track ->
            track.isSelected || (state.committedSubtitleIdentity as? SubtitleIdentity.LocalMedia3)
                ?.let { track.trackId != null && track.trackId == it.media.trackId } == true
        }
    PreferredAudioTrackEffect(
        mediaFileId = audioFileId,
        preferredLanguage = state.preferredAudioLanguage,
        tracks = catalogAudio.map {
            PreferredAudioLanguage.Track(it.language, listOfNotNull(it.title, it.embeddedTitle).joinToString(" "))
        },
        selectedIndex = selectedAudio,
        playerReady = !state.awaitingFirstFrame,
        onSelect = viewModel::selectAudioOption,
        // What Media3 really plays: a direct-played file can start its default dub.
        playingLanguage = state.audioTracks.firstOrNull { it.isSelected }?.language,
    )
    DutchAutoSubtitlesEffect(
        mediaFileId = state.mediaFileId,
        sessionId = state.sessionId,
        preferredLanguage = subtitleTarget,
        tracks = state.subtitleUrls,
        selectedServerIndex = selected,
        playerOnlyLanguages = playerOnly.filterNot { it.isForced }.map { it.language },
        playerOnlySelected = playerOnlySelected,
        onSelect = viewModel::selectSubtitleOption,
        onDownload = { viewModel.downloadSubtitle(it, automatic = true) },
        onStored = { subtitleId ->
            scope.launch { viewModel.refreshSubtitles(subtitleId, TvSubtitleRefreshSource.Download) }
        },
        audio = TvDutchAiSubtitles.audioSources(state),
        playingRelease = DutchAutoSubtitles.playingRelease(
            state.fileVersions.firstOrNull { it.fileId == (state.selectedFileId ?: state.mediaFileId) },
        ),
        playerReady = !state.awaitingFirstFrame,
        failureNonce = state.subtitleFailureId,
        subtitleMode = state.preferredSubtitleMode,
        onAiPlan = { plan ->
            val current = latestAi
            if (current != null && current.phase !is AiJobPhase.Submitting && current.phase !is AiJobPhase.Running) {
                if (current.phase is AiJobPhase.Failed) viewModel.clearAiTranslateError()
                TvDutchAiSubtitles.fallback = null
                viewModel.submitAiTranslate(plan.kind, plan.sourceIndex, plan.sourceLanguage, plan.targetLanguage, davyflixPlaysOn = true)
                onAutoAi(current.completedNonce)
            }
        },
    )
}
