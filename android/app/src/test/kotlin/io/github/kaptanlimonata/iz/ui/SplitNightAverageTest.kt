package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.ui.field.rangeWatchAverage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/**
 * A night split in two parts is one night: its watch sleep enters the sleep page's average once, though both
 * parts are sessions in the range and both find the night.
 */
class SplitNightAverageTest {
    private fun t(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m)

    @Test fun aSplitNightCountsOnce() {
        val p1 = Sleep(1, t(18, 0, 52), t(18, 7, 41))
        val p2 = Sleep(2, t(18, 7, 58), t(18, 11, 26))
        val split = SleepNight(Sleep(1, t(18, 0, 52), t(18, 11, 26), parts = listOf(p1, p2)), SleepKind.MAIN, 617, 600)
        val other = Sleep(3, t(16, 23, 0), t(17, 7, 0))
        val plain = SleepNight(other, SleepKind.MAIN, 480, 420)
        val nights = mapOf(1L to split, 2L to split, 3L to plain)
        // (600 + 420) / 2 = 510; counted twice the split night would give (600 + 600 + 420) / 3 = 540
        assertEquals(510.0, rangeWatchAverage(listOf(p1, p2, other), nights)!!, 0.001)
    }
}
