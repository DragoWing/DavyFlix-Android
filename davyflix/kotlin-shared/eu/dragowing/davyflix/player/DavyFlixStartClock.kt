package eu.dragowing.davyflix.player

import android.os.SystemClock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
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

        /**
         * Runs [block] with the clock in its context. Not `withContext`: that drops the
         * result when the caller was cancelled meanwhile, and a start that finishes after
         * its screen closed must still be returned so its session on the server is stopped.
         */
        suspend fun <T> timedFrom(startedAtMs: Long, block: suspend () -> T): T =
            suspendCoroutineUninterceptedOrReturn { caller ->
                block.startCoroutineUninterceptedOrReturn(
                    Continuation(caller.context + DavyFlixStartClock(startedAtMs), caller::resumeWith),
                )
            }
    }
}
