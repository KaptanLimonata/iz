package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.MoodRef
import io.github.kaptanlimonata.iz.domain.MoodRhythm
import io.github.kaptanlimonata.iz.domain.RhythmConfig
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.reminders.ReminderSettings
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The mood rhythm of architecture/tracking.md section 4. */
class RhythmRulesTest {
    private val cfg = RhythmConfig()
    private val rules = SleepRules()
    private var id = 1L
    private fun s(bed: LocalDateTime?, wake: LocalDateTime?, flagged: Boolean = false) = Sleep(id++, bed, wake, flagged)
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private val night = s(t(16, 23), t(17, 8))

    @Test fun `four times from 90 minutes after waking, four hours apart`() {
        assertEquals(listOf(t(17, 9, 30), t(17, 13, 30), t(17, 17, 30), t(17, 21, 30)), MoodRhythm.times(t(17, 8), cfg))
        val p = MoodRhythm.plan(listOf(night), t(17, 8, 5), sleepRunning = false, rules, cfg)
        assertEquals(t(17, 8), p.wake)
        assertEquals(listOf(t(17, 9, 30), t(17, 13, 30), t(17, 17, 30), t(17, 21, 30)), p.times)
    }

    @Test fun `past times are not set`() {
        assertEquals(listOf(t(17, 17, 30), t(17, 21, 30)), MoodRhythm.plan(listOf(night), t(17, 14), false, rules, cfg).times)
    }

    @Test fun `without a wake-up the day runs from the fallback wake time and only later times are set`() {
        val p = MoodRhythm.plan(emptyList(), t(17, 10), false, rules, cfg)
        assertNull(p.wake)
        assertEquals(listOf(t(17, 13), t(17, 17), t(17, 21)), p.times)   // from 07:30: 09:00 is past
        assertEquals(t(18, 0), p.resyncAt)                              // the next day gets its own fallback
    }

    @Test fun `a wake-up older than the window falls back and the plan re-syncs when it ages out`() {
        val p = MoodRhythm.plan(listOf(night), t(17, 12), false, rules, cfg)
        assertEquals(t(18, 4), p.resyncAt)                              // W + wakeWindowHours (20)
        val later = MoodRhythm.plan(listOf(night), t(18, 5), false, rules, cfg)
        assertNull(later.wake)
        assertEquals(listOf(t(18, 9), t(18, 13), t(18, 17), t(18, 21)), later.times)
    }

    @Test fun `no notification while sleep runs`() {
        assertTrue(MoodRhythm.plan(listOf(night), t(17, 8, 5), sleepRunning = true, rules, cfg).times.isEmpty())
        assertFalse(MoodRhythm.shouldNotify(t(17, 9, 30), sleepRunning = true, moodTimes = emptyList(), cfg = cfg))
    }

    @Test fun `a record within skipIfRecentMinutes before the time skips it`() {
        assertFalse(MoodRhythm.shouldNotify(t(17, 13, 30), false, listOf(t(17, 12, 31)), cfg))
        assertTrue(MoodRhythm.shouldNotify(t(17, 13, 30), false, listOf(t(17, 12, 29)), cfg))
        assertTrue(MoodRhythm.shouldNotify(t(17, 13, 30), false, listOf(t(17, 13, 31)), cfg))   // after the time: not "before"
    }

    @Test fun `a nap and a wake-only half session do not move the wake-up`() {
        val nap = s(t(17, 14), t(17, 15))
        val half = s(null, t(17, 16), flagged = true)
        assertEquals(t(17, 8), MoodRhythm.wakeUp(listOf(night, nap, half), t(17, 16, 30), rules, cfg))
    }

    @Test fun `deleting the wake-up recomputes from what is left`() {
        val before = s(t(15, 23), t(16, 7))
        assertEquals(t(17, 8), MoodRhythm.wakeUp(listOf(before, night), t(17, 9), rules, cfg))
        assertNull(MoodRhythm.wakeUp(listOf(before), t(17, 9), rules, cfg))   // 26 h old: outside the window
    }

