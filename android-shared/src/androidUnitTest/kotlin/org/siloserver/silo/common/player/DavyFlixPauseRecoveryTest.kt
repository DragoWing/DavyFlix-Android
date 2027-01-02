package org.siloserver.silo.common.player

import eu.dragowing.davyflix.player.DavyFlixPauseRecovery
import eu.dragowing.davyflix.player.DavyFlixPauseRecovery.Answer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DavyFlixPauseRecoveryTest {
    private var now = 0L
    private val recovery = DavyFlixPauseRecovery { now }

    @Test
    fun `each pause reopens the same stream once`() {
        assertEquals(Answer.Recover, recovery.onError(1, refused = false))
        repeat(3) {
            recovery.onPaused(true)
            recovery.onPaused(false)
            now += 200_000
            assertEquals(Answer.Reopen, recovery.onError(1, refused = false))
            assertEquals(Answer.Recover, recovery.onError(2, refused = false))
        }
        recovery.onPaused(true)
        assertEquals(Answer.Recover, recovery.onError(3, refused = true))
        recovery.onPaused(false)
        now += 11 * 60_000
        assertEquals(Answer.Recover, recovery.onError(3, refused = false))
    }

    @Test
    fun `an error behind the screensaver waits for the viewer`() {
        recovery.onAway(true)
        assertEquals(Answer.WhenBack, recovery.onError(4, refused = false))
        recovery.onAway(false)
        assertTrue(recovery.takeWaiting(4))
        assertFalse(recovery.takeWaiting(4))
        assertEquals(Answer.Recover, recovery.onError(5, refused = false))

        recovery.onAway(true)
        recovery.onError(5, refused = false)
        recovery.onAway(false)
        assertFalse(recovery.takeWaiting(6))
    }

    @Test
    fun `a long pause may outlive more than one session`() {
        recovery.onPaused(true)
        assertFalse(recovery.mayRenewAgain())
        now += 60_000
        assertFalse(recovery.mayRenewAgain())
        now += 31 * 60_000
        assertTrue(recovery.mayRenewAgain())
        recovery.onPaused(false)
        now += 31 * 60_000
        assertFalse(recovery.mayRenewAgain())
    }
}
