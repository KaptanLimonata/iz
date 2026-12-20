package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.AwakeDays
import io.github.kaptanlimonata.iz.domain.RhythmConfig
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The awake day (architecture/tracking.md section 8, section 4 "Kaydın günü"): from a main or
 * recovery sleep's wake-up to the next main sleep's start, dated by the wake-up's calendar day. One function for the
 * mood rhythm, the statistics, Durum, the reminders and the bridge.
 */
class AwakeDaysTest {
    private val rules = SleepRules(mainSleepMinutes = 180, recoveryGapHours = 24)
    private val cfg = RhythmConfig()                        // wakeWindowHours 20
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private var id = 0L
    private fun sleep(bed: LocalDateTime?, wake: LocalDateTime?, flagged: Boolean = false) = Sleep(++id, bed, wake, flagged)
    private fun days(vararg s: Sleep) = AwakeDays(s.toList(), rules, cfg.wakeWindowHours)

    private val night16 = sleep(t(15, 23), t(16, 7))
    private val night17 = sleep(t(16, 23, 30), t(17, 8))

    @Test fun `a record after midnight falls on the awake day before it`() {
        val a = days(night16, night17, sleep(t(18, 0, 45), t(18, 7, 30)))
        assertEquals(t(17, 8), a.wakeUp(t(18, 0, 15)))
        assertEquals(d(17), a.dayOf(t(18, 0, 15)))
        assertEquals(d(18), a.dayOf(t(18, 9)))
        val day = a.day(d(17))!!
        assertEquals(t(17, 8), day.from); assertEquals("the next bedtime ends it", t(18, 0, 45), day.to)
    }

    @Test fun `a nap does not split the awake day`() {
        val a = days(night16, night17, sleep(t(17, 14), t(17, 15)))   // one hour: a nap
        assertEquals(t(17, 8), a.wakeUp(t(17, 16)))
        assertEquals(d(17), a.dayOf(t(17, 16)))
        assertEquals(t(17, 8), a.day(d(17))!!.from)
        assertEquals("no next main sleep: the window closes it", t(18, 4), a.day(d(17))!!.to)
    }

    @Test fun `sabahlama leaves the next calendar day without a wake-up`() {
        val a = days(night16, night17)                                  // no sleep in the night to the 18th
        assertEquals(d(17), a.dayOf(t(17, 23)))
        assertNull("26 h after W: outside the window, its own day", a.wakeUp(t(18, 10)))
        assertEquals(d(18), a.dayOf(t(18, 10)))
        assertNull("no wake-up opens the 18th", a.day(d(18)))
    }

    @Test fun `a recovery sleep opens its own awake day and closes the one before`() {
        val recovery = sleep(t(18, 10), t(18, 16))                      // 26 h after the 17th's wake-up
        val a = days(night16, night17, recovery)
        assertEquals(t(18, 16), a.wakeUp(t(18, 18)))
        assertEquals(d(18), a.dayOf(t(18, 18)))
        assertEquals(d(18), AwakeDays.dateOf(recovery))
        assertEquals("the window ends before the recovery bedtime", t(18, 4), a.day(d(17))!!.to)
        assertEquals(t(18, 16), a.day(d(18))!!.from)
    }

    @Test fun `a running sleep ends the awake day at its bedtime`() {
        val a = days(night16, night17, sleep(t(17, 23), null))
        assertEquals(d(17), a.dayOf(t(18, 2)))
        assertEquals(t(17, 23), a.day(d(17))!!.to)
        assertNull("a flagged or half sleep is no wake-up", days(night16, sleep(t(16, 23), t(17, 7), flagged = true)).day(d(17)))
    }

    @Test fun `awake stretches run from a wake-up to the next main bedtime, without the window`() {
        val a = days(night16, night17, sleep(t(17, 14), t(17, 15)), sleep(t(18, 23), t(19, 7)))
        assertEquals(listOf(night17 to 39 * 60L, night16 to 16 * 60L + 30), a.stretches())
    }
}
