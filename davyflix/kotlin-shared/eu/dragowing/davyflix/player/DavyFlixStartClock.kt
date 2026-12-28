package eu.dragowing.davyflix.player

import android.os.SystemClock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext

/**
 * DavyFlix fork: when the viewer asked for this start, carried through it. The
 * start times in Admin then include reading the title and asking the server for
 * a plan, as on the website, and not only what follows the server's answer.
 */
class DavyFlixStartClock(private val startedAtMs: Long) : AbstractCoroutineContextElement(DavyFlixStartClock) {
    companion object Key : CoroutineContext.Key<DavyFlixStartClock> {
        suspend fun startedAtMs(): Long =
            currentCoroutineContext()[DavyFlixStartClock]?.startedAtMs ?: SystemClock.elapsedRealtime()
    }
}
