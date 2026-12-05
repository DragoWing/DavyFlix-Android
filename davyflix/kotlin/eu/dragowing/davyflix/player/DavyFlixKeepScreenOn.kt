package eu.dragowing.davyflix.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay

/**
 * How long playback may stay not-advancing (and not paused by the viewer)
 * before the screen is allowed to sleep: covers episode switches, remounts,
 * stream reconnects and rebuffer edges.
 */
const val KEEP_AWAKE_GRACE_MS: Long = 60_000L

/**
 * Whether the player should hold the screen awake, and holds it on the
 * Compose root view (`keepScreenOn`) as well. Callers also set the window's
 * FLAG_KEEP_SCREEN_ON from the returned value.
 *
 * Android TV starts its screensaver as soon as the flag drops if the remote
 * has been idle longer than the screensaver timeout, so a short gap in
 * isPlaying during a long film must never drop it. A real pause releases the
 * screen at once; anything else that stops playback releases it after
 * [KEEP_AWAKE_GRACE_MS].
 */
@Composable
fun rememberDavyFlixKeepScreenOn(paused: Boolean, advancing: Boolean): Boolean {
    var keepAwake by remember { mutableStateOf(!paused && advancing) }
    LaunchedEffect(paused, advancing) {
        when {
            paused -> keepAwake = false
            advancing -> keepAwake = true
            keepAwake -> {
                delay(KEEP_AWAKE_GRACE_MS)
                keepAwake = false
            }
        }
    }
    val view = LocalView.current
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }
    return keepAwake
}

/** The activity behind a (possibly wrapped) Compose context. */
fun Context.findDavyFlixActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
