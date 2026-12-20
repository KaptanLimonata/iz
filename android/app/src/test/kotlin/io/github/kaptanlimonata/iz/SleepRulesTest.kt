package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.data.importer.SleepTextParser
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

/**
 * Sleep statistics of architecture/tracking.md section 1 ("Uyku istatistikleri"): main sleep and
 * nap, recovery sleep, time in bed apart from the watch's sleep duration.
 */
class SleepRulesTest {
    private val rules = SleepRules(mainSleepMinutes = 180, recoveryGapHours = 24)
    private var nextId = 1L
    private fun s(bed: LocalDateTime?, wake: LocalDateTime?, flagged: Boolean = false) = Sleep(nextId++, bed, wake, flagged)
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)

    /** Three nights 23:00-07:00 (8 h each). */
    private val nights = listOf(s(t(1, 23), t(2, 7)), s(t(2, 23), t(3, 7)), s(t(3, 23), t(4, 7)))

    @Test fun `a nap does not move the averages`() {
        val nap = s(t(3, 14), t(3, 15))   // 60 minutes
        val with = SleepStats.summarize(nights + nap, rules)
        val without = SleepStats.summarize(nights, rules)
        assertEquals(without.avgMinutes, with.avgMinutes)
        assertEquals(without.avgBed, with.avgBed)
        assertEquals(without.medianMinutes, with.medianMinutes)
        assertEquals(1, with.napCount); assertEquals(60L, with.napMinutes)
        assertEquals(3, with.count)
        assertEquals(without.totalMinutes, with.totalMinutes)
    }

    @Test fun `the threshold minute is a main sleep, one minute less a nap`() {
        val main = s(t(5, 1), t(5, 4))          // exactly 180
        val nap = s(t(6, 1), t(6, 3, 59))       // 179
        val kinds = SleepStats.classify(listOf(main, nap), rules).associate { it.sleep.id to it.kind }
        assertEquals(SleepKind.MAIN, kinds[main.id]); assertEquals(SleepKind.NAP, kinds[nap.id])
    }

    @Test fun `flagged and half sessions stay out`() {
        val half = s(t(5, 23), null, flagged = true)
        val wakeOnly = s(null, t(6, 7), flagged = true)
        val flaggedFull = s(t(6, 23), t(7, 7), flagged = true)
        val kinds = SleepStats.classify(nights + listOf(half, wakeOnly, flaggedFull), rules).map { it.kind }
        assertEquals(3, kinds.count { it == SleepKind.MAIN }); assertEquals(3, kinds.count { it == SleepKind.EXCLUDED })
        assertEquals(3, SleepStats.summarize(nights + listOf(half, wakeOnly, flaggedFull), rules).count)
    }

    @Test fun `two main sleeps on one day are two samples`() {
        val a = s(t(10, 0), t(10, 4))   // 240
        val b = s(t(10, 13), t(10, 19)) // 360
        val sum = SleepStats.summarize(listOf(a, b), rules)
        assertEquals(2, sum.count); assertEquals(300.0, sum.avgMinutes!!, 0.0)
    }

    @Test fun `weekday and monthly values leave naps out`() {
        val nap = s(t(3, 14), t(3, 15))
        assertEquals(SleepStats.weekdayPattern(nights, rules), SleepStats.weekdayPattern(nights + nap, rules))
        assertEquals(SleepStats.monthly(nights, rules), SleepStats.monthly(nights + nap, rules))
        assertEquals(SleepStats.lastN(nights, 30, rules), SleepStats.lastN(nights + nap, 30, rules))
    }

    @Test fun `a main sleep exactly recoveryGapHours after the previous sleep is a recovery sleep, a minute earlier is not`() {
        val before = s(t(1, 23), t(2, 7))
        val exact = s(t(3, 7), t(3, 17))        // 24 h after 2 Dec 07:00
        assertEquals(SleepKind.RECOVERY, SleepStats.classify(listOf(before, exact), rules).last().kind)
        val early = s(t(3, 6, 59), t(3, 17))
        assertEquals(SleepKind.MAIN, SleepStats.classify(listOf(before, early), rules).last().kind)
        assertEquals(SleepKind.MAIN, SleepStats.classify(listOf(exact), rules).single().kind)   // no earlier sleep
    }

    @Test fun `a nap in between breaks the stretch`() {
        val before = s(t(1, 23), t(2, 7))
        val nap = s(t(2, 15), t(2, 16))
        val next = s(t(3, 7), t(3, 17))
        assertEquals(SleepKind.MAIN, SleepStats.classify(listOf(before, nap, next), rules).last().kind)
    }

    @Test fun `a recovery sleep leaves the averages but stays in the total, extremes and awake stretches`() {
        val recovery = s(t(5, 7), t(5, 19))    // 12 h, starts 24 h after 4 Dec 07:00
        val all = nights + recovery
        val sum = SleepStats.summarize(all, rules)
        assertEquals(SleepStats.summarize(nights, rules).avgMinutes, sum.avgMinutes)
        assertEquals(SleepStats.summarize(nights, rules).avgBed, sum.avgBed)
        assertEquals(3, sum.count)
        assertEquals(1, sum.recoveryCount); assertEquals(720L, sum.recoveryMinutes)
        assertEquals(3 * 480L + 720L, sum.totalMinutes)
        assertEquals(recovery.id, sum.longest!!.id)
        assertEquals(4, SleepStats.awakeStretches(all, rules).size + 1)
        assertTrue(SleepStats.awakeStretches(all, rules).any { it.first.id == nights.last().id && it.second == 24 * 60L })
        assertEquals(SleepStats.weekdayPattern(nights, rules), SleepStats.weekdayPattern(all, rules))
    }

    @Test fun `time in bed and the watch's sleep are two measures`() {
        val sum = SleepStats.summarize(nights, rules)
        assertEquals(480.0, sum.avgMinutes!!, 0.0)
        assertNull("no watch data in the code yet: never filled from time in bed", sum.avgSleepMinutes)
        assertTrue(SleepStats.nights(nights, rules).all { it.sleepMinutes == null && it.timeInBedMinutes == 480L })
    }

    @Test fun `the thresholds come from tracking json with their ranges`() {
        val shipped = TrackingConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(SleepRules(180, 24), shipped.sleepRules)
        val log = ArrayList<String>()
        assertEquals(SleepRules(180, 24), TrackingConfig.parse("""{"sleep":{"mainSleepMinutes":59,"recoveryGapHours":73}}""") { log += it }.sleepRules)
        assertEquals(2, log.size)
        assertEquals(SleepRules(360, 12), TrackingConfig.parse("""{"sleep":{"mainSleepMinutes":360,"recoveryGapHours":12}}""") { throw AssertionError(it) }.sleepRules)
        // mergeGapMinutes 30 in the shipped file, 0-120 (0: no merging)
        assertEquals(30, shipped.sleepRules.mergeGapMinutes)
        assertTrue(File("src/main/assets/tracking.json").readText().contains("\"mergeGapMinutes\": 30"))
        log.clear()
        assertEquals(30, TrackingConfig.parse("""{"sleep":{"mergeGapMinutes":121}}""") { log += it }.sleepRules.mergeGapMinutes)
        assertEquals(30, TrackingConfig.parse("""{"sleep":{"mergeGapMinutes":-1}}""") { log += it }.sleepRules.mergeGapMinutes)
        assertEquals(2, log.size)
        assertEquals(0, TrackingConfig.parse("""{"sleep":{"mergeGapMinutes":0}}""") { throw AssertionError(it) }.sleepRules.mergeGapMinutes)
        assertEquals(120, TrackingConfig.parse("""{"sleep":{"mergeGapMinutes":120}}""") { throw AssertionError(it) }.sleepRules.mergeGapMinutes)
    }

    @Test fun `the example file has 253 main sleeps and 1 nap`() {
        val text = javaClass.classLoader!!.getResourceAsStream("sleep_2026.txt")!!.bufferedReader(Charsets.UTF_8).readText()
        val sleeps = SleepTextParser.parse(text).sessions.mapIndexed { i, p -> Sleep(i + 1L, p.bedAt, p.wakeAt, p.flagged) }
        val kinds = SleepStats.classify(sleeps, rules).groupingBy { it.kind }.eachCount()
        assertEquals(253, (kinds[SleepKind.MAIN] ?: 0) + (kinds[SleepKind.RECOVERY] ?: 0))
        assertEquals(1, kinds[SleepKind.NAP])
    }
}
