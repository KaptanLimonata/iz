package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.EndAction
import io.github.kaptanlimonata.iz.domain.SessionLimits
import io.github.kaptanlimonata.iz.domain.SessionRules
import io.github.kaptanlimonata.iz.domain.SessionState
import io.github.kaptanlimonata.iz.domain.StartAction
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Mis-tap, forgotten session and restart rules (architecture/tracking.md section 2). */
class SessionRulesTest {
    private val t0 = LocalDateTime.of(2026, 12, 17, 23, 0).toEpochMinutes()
    private val sleep = SessionLimits(misTapMinutes = 0, openLimitHours = 20)
    private fun open(start: Long = t0) = SessionState(id = 7, startAt = start, endAt = null, flagged = false)

    @Test fun `ending in the same minute is a mis-tap and deletes the session`() {
        assertEquals(EndAction.Delete(7), SessionRules.onEnd(open(), t0, sleep))
    }

    @Test fun `ending one minute later closes the session when misTapMinutes is 0`() {
        assertEquals(EndAction.Close(7), SessionRules.onEnd(open(), t0 + 1, sleep))
    }

    @Test fun `mis-tap window follows misTapMinutes`() {
        val limits = SessionLimits(misTapMinutes = 2, openLimitHours = 6)
        assertEquals(EndAction.Delete(7), SessionRules.onEnd(open(), t0 + 2, limits))
        assertEquals(EndAction.Close(7), SessionRules.onEnd(open(), t0 + 3, limits))
    }

    @Test fun `ending with nothing running stores a half session`() {
        assertEquals(EndAction.InsertHalf, SessionRules.onEnd(null, t0, sleep))
        assertEquals(EndAction.InsertHalf, SessionRules.onEnd(SessionState(7, t0 - 600, t0 - 60, false), t0, sleep))
    }

    @Test fun `a session reaches the open limit and is forgotten`() {
        val limit = 20 * 60L
        assertTrue(SessionRules.isRunning(open(), t0 + limit - 1, sleep))
        assertFalse(SessionRules.isForgotten(open(), t0 + limit - 1, sleep))
        assertFalse(SessionRules.isRunning(open(), t0 + limit, sleep))
        assertTrue(SessionRules.isForgotten(open(), t0 + limit, sleep))
    }

    @Test fun `open limit depends on the tracker`() {
        val other = SessionLimits(misTapMinutes = 0, openLimitHours = 6)
        assertTrue(SessionRules.isForgotten(open(), t0 + 6 * 60, other))
        assertFalse(SessionRules.isForgotten(open(), t0 + 6 * 60, sleep))
    }

    @Test fun `ending a forgotten session stores a half session instead of closing it`() {
        assertEquals(EndAction.InsertHalf, SessionRules.onEnd(open(), t0 + 20 * 60, sleep))
    }

    @Test fun `flagged and ended sessions are never running or forgotten`() {
        val flagged = SessionState(7, t0, null, flagged = true)
        val ended = SessionState(7, t0, t0 + 400, flagged = false)
        assertFalse(SessionRules.isRunning(flagged, t0 + 1, sleep)); assertFalse(SessionRules.isForgotten(flagged, t0 + 5000, sleep))
        assertFalse(SessionRules.isRunning(ended, t0 + 1, sleep)); assertFalse(SessionRules.isForgotten(ended, t0 + 5000, sleep))
    }

    @Test fun `starting while running restarts the running session`() {
        assertEquals(StartAction.Restart(7), SessionRules.onStart(open(), t0 + 30, sleep))
    }

    @Test fun `starting with nothing running inserts a new session`() {
        assertEquals(StartAction.Insert, SessionRules.onStart(null, t0, sleep))
        assertEquals(StartAction.Insert, SessionRules.onStart(open(), t0 + 20 * 60, sleep))
        assertEquals(StartAction.Insert, SessionRules.onStart(SessionState(7, t0 - 600, t0 - 60, false), t0, sleep))
    }
}
