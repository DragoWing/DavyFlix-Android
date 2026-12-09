package eu.dragowing.davyflix.updater

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Marks a video player screen as open for as long as it is composed (also
 * paused or in picture in picture), so [DavyFlixUpdater] never starts a forced
 * update during playback. A newer release found meanwhile starts as soon as the
 * viewer is back on the detail or home screen. Called from the phone
 * `PlayerScreen` and the TV `TvPlayerScreen`.
 */
@Composable
fun UpdateWaitsForPlayback() {
    DisposableEffect(Unit) {
        DavyFlixUpdater.playerOpened()
        onDispose { DavyFlixUpdater.playerClosed() }
    }
}
