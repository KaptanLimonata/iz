package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.SessionLimits
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Reader of assets/tracking.json: valid values, out-of-range values, missing or broken file. */
class TrackingConfigTest {
    private val logs = mutableListOf<String>()
    private fun parse(text: String?) = TrackingConfig.parse(text) { logs += it }

    @Test fun `valid values are read`() {
        val c = parse("""{"sessions": {"misTapMinutes": 2, "openLimitHours": {"default": 8, "sleep": 16, "reading": 3}}}""")
        assertEquals(SessionLimits(2, 16), c.sessionLimits("sleep"))
        assertEquals(SessionLimits(2, 3), c.sessionLimits("reading"))
        assertEquals(SessionLimits(2, 8), c.sessionLimits(null))
        assertEquals(SessionLimits(2, 8), c.sessionLimits("meal"))
        assertTrue(logs.toString(), logs.isEmpty())
    }

    @Test fun `out of range values fall back to the default and are logged`() {
        val c = parse("""{"sessions": {"misTapMinutes": 9, "openLimitHours": {"default": 0, "sleep": 49, "reading": 4}}}""")
        assertEquals(SessionLimits(0, 20), c.sessionLimits("sleep"))
        assertEquals(SessionLimits(0, 6), c.sessionLimits(null))
        assertEquals(SessionLimits(0, 4), c.sessionLimits("reading"))
        assertEquals(logs.toString(), 3, logs.size)
        assertTrue(logs.toString(), logs.any { "misTapMinutes" in it } && logs.any { "sleep" in it } && logs.any { "default" in it })
    }

    @Test fun `sleep service heartbeat is read and range checked`() {
        assertEquals(20, parse("""{"sleepService": {"heartbeatMinutes": 20}}""").sleepHeartbeatMinutes)
        assertTrue(logs.toString(), logs.isEmpty())
        assertEquals(15, parse("""{"sleepService": {"heartbeatMinutes": 5}}""").sleepHeartbeatMinutes)
        assertEquals(15, parse("""{"sleepService": {"heartbeatMinutes": 61}}""").sleepHeartbeatMinutes)
        assertEquals(logs.toString(), 2, logs.size)
        assertTrue(logs.toString(), logs.all { "sleepService.heartbeatMinutes" in it })
    }

    @Test fun `step detector latency and bucket are read and range checked`() {
        val c = parse("""{"sleepService": {"stepReportLatencySeconds": 120, "stepBucketSeconds": 300}}""")
        assertEquals(120, c.stepReportLatencySeconds)
        assertEquals(300, c.stepBucketSeconds)
        assertTrue(logs.toString(), logs.isEmpty())
        assertEquals(60, TrackingConfig.DEFAULT.stepReportLatencySeconds)
        assertEquals(60, TrackingConfig.DEFAULT.stepBucketSeconds)
        val bad = parse("""{"sleepService": {"stepReportLatencySeconds": 301, "stepBucketSeconds": 9}}""")
        assertEquals(60, bad.stepReportLatencySeconds)
        assertEquals(60, bad.stepBucketSeconds)
        assertEquals(logs.toString(), 2, logs.size)
        assertEquals(0, parse("""{"sleepService": {"stepReportLatencySeconds": 0}}""").stepReportLatencySeconds)
        assertEquals(600, parse("""{"sleepService": {"stepBucketSeconds": 600}}""").stepBucketSeconds)
        assertEquals(logs.toString(), 2, logs.size)
    }

    @Test fun `wrong value types fall back to the default and are logged`() {
        val c = parse("""{"sessions": {"misTapMinutes": "two", "openLimitHours": {"sleep": 2.5}}}""")
        assertEquals(TrackingConfig.DEFAULT, c)
        assertEquals(logs.toString(), 2, logs.size)
    }

    @Test fun `missing keys use the defaults without complaint`() {
        assertEquals(TrackingConfig.DEFAULT, parse("""{"sessions": {}}"""))
        assertEquals(TrackingConfig.DEFAULT, parse("{}"))
        assertTrue(logs.toString(), logs.isEmpty())
    }

    @Test fun `missing file uses the defaults and is logged`() {
        assertEquals(TrackingConfig.DEFAULT, parse(null))
        assertEquals(1, logs.size)
    }

    @Test fun `malformed file uses the defaults and is logged`() {
        assertEquals(TrackingConfig.DEFAULT, parse("{ not json"))
        assertEquals(1, logs.size)
    }

    @Test fun `the shipped tracking json is valid and equals the defaults`() {
        val shipped = File("src/main/assets/tracking.json").readText(Charsets.UTF_8)
        assertEquals(TrackingConfig.DEFAULT, parse(shipped))
        assertTrue(logs.toString(), logs.isEmpty())
    }
}
