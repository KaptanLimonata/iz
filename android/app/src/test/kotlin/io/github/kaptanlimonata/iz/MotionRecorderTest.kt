package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.tracking.MotionRecorder
import io.github.kaptanlimonata.iz.tracking.TriggerSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Significant motion is one-shot: the recorder must re-arm it after every event (architecture/tracking.md section 5). */
class MotionRecorderTest {
    private class FakeSensor(override val available: Boolean = true) : TriggerSensor {
        var requests = 0
        var cancels = 0
        var pending: ((Long) -> Unit)? = null
        override fun request(onTrigger: (Long) -> Unit): Boolean {
            if (!available) return false
            requests++; pending = onTrigger; return true
        }
        override fun cancel() { cancels++; pending = null }
        /** The hardware fires once and disarms itself. */
        fun fire(at: Long) { val p = pending ?: return; pending = null; p(at) }
    }

    private val recorded = mutableListOf<Long>()

    @Test fun `start arms the sensor once`() {
        val s = FakeSensor()
        assertTrue(MotionRecorder(s) { recorded += it }.start())
        assertEquals(1, s.requests)
    }

    @Test fun `every event is recorded and the sensor is armed again`() {
        val s = FakeSensor()
        val r = MotionRecorder(s) { recorded += it }
        r.start()
        s.fire(100); s.fire(200); s.fire(300)
        assertEquals(listOf(100L, 200L, 300L), recorded)
        assertEquals(4, s.requests)
    }

    @Test fun `stop cancels the sensor and a late event is neither recorded nor re-armed`() {
        val s = FakeSensor()
        val r = MotionRecorder(s) { recorded += it }
        r.start()
        val late = s.pending!!
        r.stop()
        assertEquals(1, s.cancels)
        late(500)
        assertEquals(emptyList<Long>(), recorded)
        assertEquals(1, s.requests)
    }

    @Test fun `a missing sensor is reported and never requested`() {
        val s = FakeSensor(available = false)
        assertFalse(MotionRecorder(s) { recorded += it }.start())
        assertEquals(0, s.requests)
    }

    @Test fun `event time converts from elapsed realtime to wall clock`() {
        // event 2.5 s before "now"
        assertEquals(1_000_000_000L - 2_500L, MotionRecorder.toWallMs(eventNanos = 7_500_000_000L, nowWallMs = 1_000_000_000L, nowElapsedNanos = 10_000_000_000L))
    }
}
