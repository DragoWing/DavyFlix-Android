package eu.dragowing.davyflix.aisubs

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import org.siloserver.silo.tv.ui.screens.player.AiJobPhase
import org.siloserver.silo.tv.ui.screens.player.AiTranslateUiState
import org.siloserver.silo.tv.ui.screens.player.TvPlayerViewModel
import org.siloserver.silo.tv.ui.screens.player.isTranslatableSource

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
        val audio = (state.audioTracks.firstOrNull { it.isSelected } ?: state.audioTracks.firstOrNull())
            ?.let { DutchAiSubtitles.Source(it.index, it.language) }
        return DutchAiSubtitles.plan(
            translateEnabled = ai.status.enabled,
            transcribeEnabled = ai.status.transcribeEnabled,
            audio = audio,
            subtitleSources = state.subtitleUrls.filter { isTranslatableSource(it) }
                .map { DutchAiSubtitles.Source(it.index, it.language) },
        )
    }

    /** The HUD row's text, with progress while a job runs; null hides the row. */
    fun label(state: TvPlayerViewModel.UiState, ai: AiTranslateUiState): String? {
        if (plan(state, ai) == null) return null
        return when (val phase = ai.phase) {
            AiJobPhase.Submitting -> DutchAiSubtitles.STARTING_LABEL
            is AiJobPhase.Running -> DutchAiSubtitles.progressLabel(phase.progress, null)
            else -> DutchAiSubtitles.BUTTON_LABEL
        }
    }

    /**
     * Starts the Dutch job unless one is already running. Returns the
     * completion counter to compare against, or null when nothing started.
     */
    fun start(viewModel: TvPlayerViewModel, state: TvPlayerViewModel.UiState, ai: AiTranslateUiState): Int? {
        if (ai.phase is AiJobPhase.Submitting || ai.phase is AiJobPhase.Running) return null
        val plan = plan(state, ai) ?: return null
        if (ai.phase is AiJobPhase.Failed) viewModel.clearAiTranslateError()
        viewModel.submitAiTranslate(plan.kind, plan.sourceIndex, plan.sourceLanguage, plan.targetLanguage)
        return ai.completedNonce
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
) {
    if (startNonce == null) return
    val phase = ai.phase
    val done = phase is AiJobPhase.Idle && ai.completedNonce > startNonce
    val failed = phase is AiJobPhase.Failed
    val cancelled = phase is AiJobPhase.Idle && !done
    LaunchedEffect(done, failed, cancelled) {
        when {
            done -> { delay(4_000); onFinished(false) }
            failed -> { delay(10_000); onFinished(true) }
            cancelled -> onFinished(false)
        }
    }
    if (!visible || cancelled) return
    DutchAiSubtitleProgressCard(
        progress = (phase as? AiJobPhase.Running)?.progress,
        message = (phase as? AiJobPhase.Running)?.message,
        error = (phase as? AiJobPhase.Failed)?.message,
        done = done,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 40.dp, start = 48.dp, end = 48.dp)
            .zIndex(5f),
    )
}
