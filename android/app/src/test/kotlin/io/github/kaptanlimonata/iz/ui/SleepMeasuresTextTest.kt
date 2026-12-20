package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.ui.field.sleepRowMeta
import io.github.kaptanlimonata.iz.ui.sky.sleepLines
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/**
 * In-bed time and the watch's sleep are two measures: the screens show both, and without watch data they say
 * so instead of filling the sleep with the in-bed time; naps and recovery sleeps are named.
 */
class SleepMeasuresTextTest {
    private val bed = LocalDateTime.of(2026, 12, 17, 1, 11)
    private val sleep = Sleep(1, bed, bed.plusMinutes(386))
    private fun night(kind: SleepKind, watch: Long?) = SleepNight(sleep, kind, 386, watch)

    @Test fun skyStarShowsInBedAndWatchSleep() {
        assertEquals("yatakta 6 sa 26 dk\nuyku 5 sa 49 dk", sleepLines(night(SleepKind.MAIN, 349)))
    }

    @Test fun skyStarWithoutWatchDataSaysSo() {
        assertEquals("yatakta 6 sa 26 dk\nuyku: saat verisi yok", sleepLines(night(SleepKind.MAIN, null)))
    }

    @Test fun recordRowNamesTheMeasureAndTheKind() {
        assertEquals("uyku 5 sa 49 dk", sleepRowMeta(sleep, night(SleepKind.MAIN, 349), half = false))
        assertEquals("uyku: saat verisi yok", sleepRowMeta(sleep, night(SleepKind.MAIN, null), half = false))
        assertEquals("uyku: saat verisi yok · telafi uykusu", sleepRowMeta(sleep, night(SleepKind.RECOVERY, null), half = false))
        assertEquals("şekerleme · Öğleden sonra", sleepRowMeta(sleep.copy(note = "Öğleden sonra"), night(SleepKind.NAP, null), half = false))
        assertEquals("yarım oturum, süreye girmez", sleepRowMeta(Sleep(2, bed, null), null, half = true))
    }
}
