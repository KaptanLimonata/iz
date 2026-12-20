package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.PassiveValue
import io.github.kaptanlimonata.iz.domain.ScreenEvent
import io.github.kaptanlimonata.iz.domain.ScreenEventType
import io.github.kaptanlimonata.iz.domain.ScreenSample
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Slice 4 rules (architecture/tracking.md sections 1, 5, 7; passive-sources.md rows 4, 6, 7): screen intervals from
 * usage events, unlocks, which notification counts, charging state rows, the effective value of a corrected day.
 */
class PassiveRulesTest {
    /** Türkiye's +03:00: local midnight is 21:00 UTC (the emulator runs in GMT, the phone does not). */
    private val zone = ZoneOffset.ofHours(3)
    private fun ms(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m).toInstant(zone).toEpochMilli()
    private fun e(day: Int, h: Int, m: Int, type: ScreenEventType) = ScreenEvent(ms(day, h, m), type)
    private fun on(s: ScreenSample) = s.kind == ScreenTime.SCREEN_ON

    @Test fun `an on-off pair is one interval in minutes`() {
        val r = ScreenTime.poll(listOf(e(17, 10, 0, ScreenEventType.ON), e(17, 10, 25, ScreenEventType.OFF)), null, ms(17, 9), ms(17, 12), zone)
        assertEquals(listOf(ScreenSample(ms(17, 10), ms(17, 10, 25), ScreenTime.SCREEN_ON, 25.0)), r.samples)
        assertNull(r.onSince)
    }

    @Test fun `an interval across local midnight is split at it`() {
        val r = ScreenTime.poll(listOf(e(17, 23, 50, ScreenEventType.ON), e(18, 0, 20, ScreenEventType.OFF)), null, ms(17, 23), ms(18, 1), zone)
        assertEquals(listOf(10.0, 20.0), r.samples.filter(::on).map { it.value })
        assertEquals(ms(18, 0), r.samples[0].endMs); assertEquals(ms(18, 0), r.samples[1].startMs)
        assertEquals(mapOf(LocalDate.of(2026, 12, 17) to 10.0, LocalDate.of(2026, 12, 18) to 20.0), ScreenTime.minutesByDay(r.samples, zone))
    }

    @Test fun `a screen still on at the poll is counted up to it and carried, never twice`() {
        val first = ScreenTime.poll(listOf(e(17, 10, 0, ScreenEventType.ON)), null, ms(17, 9), ms(17, 10, 30), zone)
        assertEquals(listOf(30.0), first.samples.map { it.value })
        assertEquals(ms(17, 10, 30), first.onSince)
        val second = ScreenTime.poll(listOf(e(17, 10, 45, ScreenEventType.OFF)), first.onSince, ms(17, 10, 30), ms(17, 11), zone)
        assertEquals(listOf(ScreenSample(ms(17, 10, 30), ms(17, 10, 45), ScreenTime.SCREEN_ON, 15.0)), second.samples)
        assertEquals(45.0, (first.samples + second.samples).sumOf { it.value }, 0.0)
    }

    @Test fun `a shutdown closes the interval and a repeated on does not restart it`() {
        val r = ScreenTime.poll(listOf(e(17, 10, 0, ScreenEventType.ON), e(17, 10, 5, ScreenEventType.ON), e(17, 10, 20, ScreenEventType.SHUTDOWN),
            e(17, 10, 30, ScreenEventType.STARTUP)), null, ms(17, 9), ms(17, 11), zone)
        assertEquals(listOf(20.0), r.samples.map { it.value }); assertNull(r.onSince)
    }

    @Test fun `an unlock is a point sample of value 1`() {
        val r = ScreenTime.poll(listOf(e(17, 10, 0, ScreenEventType.ON), e(17, 10, 1, ScreenEventType.UNLOCK), e(17, 10, 5, ScreenEventType.OFF)), null, ms(17, 9), ms(17, 11), zone)
        val u = r.samples.single { it.kind == ScreenTime.UNLOCK }
        assertEquals(ms(17, 10, 1), u.startMs); assertEquals(u.startMs, u.endMs); assertEquals(1.0, u.value, 0.0)
        assertEquals(mapOf(LocalDate.of(2026, 12, 17) to 1), ScreenTime.unlocksByDay(r.samples, zone))
    }