    @Test fun `a late record belongs to the day of its wake-up`() {
        assertEquals(LocalDate.of(2026, 12, 17), MoodRhythm.dayOf(t(18, 1), listOf(night), rules, cfg))
        assertEquals(LocalDate.of(2026, 12, 18), MoodRhythm.dayOf(t(18, 1), emptyList(), rules, cfg))
    }

    @Test fun `a sleep added after the record moves its day and order`() {
        val r = MoodRef(1, t(18, 1, 0), slot = 99)
        assertEquals(LocalDate.of(2026, 12, 18), MoodRhythm.dayOf(r.at, emptyList(), rules, cfg))
        // the forgotten "Kalktım" of 17 Dec is entered later
        assertEquals(LocalDate.of(2026, 12, 17), MoodRhythm.dayOf(r.at, listOf(night), rules, cfg))
    }

    @Test fun `each record takes the nearest time and a second one on the same time is an extra`() {
        val a = MoodRef(1, t(17, 9, 40), 99)
        val b = MoodRef(2, t(17, 13, 0), 99)
        val c = MoodRef(3, t(17, 14, 30), 99)   // also nearest 13:30, farther than b
        val d = MoodRef(4, t(17, 22, 30), 99)
        val day = MoodRhythm.arrange(listOf(a, b, c, d), t(17, 8), LocalDate.of(2026, 12, 17), cfg)
        assertEquals(listOf(1L, 2L, null, 4L), day.positions.map { it?.id })
        assertEquals(listOf(3L), day.extras.map { it.id })
    }

    @Test fun `v0_2 morning and evening are the first and the last of the day`() {
        val morning = MoodRef(1, t(17, 9), slot = 0)
        val evening = MoodRef(2, t(17, 22), slot = 1)
        val day = MoodRhythm.arrange(listOf(morning, evening), null, LocalDate.of(2026, 12, 17), cfg)
        assertEquals(listOf(1L, null, null, 2L), day.positions.map { it?.id })
    }

    @Test fun `the rhythm numbers come from tracking json with their ranges`() {
        val shipped = TrackingConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(RhythmConfig(), shipped.rhythm)
        assertEquals(RhythmConfig(4, 240, 90, 60, 20, LocalTime.of(7, 30)), shipped.rhythm)
        val log = ArrayList<String>()
        val c = TrackingConfig.parse("""{"mood":{"count":9,"intervalMinutes":59,"firstOffsetMinutes":241,"skipIfRecentMinutes":181,"wakeWindowHours":25,"fallbackWakeTime":"12:01"}}""") { log += it }
        assertEquals(RhythmConfig(), c.rhythm)
        assertEquals(6, log.size)
        assertEquals(LocalTime.of(5, 0), TrackingConfig.parse("""{"mood":{"fallbackWakeTime":"05:00"}}""") { throw AssertionError(it) }.rhythm.fallbackWakeTime)
    }

    @Test fun `the two old reminder switches become one`() {
        assertTrue(ReminderSettings(morningEnabled = true, eveningEnabled = false).moodEnabled)
        assertTrue(ReminderSettings(morningEnabled = false, eveningEnabled = true).moodEnabled)
        assertFalse(ReminderSettings(morningEnabled = false, eveningEnabled = false).moodEnabled)
    }

    @Test fun `water presets come from tracking json, each 1-3000 ml`() {
        assertEquals(listOf(200, 330, 500), TrackingConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }.waterPresetsMl)
        val log = ArrayList<String>()
        assertEquals(listOf(200, 330, 500), TrackingConfig.parse("""{"water":{"presetsMl":[0,250]}}""") { log += it }.waterPresetsMl)
        assertEquals(1, log.size)
        assertEquals(listOf(250, 750), TrackingConfig.parse("""{"water":{"presetsMl":[250,750]}}""") { throw AssertionError(it) }.waterPresetsMl)
    }
}
