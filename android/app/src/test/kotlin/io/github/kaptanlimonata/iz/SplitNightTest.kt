package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.AwakeDays
import io.github.kaptanlimonata.iz.domain.MoodRhythm
import io.github.kaptanlimonata.iz.domain.RhythmConfig
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.domain.SleepStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * A sleep that ends and a next one that starts at most mergeGapMinutes (30) later are one night: bedtime
 * of the first part, wake-up of the last, time in bed the parts' sum (the awake gap out). The main, nap and recovery
 * rules apply to the night. The records stay separate sessions; the merge is in the computation.
 */
class SplitNightTest {
    private val rules = SleepRules()                    // mainSleepMinutes 180, recoveryGapHours 24, mergeGapMinutes 30
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private var id = 0L
    private fun s(bed: LocalDateTime, wake: LocalDateTime) = Sleep(++id, bed, wake)
    private val before = s(t(16, 23, 30), t(17, 7, 30))            // the night before, a plain main sleep

    @Test fun `two parts 17 minutes apart are one main sleep, time in bed the parts' sum`() {
        val a = s(t(18, 0, 52), t(18, 7, 41)); val b = s(t(18, 7, 58), t(18, 11, 26))
        val nights = SleepStats.classify(listOf(before, a, b), rules).filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(2, nights.size)
        val n = nights.last()
        assertEquals(SleepKind.MAIN, n.kind)
        assertEquals(t(18, 0, 52), n.sleep.bedAt); assertEquals(t(18, 11, 26), n.sleep.wakeAt)
        assertEquals(409L + 208, n.sleep.durationMinutes)
        assertEquals(listOf(a.id, b.id), n.sleep.parts.map { it.id })
        val summary = SleepStats.summarize(listOf(a, b), rules)
        assertEquals("one night in the average", 1, summary.count)
        assertEquals(617.0, summary.avgMinutes!!, 0.0)
        assertEquals(0, summary.napCount)
        assertEquals(listOf(617L), SleepStats.nights(listOf(a, b), rules).map { it.timeInBedMinutes })
    }

    @Test fun `a gap of exactly 30 minutes merges, 31 does not`() {
        val a = s(t(17, 23), t(18, 6))
        val merged = SleepStats.classify(listOf(a, s(t(18, 6, 30), t(18, 8, 30))), rules).filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(1, merged.size); assertEquals(540L, merged.single().sleep.durationMinutes)
        val apart = SleepStats.classify(listOf(a, s(t(18, 6, 31), t(18, 8, 31))), rules).filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(listOf(SleepKind.MAIN, SleepKind.NAP), apart.map { it.kind })
    }

    @Test fun `a short second part joins the night and is no nap`() {
        val n = SleepStats.classify(listOf(before, s(t(17, 23), t(18, 7)), s(t(18, 7, 10), t(18, 7, 40))), rules).filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(listOf(SleepKind.MAIN, SleepKind.MAIN), n.map { it.kind })
        assertEquals(510L, n.last().sleep.durationMinutes)
        assertEquals(0, SleepStats.summarize(listOf(before, s(t(17, 23), t(18, 7)), s(t(18, 7, 10), t(18, 7, 40))), rules).napCount)
    }

    @Test fun `three parts chain into one night`() {
        val n = SleepStats.classify(listOf(s(t(17, 23), t(18, 2)), s(t(18, 2, 20), t(18, 5)), s(t(18, 5, 15), t(18, 8))), rules)
            .filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(1, n.size)
        assertEquals(t(17, 23), n.single().sleep.bedAt); assertEquals(t(18, 8), n.single().sleep.wakeAt)
        assertEquals(180L + 160 + 165, n.single().sleep.durationMinutes)
    }

    @Test fun `parts that are each naps make a main sleep together`() {
        val n = SleepStats.classify(listOf(s(t(18, 0), t(18, 2)), s(t(18, 2, 15), t(18, 4))), rules).filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(listOf(SleepKind.MAIN), n.map { it.kind })
    }

    @Test fun `mergeGapMinutes 0 keeps every part a sleep of its own`() {
        val off = SleepRules(mergeGapMinutes = 0)
        val a = s(t(18, 0, 52), t(18, 7, 41)); val b = s(t(18, 7, 58), t(18, 11, 26))
        val n = SleepStats.classify(listOf(before, a, b), off).filter { it.kind != SleepKind.EXCLUDED }
        assertEquals(listOf(before.id, a.id, b.id), n.map { it.sleep.id })
        assertEquals(listOf(SleepKind.MAIN, SleepKind.MAIN, SleepKind.MAIN), n.map { it.kind })
        assertEquals(0..120, SleepRules.MERGE_RANGE)
    }

    @Test fun `the rhythm's wake-up and the awake day come from the merged night`() {
        val cfg = RhythmConfig()
        val a = s(t(18, 0, 52), t(18, 7, 41)); val b = s(t(18, 7, 58), t(18, 11, 26))
        // between the parts the second sleep runs: no rhythm times
        assertTrue(MoodRhythm.plan(listOf(before, a, Sleep(b.id, b.bedAt, null)), t(18, 9), sleepRunning = true, rules, cfg).times.isEmpty())
        // after the last wake-up: W is 11:26
        val p = MoodRhythm.plan(listOf(before, a, b), t(18, 11, 31), sleepRunning = false, rules, cfg)
        assertEquals(t(18, 11, 26), p.wake)
        assertEquals(listOf(t(18, 12, 56), t(18, 16, 56), t(18, 20, 56), t(19, 0, 56)), p.times)
        val days = AwakeDays(listOf(before, a, b), rules, cfg.wakeWindowHours)
        assertEquals(t(18, 11, 26), days.day(LocalDate.of(2026, 12, 18))!!.from)
        assertEquals(t(17, 7, 30), days.wakeUp(t(18, 0, 30)))
    }
}