    @Test fun `the first poll and an old cursor read back only lookbackHours, and an old carried state is dropped`() {
        val now = ms(17, 12)
        assertEquals(now - 48 * 3_600_000L, ScreenTime.readFrom(null, now, lookbackHours = 48))
        assertEquals(ms(17, 6), ScreenTime.readFrom(ms(17, 6), now, 48))
        assertEquals(now - 48 * 3_600_000L, ScreenTime.readFrom(ms(10, 6), now, 48))
        assertNull(ScreenTime.carried(onSince = ms(10, 6), cursor = ms(10, 6), from = now - 48 * 3_600_000L))
        assertEquals(ms(17, 6), ScreenTime.carried(onSince = ms(17, 6), cursor = ms(17, 6), from = ms(17, 6)))
    }

    @Test fun `which notification counts`() {
        val own = "io.github.kaptanlimonata.iz"
        assertTrue(NotificationRule.counts("com.whatsapp", own, ongoing = false, groupSummary = false, seenKey = false))
        assertFalse("İz's own cards", NotificationRule.counts(own, own, false, false, false))
        assertFalse("İz's debug build too", NotificationRule.counts("io.github.kaptanlimonata.iz.debug", "io.github.kaptanlimonata.iz.debug", false, false, false))
        assertFalse("ongoing", NotificationRule.counts("com.spotify.music", own, true, false, false))
        assertFalse("group summary", NotificationRule.counts("com.whatsapp", own, false, true, false))
        assertFalse("an update of a key already counted", NotificationRule.counts("com.whatsapp", own, false, false, true))
    }

    @Test fun `notifications are counted per hour`() {
        assertEquals(ms(17, 10), NotificationRule.hourStart(ms(17, 10, 59) + 59_000))
        assertEquals(ms(17, 11), NotificationRule.hourStart(ms(17, 11, 0)))
    }

    @Test fun `a plugged row is written only when the state changes`() {
        assertTrue(PassiveValue.pluggedChanged(last = null, pluggedNow = false))
        assertFalse(PassiveValue.pluggedChanged(last = 0.0, pluggedNow = false))
        assertTrue(PassiveValue.pluggedChanged(last = 0.0, pluggedNow = true))
    }

    @Test fun `the effective value of a day`() {
        assertEquals(120.0, PassiveValue.effective(source = 120.0, override = null, hidden = false)!!, 0.0)
        assertEquals(90.0, PassiveValue.effective(source = 120.0, override = 90.0, hidden = false)!!, 0.0)
        assertEquals(90.0, PassiveValue.effective(source = null, override = 90.0, hidden = false)!!, 0.0)   // the correction writes a day without data
        assertNull(PassiveValue.effective(source = null, override = null, hidden = false))
        assertNull(PassiveValue.effective(source = 120.0, override = null, hidden = true))
    }

    @Test fun `override ranges`() {
        assertNull(PassiveValue.checkOverride("screen_on", 1440.0)); assertTrue(PassiveValue.checkOverride("screen_on", 1441.0) != null)
        assertNull(PassiveValue.checkOverride("notifications", 0.0)); assertTrue(PassiveValue.checkOverride("notifications", 10001.0) != null)
        assertNull(PassiveValue.checkOverride("steps", 100000.0)); assertTrue(PassiveValue.checkOverride("steps", -1.0) != null)
        assertTrue("heart rate is not in İz", PassiveValue.checkOverride("heart_rate", 60.0) != null)
        assertTrue("unlocks are not corrected", PassiveValue.checkOverride("unlock", 3.0) != null)
        assertTrue("charging is not corrected", PassiveValue.checkOverride("plugged", 1.0) != null)
    }

    @Test fun `collection numbers come from tracking json with their ranges`() {
        val shipped = TrackingConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(6, shipped.pollIntervalHours); assertEquals(48, shipped.usageLookbackHours)
        val log = ArrayList<String>()
        val c = TrackingConfig.parse("""{"collection":{"pollIntervalHours":25,"usageLookbackHours":0}}""") { log += it }
        assertEquals(6, c.pollIntervalHours); assertEquals(48, c.usageLookbackHours); assertEquals(2, log.size)
    }

    @Test fun `a day is a value only where coverage reaches it, and zero there without events`() {
        val d17 = LocalDate.of(2026, 12, 17); val d18 = LocalDate.of(2026, 12, 18); val d19 = LocalDate.of(2026, 12, 19)
        // coverage 17 Dec 20:00 to 18 Dec 02:00 local; screen 30 minutes on the 17th
        val cov = listOf(ms(17, 20) to ms(18, 2))
        val days = PassiveValue.daily(mapOf(d17 to 30.0), cov, d17, d19, zone)
        assertEquals(mapOf(d17 to 30.0, d18 to 0.0, d19 to null), days)
    }
}
