package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.HealthRules
import io.github.kaptanlimonata.iz.domain.SleepStage
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Slice 5 rules (architecture/tracking.md section 1: "Akıllı saat ve kaynak sırası", "Uykuya dalma süresi",
 * "Uyku istatistikleri"): steps counted once, the watch's sleep duration and stages, sleep latency, time base.
 */
class HealthRulesTest {
    private val zone = ZoneOffset.ofHours(3)
    private fun ms(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m).toInstant(zone).toEpochMilli()
    private fun min(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m).let { it.toLocalDate().toEpochDay() * 1440 + it.hour * 60 + it.minute }
    private val d17 = LocalDate.of(2026, 12, 17)
    private val d18 = LocalDate.of(2026, 12, 18)

    // ---------- steps ----------
    @Test fun `a watch record and the phone's record of the same walk count once, the watch's`() {
        val watch = StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH)
        val phone = StepRecord("p1", ms(17, 10), ms(17, 11), 900, StepDevice.PHONE)
        assertEquals(mapOf(d17 to 1000.0), HealthRules.stepsByDay(listOf(phone, watch), zone))
    }

    @Test fun `a partial overlap counts the uncovered part of the lower-priority record by its share of time`() {
        val watch = StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH)
        val phone = StepRecord("p1", ms(17, 10, 30), ms(17, 11, 30), 600, StepDevice.PHONE)   // half outside the watch's hour
        assertEquals(1300.0, HealthRules.stepsByDay(listOf(watch, phone), zone)[d17]!!, 1e-9)
    }

    @Test fun `the same record delivered twice counts once, and an unknown device ranks last`() {
        val a = StepRecord("x", ms(17, 9), ms(17, 9, 30), 300, null)
        val w = StepRecord("w", ms(17, 9), ms(17, 9, 30), 280, StepDevice.WATCH)
        assertEquals(mapOf(d17 to 300.0), HealthRules.stepsByDay(listOf(a, a), zone))
        assertEquals(mapOf(d17 to 280.0), HealthRules.stepsByDay(listOf(a, w), zone))
    }

    @Test fun `a record across local midnight is split by its share of time, and a day without records is absent`() {
        val r = StepRecord("n", ms(17, 23, 30), ms(18, 0, 30), 600, StepDevice.WATCH)
        assertEquals(mapOf(d17 to 300.0, d18 to 300.0), HealthRules.stepsByDay(listOf(r), zone))
        assertEquals(emptyMap<LocalDate, Double>(), HealthRules.stepsByDay(emptyList(), zone))
    }

    // ---------- the watch's sleep ----------
    private val night = WatchSleep("s1", ms(16, 23, 30), ms(17, 7, 30), listOf(
        SleepStage(ms(16, 23, 30), ms(16, 23, 50), SleepStage.AWAKE_IN_BED),
        SleepStage(ms(16, 23, 50), ms(17, 3, 0), SleepStage.LIGHT),
        SleepStage(ms(17, 3, 0), ms(17, 3, 20), SleepStage.AWAKE),
        SleepStage(ms(17, 3, 20), ms(17, 7, 0), SleepStage.DEEP),
        SleepStage(ms(17, 7, 0), ms(17, 7, 30), SleepStage.OUT_OF_BED),
    ))

    @Test fun `sleep duration is the sum of the sleeping stages, falling asleep the first one, waking the last one`() {
        assertEquals(190.0 + 220.0, HealthRules.sleepMinutes(night), 1e-9)
        assertEquals(ms(16, 23, 50), HealthRules.fellAsleep(night))
        assertEquals(ms(17, 7, 0), HealthRules.wokeUp(night))
        val plain = WatchSleep("s2", ms(16, 23, 0), ms(17, 6, 0), emptyList())   // no stages: the whole record
        assertEquals(420.0, HealthRules.sleepMinutes(plain), 1e-9)
        assertEquals(ms(16, 23, 0), HealthRules.fellAsleep(plain))
        assertEquals(0.0, HealthRules.sleepMinutes(WatchSleep("s3", ms(16, 23, 0), ms(16, 23, 30), listOf(SleepStage(ms(16, 23, 0), ms(16, 23, 30), SleepStage.UNKNOWN)))), 0.0)
    }

    @Test fun `the watch's sleep of a manual sleep is every record overlapping it`() {
        val other = WatchSleep("s9", ms(17, 14, 0), ms(17, 15, 0), emptyList())
        assertEquals(410.0, HealthRules.sleepOf(min(16, 23, 10), min(17, 7, 40), listOf(night, other), zone)!!, 1e-9)
        assertNull("saat verisi yok", HealthRules.sleepOf(min(15, 23), min(16, 7), listOf(night, other), zone))
    }

    // ---------- sleep latency ----------
    @Test fun `latency is falling asleep minus bedtime within the session and the limit`() {
        // bed 23:10, the watch's first sleeping stage 23:50 → 40 minutes
        assertEquals(40L, HealthRules.latency(min(16, 23, 10), min(17, 7, 40), listOf(night), zone, maxMinutes = 180))
        // no overlap
        assertNull(HealthRules.latency(min(15, 23), min(16, 7), listOf(night), zone, 180))
        // negative: asleep before the bedtime entered
        assertNull(HealthRules.latency(min(17, 0, 0), min(17, 7, 40), listOf(night), zone, 180))
        // above the limit, and exactly at it
        assertNull(HealthRules.latency(min(16, 23, 10), min(17, 7, 40), listOf(night), zone, maxMinutes = 39))
        assertEquals(40L, HealthRules.latency(min(16, 23, 10), min(17, 7, 40), listOf(night), zone, maxMinutes = 40))
    }

    // ---------- time base ----------
    @Test fun `an instant becomes naive local minutes with its own offset, else the zone's`() {
        assertEquals(min(17, 10, 0), HealthRules.localMinutes(ms(17, 10), offsetSeconds = 3 * 3600, zone = ZoneOffset.UTC))
        assertEquals(min(17, 10, 0), HealthRules.localMinutes(ms(17, 10), offsetSeconds = null, zone = zone))
    }

    @Test fun `health numbers come from tracking json with their ranges`() {
        val shipped = TrackingConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(180, shipped.maxLatencyMinutes); assertEquals(30, shipped.healthHistoryDays)
        val log = ArrayList<String>()
        val c = TrackingConfig.parse("""{"health":{"maxLatencyMinutes":29,"historyDays":0}}""") { log += it }
        assertEquals(180, c.maxLatencyMinutes); assertEquals(30, c.healthHistoryDays); assertEquals(2, log.size)
    }

    @Test fun `overlapping watch records count each minute of sleep once`() {
        val a = WatchSleep("a", ms(16, 23, 0), ms(17, 7, 0), emptyList())   // 480 min
        val b = WatchSleep("b", ms(17, 1, 0), ms(17, 9, 0), emptyList())    // 480 min, 360 of them inside a
        assertEquals(600.0, HealthRules.sleepOf(min(16, 22, 0), min(17, 9, 30), listOf(a, b), zone)!!, 1e-9)
        assertEquals(600.0, HealthRules.sleepMinutes(listOf(a, b)), 1e-9)
    }

    /**
     * A year of hourly records from the watch and the phone (17 520) is summed quickly enough for every Durum read
     * (a scan of every earlier record per record takes seconds for a few thousand records).
     */
    @Test fun `a year of hourly records from two devices is counted once and quickly`() {
        val start = LocalDateTime.of(2026, 1, 1, 0, 0).toInstant(zone).toEpochMilli()
        val hour = 3_600_000L
        val records = (0 until 8760).flatMap { h ->
            val a = start + h * hour
            listOf(StepRecord("w$h", a, a + hour, 100, StepDevice.WATCH), StepRecord("p$h", a + hour / 2, a + hour + hour / 2, 60, StepDevice.PHONE))
        }.shuffled(java.util.Random(30))
        val t0 = System.nanoTime()
        val days = HealthRules.stepsByDay(records, zone)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals("365 days and the 1st of the next year", 366, days.size)
        assertEquals("the watch's 2400 a day; the phone's halves fall on the watch's hours", 2400.0, days[LocalDate.of(2026, 6, 1)]!!, 1e-6)
        assertEquals("the phone's last half hour, past the watch's year, counts", 8760 * 100.0 + 30.0, days.values.sum(), 1e-6)
        assertTrue("took $ms ms", ms < 1000)
    }
}
