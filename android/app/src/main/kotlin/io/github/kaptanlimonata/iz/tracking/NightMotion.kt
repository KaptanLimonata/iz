package io.github.kaptanlimonata.iz.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/** A streaming wake-up sensor (the step detector): every step is one event with its elapsed-realtime nanos. */
interface StepSensor {
    val available: Boolean
    /** Starts delivery with at most [latencyUs] batching delay; false when the system refuses. */
    fun register(latencyUs: Int, onStep: (elapsedNanos: Long) -> Unit): Boolean
    fun unregister()
}

/** Steps counted inside one wall-clock bucket: first step, last step (epoch ms) and their number. */
data class StepBucket(val startMs: Long, val endMs: Long, val count: Int)

/**
 * The night's motion sources while a sleep session runs (architecture/tracking.md section 5): significant motion
 * always, re-armed after each event; the wake-up step detector only when [stepsAllowed] (ACTIVITY_RECOGNITION).
 * Steps are counted per [bucketMs] wall-clock bucket (aligned to the epoch); a bucket is written when a
 * step falls into a later bucket, when [flushDue] finds its window and the report latency passed, or when the night
 * stops. The night's state is written as a [Sink.sources] bit mask at the start and on every change: [SIGNIFICANT]
 * and [STEPS] are the sensors listened to, [PERMITTED] says the step permission was there (so "allowed but the
 * sensor was not seen" reads apart from "refused").
 */
class NightMotion(
    significant: TriggerSensor,
    private val steps: StepSensor,
    private val stepsAllowed: () -> Boolean,
    private val bucketMs: Long,
    private val latencyUs: Int,
    private val toWallMs: (elapsedNanos: Long) -> Long,
    private val sink: Sink,
) {
    interface Sink {
        fun motion(atMs: Long)
        fun steps(bucket: StepBucket)
        fun sources(mask: Int)
    }

    private val significantRecorder = MotionRecorder(significant) { sink.motion(toWallMs(it)) }
    private var running = false
    private var mask = 0
    private var bucket: StepBucket? = null

    /** Starts listening; returns and writes the mask. */
    @Synchronized fun start(): Int {
        if (running) return mask
        running = true
        mask = if (significantRecorder.start()) SIGNIFICANT else 0
        updateSteps()
        sink.sources(mask)
        return mask
    }

    /** Re-reads the permission during a running night (granted after the start); true when the mask changed. */
    @Synchronized fun attachSteps(): Boolean {
        if (!running) return false
        val changed = updateSteps()
        if (changed) sink.sources(mask)
        return changed
    }

    @Synchronized fun stop() {
        if (!running) return
        running = false
        significantRecorder.stop()
        if (mask and STEPS != 0) steps.unregister()
        mask = 0
        bucket?.let(sink::steps)
        bucket = null
    }

    /** Writes the open bucket once its window and the report latency have passed (called on the heartbeat). */
    @Synchronized fun flushDue(nowWallMs: Long) {
        val b = bucket ?: return
        val windowEnd = (Math.floorDiv(b.startMs, bucketMs) + 1) * bucketMs
        if (nowWallMs < windowEnd + latencyUs / 1000L) return
        sink.steps(b)
        bucket = null
    }

    /** Sets [PERMITTED] and registers the step detector when allowed; true when the mask changed. */
    private fun updateSteps(): Boolean {
        if (!stepsAllowed()) return false
        var m = mask or PERMITTED
        if (m and STEPS == 0 && steps.available && steps.register(latencyUs, ::onStep)) m = m or STEPS
        val changed = m != mask
        mask = m
        return changed
    }

    @Synchronized private fun onStep(elapsedNanos: Long) {
        if (!running) return
        val at = toWallMs(elapsedNanos)
        val b = bucket
        bucket = when {
            b == null -> StepBucket(at, at, 1)
            Math.floorDiv(at, bucketMs) == Math.floorDiv(b.startMs, bucketMs) -> StepBucket(b.startMs, maxOf(b.endMs, at), b.count + 1)
            else -> { sink.steps(b); StepBucket(at, at, 1) }
        }
    }

    companion object {
        const val SIGNIFICANT = 1
        const val STEPS = 2
        const val PERMITTED = 4
    }
}

/**
 * The wake-up step detector only: the non-wake-up one keeps its events in a hardware FIFO while the phone sleeps
 * and loses the oldest when it fills (architecture/tracking.md section 5). Whether a permission granted while the
 * process runs makes the sensor visible to that process is unknown; [NightMotion.PERMITTED] without
 * [NightMotion.STEPS] in the morning's sources sample shows it.
 */
class AndroidWakeUpStepDetector(context: Context) : StepSensor {
    private val manager = context.getSystemService(SensorManager::class.java)
    private var listener: SensorEventListener? = null

    private fun sensor(): Sensor? = manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR, true)

    override val available: Boolean get() = sensor() != null

    override fun register(latencyUs: Int, onStep: (elapsedNanos: Long) -> Unit): Boolean {
        val s = sensor() ?: return false
        val l = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = onStep(event.timestamp)
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (!manager.registerListener(l, s, SensorManager.SENSOR_DELAY_NORMAL, latencyUs)) return false
        listener = l
        return true
    }

    override fun unregister() {
        listener?.let(manager::unregisterListener)
        listener = null
    }
}
