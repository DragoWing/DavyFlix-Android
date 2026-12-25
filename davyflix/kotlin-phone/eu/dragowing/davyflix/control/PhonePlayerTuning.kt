package eu.dragowing.davyflix.control

import android.content.Context
import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import org.siloserver.silo.android.ui.screens.player.PlayerViewModel
import org.siloserver.silo.android.ui.screens.player.TrackLabelStrings
import org.siloserver.silo.android.ui.screens.player.activeQualityId
import org.siloserver.silo.android.ui.screens.player.audioTrackPresentation
import org.siloserver.silo.android.ui.screens.player.subtitleTrackShortLabel
import org.siloserver.silo.android.ui.screens.player.trackLabelStrings
import org.siloserver.silo.common.remote.RemoteDevices
import org.siloserver.silo.model.playback.playbackQualityMenu
import org.siloserver.silo.network.apiv2.RemoteTuneControls
import org.siloserver.silo.network.apiv2.RemoteTuneOption
import org.siloserver.silo.network.apiv2.RemoteTuning
import kotlin.math.roundToInt

private val SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)

/**
 * DavyFlix Control on a phone or tablet that plays itself: what another screen can change here
 * through the server. The volume is the device's own media volume.
 */
internal class PhonePlayerTuning(
    context: Context,
    private val viewModel: PlayerViewModel,
    private val devices: RemoteDevices,
    private val strings: () -> TrackLabelStrings,
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val loudest get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private fun grouped() = devices.state.value.isGroupedOn(viewModel.uiState.value.contentId)

    fun controls(): RemoteTuneControls {
        val state = viewModel.uiState.value
        val menu = playbackQualityMenu(state.playbackPlan?.availableQualities.orEmpty())
        val quality = state.activeQualityId(menu)
        val labels = strings()
        val grouped = grouped()
        return RemoteTuneControls(
            duration = state.duration,
            volume = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / loudest).roundToInt().takeUnless { audio.isVolumeFixed },
            muted = audio.isStreamMute(AudioManager.STREAM_MUSIC),
            speed = if (grouped) 1.0 else viewModel.playbackSpeed.value,
            speeds = SPEEDS.takeUnless { grouped },
            qualities = menu.map { RemoteTuneOption(it.id, listOfNotNull(it.name, it.bitrateLabel).joinToString(" · "), it.id == quality) },
            audio = state.audioTracks.mapIndexed { index, track ->
                val shown = audioTrackPresentation(track, index, labels)
                RemoteTuneOption(index.toString(), listOfNotNull(shown.title, shown.detail).joinToString(" · "), index == state.selectedAudioIndex)
            },
            subtitles = state.subtitleTracks.mapIndexed { index, track ->
                RemoteTuneOption(
                    index.toString(), subtitleTrackShortLabel(track, index, labels) ?: (index + 1).toString(),
                    index == state.selectedSubtitleIndex,
                )
            },
        )
    }

    fun tune(tuning: RemoteTuning): Boolean {
        var done = false
        // A locked-down device refuses a volume change with an exception.
        tuning.volume?.let { wanted ->
            done = runCatching {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (wanted.coerceIn(0, 100) * loudest / 100f).roundToInt(), 0)
            }.isSuccess || done
        }
        tuning.muted?.let { muted ->
            done = runCatching {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0,
                )
            }.isSuccess || done
        }
        tuning.speed?.takeIf { it in 0.5..3.0 && !grouped() }?.let {
            viewModel.onSetPlaybackSpeed(it)
            done = true
        }
        tuning.qualityId?.let {
            viewModel.onSelectQuality(it)
            done = true
        }
        tuning.audioId?.toIntOrNull()?.let {
            viewModel.remoteSelectAudio(it)
            done = true
        }
        val subtitle = if (tuning.subtitlesOff == true) -1 else tuning.subtitleId?.toIntOrNull()?.takeIf { it >= 0 }
        subtitle?.let {
            viewModel.remoteSelectSubtitle(it)
            done = true
        }
        return done
    }
}

@Composable
internal fun rememberPhonePlayerTuning(viewModel: PlayerViewModel, devices: RemoteDevices): PhonePlayerTuning {
    val context = LocalContext.current.applicationContext
    val strings = rememberUpdatedState(trackLabelStrings())
    return remember(viewModel, devices) { PhonePlayerTuning(context, viewModel, devices) { strings.value } }
}
