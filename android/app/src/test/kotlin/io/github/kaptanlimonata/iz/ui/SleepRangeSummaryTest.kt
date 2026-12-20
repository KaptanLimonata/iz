package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.ui.field.DayRange
import io.github.kaptanlimonata.iz.ui.field.rangeSummary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * The sleep page's boxes for a chosen range decide each sleep's kind on the whole history: a recovery sleep
 * on the range's first day stays a recovery sleep and stays out of the averages.
 */
class SleepRangeSummaryTest {
    private val d = LocalDate.of(2026, 12, 1)
    private fun night(id: Long, bedDay: Long, wakeDay: Long, bedH: Int, wakeH: Int) =
        Sleep(id, d.plusDays(bedDay).atTime(bedH, 0), d.plusDays(wakeDay).atTime(wakeH, 0))

    // day 1 wake 07:00; next bed day 2 at 23:00 is 40 h later: a recovery sleep, its day is day 3
    private val all = listOf(night(1, 0, 1, 23, 7), night(2, 2, 3, 23, 9), night(3, 3, 4, 23, 7), night(4, 4, 5, 23, 7))

    @Test fun aRecoverySleepOnTheRangesFirstDayStaysOne() {
        val s = rangeSummary(all, DayRange(d.plusDays(3), d.plusDays(5)), SleepRules.DEFAULT)
        assertEquals(1, s.recoveryCount)
        assertEquals(600L, s.recoveryMinutes)
        assertEquals(480.0, s.avgMinutes!!, 0.01)
    }

    @Test fun theWholeHistoryIsTheSameAsSummarizingAll() {
        val s = rangeSummary(all, DayRange(null, d.plusDays(5)), SleepRules.DEFAULT)
        assertEquals(1, s.recoveryCount)
        assertEquals(3, s.count)
    }
}
