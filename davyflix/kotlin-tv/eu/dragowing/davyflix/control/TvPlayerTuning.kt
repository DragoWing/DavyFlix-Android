@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package eu.dragowing.davyflix.control

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import org.siloserver.silo.common.remote.RemoteDevices
import org.siloserver.silo.tv.data.preferences.PlaybackQuality
import org.siloserver.silo.network.apiv2.RemoteTuneControls
import org.siloserver.silo.network.apiv2.RemoteTuneOption
import org.siloserver.silo.network.apiv2.RemoteTuning
import org.siloserver.silo.tv.cast.TvSiloCastReceiver
import org.siloserver.silo.tv.ui.screens.player.TvPlayerViewModel
import org.siloserver.silo.tv.ui.screens.player.VIDEO_QUALITY_AUTO_ID
import org.siloserver.silo.tv.ui.screens.player.TvSubtitleHudOption
import org.siloserver.silo.tv.ui.screens.player.buildTvSubtitleHudOptions
import org.siloserver.silo.tv.ui.screens.player.switchTvPlaybackQuality
import org.siloserver.silo.tv.ui.screens.player.tvLabelResources
import kotlin.math.roundToInt

private val SPEEDS = listOf(0.75, 1.0, 1.25, 1.5, 2.0)

/**
 * DavyFlix Control on the TV player: what a phone, tablet or browser can change here through the
 * server (volume, speed, quality, audio and subtitles), and how. Every choice goes the same way as
 * the one in the player's own menu.
 */
internal class TvPlayerTuning(
    private val viewModel: TvPlayerViewModel,
    private val receiver: TvSiloCastReceiver,
    private val devices: RemoteDevices,
    private val player: () -> Player?,
    private val speed: () -> Double,
    private val resources: () -> Resources,
) {
    private class Built(val state: TvPlayerViewModel.UiState, val options: List<TvSubtitleHudOption>)

    private var built: Built? = null

    /** The menu's rows. Only a change of tracks builds them again. */
    private fun subtitles(state: TvPlayerViewModel.UiState): List<TvSubtitleHudOption> {
        built?.takeIf {
            it.state.subtitleUrls === state.subtitleUrls && it.state.subtitleTracks === state.subtitleTracks &&
                it.state.preferredTextLanguage == state.preferredTextLanguage
        }?.let { return it.options }
        return buildTvSubtitleHudOptions(state.subtitleUrls, state.subtitleTracks, state.preferredTextLanguage, resources())
            .also { built = Built(state, it) }
    }

    private fun audioTracks(state: TvPlayerViewModel.UiState) =
        state.fileVersions.firstOrNull { it.fileId == (state.selectedFileId ?: state.mediaFileId) }?.audioTracks.orEmpty()

    private fun grouped(state: TvPlayerViewModel.UiState) = devices.state.value.isGroupedOn(state.contentId)

    fun controls(): RemoteTuneControls {
        val state = viewModel.uiState.value
        val volume = receiver.resolvePlayerVolume(player()?.volume?.toDouble())
        val plays = state.pendingSubtitleIdentity ?: state.committedSubtitleIdentity
        val audio = viewModel.currentAudioTrackIndex(state)
        val grouped = grouped(state)
        return RemoteTuneControls(
            duration = state.duration,
            volume = (volume.volume * 100).roundToInt().takeIf { player() != null },
            muted = volume.isMuted,
            speed = if (grouped) 1.0 else speed(),
            speeds = SPEEDS.takeUnless { grouped },
            qualities = state.videoQualities.map { RemoteTuneOption(it.id, it.label, it.isSelected) },
            audio = audioTracks(state).mapIndexed { index, track ->
                RemoteTuneOption(index.toString(), audioLabel(track, index), index == audio)
            },
            subtitles = subtitles(state).filterNot { it.unplayable || it.isOff }
                .map { RemoteTuneOption(it.remoteId, it.label, it.plays(plays)) },
        )
    }

    fun tune(tuning: RemoteTuning): Boolean {
        val state = viewModel.uiState.value
        var done = false
        tuning.volume?.let { wanted ->
            player()?.let {
                val volume = (wanted / 100f).coerceIn(0f, 1f)
                receiver.recordPlayerVolume(volume.toDouble())
                it.volume = volume
                done = true
            }
        }
        tuning.muted?.let { muted ->
            player()?.let {
                receiver.recordPlayerMuted(muted, it.volume.toDouble())
                it.volume = if (muted) 0f else receiver.retainedPlayerVolume().toFloat()
                done = true
            }
        }
        tuning.speed?.takeIf { it in 0.5..2.0 && !grouped(state) }?.let { speed ->
            viewModel.onSetPlaybackSpeed(speed)
            player()?.playbackParameters = PlaybackParameters(speed.toFloat())
            done = true
        }
        tuning.qualityId?.takeIf { id -> state.videoQualities.any { it.id == id } }?.let { id ->
            switchTvPlaybackQuality(viewModel, null, id.takeUnless { it == VIDEO_QUALITY_AUTO_ID } ?: PlaybackQuality.Auto.wireValue)
            done = true
        }
        tuning.audioId?.toIntOrNull()?.takeIf { it in audioTracks(state).indices }?.let { index ->
            viewModel.selectAudioOption(index)
            done = true
        }
        val subtitle = subtitles(state).firstOrNull {
            if (tuning.subtitlesOff == true) it.isOff else tuning.subtitleId != null && it.remoteId == tuning.subtitleId
        }
        if (subtitle != null && !subtitle.unplayable) {
            viewModel.selectSubtitleOption(subtitle.identity)
            done = true
        }
        return done
    }
}

private val TvSubtitleHudOption.isOff get() = identity == org.siloserver.silo.model.playback.SubtitleIdentity.Off

/** The menu's own ID describes the whole track and can be long. A remote only has to name the row. */
private val TvSubtitleHudOption.remoteId get() = "s" + Integer.toHexString(stableId.hashCode())

private fun audioLabel(track: org.siloserver.silo.model.catalog.AudioTrack, index: Int): String {
    val language = org.siloserver.silo.player.trackLanguageDisplayName(
        track.language, org.siloserver.silo.common.i18n.LocaleFormat.interfaceLocale(),
    )
    val channels = track.channels?.let {
        when (it) {
            1 -> "mono"
            2 -> "stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> null
        }
    }
    val name = language ?: track.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Audio ${index + 1}"
    return listOfNotNull(name, track.codec?.uppercase(), channels).joinToString(" · ")
}

@Composable
internal fun rememberTvPlayerTuning(
    viewModel: TvPlayerViewModel,
    receiver: TvSiloCastReceiver,
    devices: RemoteDevices,
    player: Player?,
    speed: Double,
): TvPlayerTuning {
    val latestPlayer = rememberUpdatedState(player)
    val latestSpeed = rememberUpdatedState(speed)
    val latestResources = rememberUpdatedState(tvLabelResources())
    return remember(viewModel, receiver, devices) {
        TvPlayerTuning(viewModel, receiver, devices, { latestPlayer.value }, { latestSpeed.value }, { latestResources.value })
    }
}
