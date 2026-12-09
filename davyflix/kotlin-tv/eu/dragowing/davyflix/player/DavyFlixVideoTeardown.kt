package eu.dragowing.davyflix.player

import android.util.Log
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

/**
 * Tears the video output down before the TV player stops.
 *
 * Stopping went through the MediaController (asynchronous), and the screen
 * was left right after. On Android TV with tunneled playback (NVIDIA Shield)
 * the decoder could stop while its SurfaceView was still on screen, and while
 * the HDMI output switched back from the content's display mode. The display
 * then scanned out a freed video buffer: a full screen of noise and coloured
 * stripes until the next screen drew.
 *
 * Detaching the player from the view first makes ExoPlayer release the codec
 * from its surface synchronously (it waits for the renderer). Hiding the
 * SurfaceView afterwards destroys the surface, so nothing stale can be shown.
 * Only then does the caller stop the player and leave the screen.
 */
object DavyFlixVideoTeardown {
    private const val TAG = "DavyFlixVideoTeardown"

    @OptIn(UnstableApi::class)
    fun release(view: PlayerView?, player: Player?) {
        runCatching {
            if (view != null) {
                // PlayerView.setPlayer(null) clears the video surface on the old
                // player, which blocks until the renderer let go of it.
                view.player = null
                view.videoSurfaceView?.visibility = View.INVISIBLE
            }
            player?.clearVideoSurface()
            player?.stop()
        }.onFailure { Log.w(TAG, "video teardown failed", it) }
    }
}
