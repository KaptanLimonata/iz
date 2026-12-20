package io.github.kaptanlimonata.iz.tracking

/**
 * A one-shot trigger sensor (significant motion): after it fires it disables itself and must be requested again.
 * Event times are elapsed-realtime nanoseconds, as Android reports them.
 */
interface TriggerSensor {
    val available: Boolean
    /** Arms the sensor once; returns false when it cannot be armed. */
    fun request(onTrigger: (elapsedNanos: Long) -> Unit): Boolean
    fun cancel()
}

/** Records every significant-motion event while started and re-arms the sensor after each one. */
class MotionRecorder(private val sensor: TriggerSensor, private val record: (elapsedNanos: Long) -> Unit) {
    @Volatile private var started = false

    /** Arms the sensor; false when the device has none (the service then runs without motion samples). */
    fun start(): Boolean {
        if (!sensor.available) return false
        started = true
        return arm()
    }

    fun stop() {
        started = false
        sensor.cancel()
    }

    private fun arm(): Boolean = sensor.request { at ->
        if (!started) return@request
        record(at)
        arm()
    }

    companion object {
        /** Wall-clock milliseconds of an event stamped with elapsed-realtime [eventNanos]. */
        fun toWallMs(eventNanos: Long, nowWallMs: Long, nowElapsedNanos: Long): Long =
            nowWallMs - (nowElapsedNanos - eventNanos) / 1_000_000L
    }
}
