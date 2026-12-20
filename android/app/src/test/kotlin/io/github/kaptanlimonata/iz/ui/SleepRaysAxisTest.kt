package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.ui.field.minutesOnAxis
import io.github.kaptanlimonata.iz.ui.field.rayDay
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The night chart's axis runs from 20:00 to 12:00 next day (screens.md "Uyku ışınları"): every night lands inside it. */
class SleepRaysAxisTest {
    private val d = LocalDate.of(2026, 12, 11)

    @Test fun aNightLandsBetweenItsBedAndWake() {
        val s = Sleep(1, d.atTime(23, 30), d.plusDays(1).atTime(7, 0))
        assertEquals(d.plusDays(1), rayDay(s))
        assertEquals(210L, minutesOnAxis(s.bedAt!!, rayDay(s)))
        assertEquals(660L, minutesOnAxis(s.wakeAt!!, rayDay(s)))
    }

    @Test fun anEveningHalfSessionStartsOnItsNightsAxis() {
        // bed at 23:00 with no wake: the night's column is the next day, the dashed line starts 3 h down the axis
        val s = Sleep(2, d.atTime(23, 0), null)
        assertEquals(d.plusDays(1), rayDay(s))
        assertEquals(180L, minutesOnAxis(s.bedAt!!, rayDay(s)))
    }

    @Test fun anAfterMidnightHalfSessionStaysOnItsDay() {
        val s = Sleep(3, LocalDateTime.of(2026, 12, 12, 1, 15), null)
        assertEquals(LocalDate.of(2026, 12, 12), rayDay(s))
        assertEquals(315L, minutesOnAxis(s.bedAt!!, rayDay(s)))
    }
}
