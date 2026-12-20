package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.tracking.NightMotion
import io.github.kaptanlimonata.iz.tracking.StepBucket
import io.github.kaptanlimonata.iz.tracking.StepSensor
import io.github.kaptanlimonata.iz.tracking.TriggerSensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Night motion listens to significant motion and, when ACTIVITY_RECOGNITION is granted, to the wake-up step
 * detector (architecture/tracking.md section 5). Steps are counted per wall-clock bucket; the sensors
 * actually listened to are written as a sources sample so the morning readout knows what the night could see.
 */
class NightMotionTest {
    private class FakeTrigger(override val available: Boolean = true) : TriggerSensor {
        var requests = 0
        var cancels = 0
        var pending: ((Long) -> Unit)? = null
        override fun request(onTrigger: (Long) -> Unit): Boolean { requests++; pending = onTrigger; return true }
        override fun cancel() { cancels++; pending = null }
        fun fire(at: Long) { val p = pending ?: return; pending = null; p(at) }
    }

    private class FakeSteps(override val available: Boolean = true, val accept: Boolean = true) : StepSensor {
        var registers = 0
        var unregisters = 0
        var latency = -1
        var listener: ((Long) -> Unit)? = null
        override fun register(latencyUs: Int, onStep: (Long) -> Unit): Boolean {
            registers++; latency = latencyUs
            if (!accept) return false
            listener = onStep; return true
        }
        override fun unregister() { unregisters++; listener = null }
        fun step(atNanos: Long) { listener?.invoke(atNanos) }
    }

    private val motions = mutableListOf<Long>()
    private val buckets = mutableListOf<StepBucket>()
    private val sources = mutableListOf<Int>()
    private val sink = object : NightMotion.Sink {
        override fun motion(atMs: Long) { motions += atMs }
        override fun steps(bucket: StepBucket) { buckets += bucket }
        override fun sources(mask: Int) { sources += mask }
    }

    /** Elapsed nanoseconds map to wall ms as ms = nanos / 1e6 + 1000 (a fixed offset, like MotionRecorder.toWallMs). */
    private fun night(sig: TriggerSensor, steps: StepSensor, allowed: () -> Boolean = { true }) =
        NightMotion(sig, steps, allowed, bucketMs = 60_000, latencyUs = 60_000_000, toWallMs = { it / 1_000_000 + 1000 }, sink = sink)

    private fun s(seconds: Long) = seconds * 1_000_000_000L

    @Test fun `permitted night listens to both sensors and says so`() {
        val sig = FakeTrigger(); val st = FakeSteps()
        val n = night(sig, st)
        assertEquals(NightMotion.SIGNIFICANT or NightMotion.STEPS or NightMotion.PERMITTED, n.start())
        assertEquals(1, sig.requests)
        assertEquals(1, st.registers)
        assertEquals(60_000_000, st.latency)
        assertEquals(listOf(7), sources)
    }

    @Test fun `without the permission only significant motion is listened to`() {
        val sig = FakeTrigger(); val st = FakeSteps()
        assertEquals(NightMotion.SIGNIFICANT, night(sig, st, allowed = { false }).start())
        assertEquals(1, sig.requests)
        assertEquals(0, st.registers)
        assertEquals(listOf(1), sources)
    }

    @Test fun `a phone without a wake-up step detector still arms significant motion`() {
        val sig = FakeTrigger(); val st = FakeSteps(available = false)
        // permitted but no sensor: the morning reads "allowed, not seen" (5), not "refused" (1)
        assertEquals(NightMotion.SIGNIFICANT or NightMotion.PERMITTED, night(sig, st).start())
        assertEquals(1, sig.requests)
        assertEquals(0, st.registers)
        assertEquals(listOf(5), sources)
    }

    @Test fun `a refused registration is not reported as listened to`() {
        val st = FakeSteps(accept = false)
        assertEquals(NightMotion.SIGNIFICANT or NightMotion.PERMITTED, night(FakeTrigger(), st).start())
        assertEquals(listOf(5), sources)
    }

    @Test fun `no sensor at all is written as an empty source set`() {
        assertEquals(0, night(FakeTrigger(available = false), FakeSteps(available = false), allowed = { false }).start())
        assertEquals(listOf(0), sources)
    }

    @Test fun `permission granted during the night attaches the step detector once`() {
        var allowed = false
        val sig = FakeTrigger(); val st = FakeSteps()
        val n = night(sig, st, allowed = { allowed })
        n.start()
        allowed = true
        assertTrue(n.attachSteps())
        assertFalse(n.attachSteps())
        assertEquals(1, sig.requests)
        assertEquals(1, st.registers)
        assertEquals(listOf(1, 7), sources)
    }

    @Test fun `a grant whose sensor stays invisible is written once`() {
        var allowed = false
        val st = FakeSteps(available = false)
        val n = night(FakeTrigger(), st, allowed = { allowed })
        n.start()
        allowed = true
        assertTrue(n.attachSteps())
        assertFalse(n.attachSteps())
        assertEquals(listOf(1, 5), sources)
    }

    @Test fun `a bucket whose window and report latency have passed is written without a further step`() {
        val st = FakeSteps()
        val n = night(FakeTrigger(), st)
        n.start()
        st.step(s(59)); st.step(s(69))          // wall 60 s and 70 s, minute [60 s, 120 s)
        n.flushDue(nowWallMs = 179_999)          // the window ends at 120 s; a batched step may still come for 60 s
        assertTrue(buckets.isEmpty())
        n.flushDue(nowWallMs = 180_000)
        assertEquals(listOf(StepBucket(60_000, 70_000, 2)), buckets)
        n.flushDue(nowWallMs = 400_000)
        n.stop()
        assertEquals(1, buckets.size)
    }

    @Test fun `attaching outside a running night does nothing`() {
        val st = FakeSteps()
        val n = night(FakeTrigger(), st)
        assertFalse(n.attachSteps())
        n.start(); n.stop()
        assertFalse(n.attachSteps())
        assertEquals(1, st.registers)
    }

    @Test fun `steps are counted per wall-clock minute`() {
        val st = FakeSteps()
        val n = night(FakeTrigger(), st)
        n.start()
        // wall ms = elapsed + 1000: steps at wall 60.0 s, 70.0 s, 119.0 s fall in minute [60 s, 120 s)
        st.step(s(59)); st.step(s(69)); st.step(s(118))
        assertTrue(buckets.isEmpty())
        st.step(s(119)) // wall 120.0 s: next minute, the first bucket is written
        assertEquals(listOf(StepBucket(60_000, 119_000, 3)), buckets)
        n.stop()
        assertEquals(listOf(StepBucket(60_000, 119_000, 3), StepBucket(120_000, 120_000, 1)), buckets)
    }

    @Test fun `stop releases both sensors and writes nothing more`() {
        val sig = FakeTrigger(); val st = FakeSteps()
        val n = night(sig, st)
        n.start()
        n.stop()
        assertEquals(1, sig.cancels)
        assertEquals(1, st.unregisters)
        st.step(s(5)); sig.fire(s(5))
        assertTrue(buckets.isEmpty())
        assertTrue(motions.isEmpty())
    }

    @Test fun `significant motion is still recorded at wall time and re-armed`() {
        val sig = FakeTrigger()
        night(sig, FakeSteps()).start()
        sig.fire(s(10)); sig.fire(s(20))
        assertEquals(listOf(11_000L, 21_000L), motions)
        assertEquals(3, sig.requests)
    }
}
