package eu.dragowing.davyflix.player

import android.os.SystemClock

/**
 * What a pause breaks is not the title's fault.
 *
 * During a pause or the screensaver the server closes the idle connection, a
 * download link expires, and Android may take the decoder or the HDMI sound
 * away. The player then reports an error, often only after it has played the
 * rest of its buffer. Asking the server for another route then marks the good
 * one as failed, and a few pauses later nothing is left but "Playback failed".
 * So the first error after each pause opens the same stream again instead.
 */
class DavyFlixPauseRecovery(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var paused = false
    private var away = false
    private var resumedAt = 0L
    private var reopenLeft = false
    private var waitingMount: Long? = null
    private var renewedAt: Long? = null

    /** The viewer paused or plays on. */
    fun onPaused(value: Boolean) {
        if (paused == value) return
        paused = value
        changed(value)
    }

    /** The app left the front (Home, the screensaver) or is back. */
    fun onAway(value: Boolean) {
        if (away == value) return
        away = value
        changed(value)
    }

    private fun changed(stops: Boolean) {
        if (stops) reopenLeft = true else resumedAt = now()
    }

    enum class Answer { Reopen, WhenBack, Recover }

    /** What to do about a player error on [mount]; [refused] when the server answered with an HTTP error. */
    fun onError(mount: Long, refused: Boolean): Answer = when {
        // Without a screen a new decoder fails as well.
        away -> Answer.WhenBack.also { waitingMount = mount }
        refused || !reopenLeft -> Answer.Recover
        !paused && now() - resumedAt > AFTER_PAUSE_MS -> Answer.Recover
        else -> Answer.Reopen.also { reopenLeft = false }
    }

    /** Whether the error on [mount] waited for the app to come back. */
    fun takeWaiting(mount: Long): Boolean {
        val waited = waitingMount == mount
        waitingMount = null
        if (waited) reopenLeft = false
        return waited
    }

    /**
     * Whether a lost session may be renewed although nothing played since the
     * last renewal: a long pause can outlive several sessions.
     */
    fun mayRenewAgain(): Boolean {
        val last = renewedAt
        renewedAt = now()
        return (paused || away) && last != null && now() - last > RENEW_AGAIN_MS
    }

    private companion object {
        /** The player can have minutes of film left before it reports the error. */
        const val AFTER_PAUSE_MS = 10 * 60_000L
        const val RENEW_AGAIN_MS = 5 * 60_000L
    }
}
