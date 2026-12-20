package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.ui.field.averageWatchSleep
import io.github.kaptanlimonata.iz.ui.field.watchSpans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The sleep screen's watch measure (screens.md "Uyku ışınları"): the bright ray and the average of "uyku". */
class WatchSleepScreenTest {
    private val zone = ZoneOffset.ofHours(3)
    private fun t(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m)
    private fun ms(x: LocalDateTime) = x.toInstant(zone).toEpochMilli()

    @Test fun theBrightRayIsTheWatchSleepInsideTheTimeInBed() {
        val watch = listOf(
            WatchSleep("a", ms(t(16, 23, 40)), ms(t(17, 6, 30)), emptyList()),
            WatchSleep("b", ms(t(17, 7, 0)), ms(t(17, 8, 0)), emptyList()),     // after the wake-up: left out
            WatchSleep("c", ms(t(16, 22, 0)), ms(t(16, 23, 30)), emptyList()),  // starts before bed: clipped at bed
        )
        assertEquals(
            listOf(t(16, 23, 0) to t(16, 23, 30), t(16, 23, 40) to t(17, 6, 30)),
            watchSpans(t(16, 23, 0), t(17, 7, 0), watch, zone),
        )
    }

    @Test fun theAverageSleepCountsMainSleepsWithWatchData() {
        val s = Sleep(1, t(16, 23, 0), t(17, 7, 0))
        val nights = listOf(
            SleepNight(s, SleepKind.MAIN, 480, 420),
            SleepNight(s, SleepKind.MAIN, 480, 360),
            SleepNight(s, SleepKind.MAIN, 480, null),    // no watch data: not a zero
            SleepNight(s, SleepKind.NAP, 40, 30),         // naps and recovery sleeps stay out of averages
            SleepNight(s, SleepKind.RECOVERY, 600, 560),
        )
        assertEquals(390.0, averageWatchSleep(nights)!!, 0.01)
        assertNull(averageWatchSleep(nights.filter { it.sleepMinutes == null }))
    }
}
