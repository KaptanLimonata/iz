package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.data.importer.SleepTextParser
import io.github.kaptanlimonata.iz.domain.Aggregation
import io.github.kaptanlimonata.iz.domain.DayValue
import io.github.kaptanlimonata.iz.domain.GenericStats
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.circularMeanOfDay
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import io.github.kaptanlimonata.iz.domain.circularMeanOfDay
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class StatsTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).readText()
    private val sleeps: List<Sleep> by lazy {
        SleepTextParser.parse(res("sleep_2026.txt")).sessions.mapIndexed { i, s -> Sleep(i.toLong(), s.bedAt, s.wakeAt, s.flagged) }
    }

    @Test fun `naive local time survives the round trip`() {
        val t = LocalDateTime.of(2026, 9, 10, 3, 15)
        assertEquals(t, t.toEpochMinutes().toLocalDateTimeFromMinutes())
    }

    @Test fun `circular mean handles midnight`() {
        assertEquals(LocalTime.of(0, 0), circularMeanOfDay(listOf(LocalTime.of(23, 30), LocalTime.of(0, 30))))
        assertEquals(LocalTime.of(12, 0), circularMeanOfDay(listOf(LocalTime.of(11, 0), LocalTime.of(13, 0))))
        assertNull(circularMeanOfDay(emptyList()))
    }

    @Test fun `last 30 main sleeps summary`() {
        // the prototype averaged the last 30 sleeps of any kind; main sleeps without naps and
        // recovery sleeps, classified on the whole history
        val s = SleepStats.summarizeLast(sleeps, 30)
        val last30 = SleepStats.lastN(sleeps, 30)
        assertEquals(30, s.count)
        assertEquals(last30.map { it.durationMinutes!! }.average(), s.avgMinutes!!, 1e-9)
        assertEquals(circularMeanOfDay(last30.map { it.bedAt!!.toLocalTime() }), s.avgBed)
        assertTrue(last30.all { it.durationMinutes!! >= 180 })
        // re-classifying an already chosen list would turn sleeps around the removed ones into recovery sleeps
        assertTrue(SleepStats.summarize(SleepStats.lastN(sleeps, 30)).count < 30)
    }

    @Test fun `last session and day grouping`() {
        val last = SleepStats.complete(sleeps).last()
        assertEquals(LocalDateTime.of(2026, 9, 12, 23, 50), last.bedAt)
        assertEquals(645L, last.durationMinutes)
        val days = SleepStats.byDay(sleeps, LocalDate.of(2026, 8, 21), LocalDate.of(2026, 9, 3))
        assertEquals(13, days.size)                        // 25 August has no wake-up
        assertNull(days[LocalDate.of(2026, 8, 25)])
        assertEquals(2, SleepStats.byDay(sleeps, LocalDate.of(2026, 1, 6), LocalDate.of(2026, 1, 6))[LocalDate.of(2026, 1, 6)]!!.size)
    }

    @Test fun `monthly averages cover January to September`() {
        val m = SleepStats.monthly(sleeps)
        assertEquals(9, m.size)
        assertEquals(30, m[0].count)                       // main sleeps waking up in January (the sample has no recovery sleep then)
        assertEquals(510.4, m[0].avgMinutes, 2.0)
    }

    @Test fun `streaks and completion for habits`() {
        val today = LocalDate.of(2026, 9, 11)
        val done = listOf(1, 2, 3, 4, 5, 7, 8, 9, 10, 11).map { DayValue(LocalDate.of(2026, 9, it), 1.0) }
        val s = GenericStats.streaks(done, today)
        assertEquals(5, s.current)
        assertEquals(5, s.best)
        assertEquals(LocalDate.of(2026, 9, 1), s.bestStart)
        val yesterdayOnly = GenericStats.streaks(done.dropLast(1), today)
        assertEquals(4, yesterdayOnly.current)
        assertEquals(10 to 11, GenericStats.completion(done, LocalDate.of(2026, 9, 1), today))
    }

    @Test fun `aggregation and delta`() {
        val vals = (1..10).map { DayValue(LocalDate.of(2026, 9, it), 80.0 - it * 0.1) }
        assertEquals(79.0, GenericStats.aggregate(vals, Aggregation.LAST)!!, 1e-9)
        assertEquals(79.45, GenericStats.aggregate(vals, Aggregation.AVERAGE)!!, 1e-9)
        assertEquals(-0.7, GenericStats.delta(vals, 7)!!, 1e-9)
        val weekly = GenericStats.weekly(vals, Aggregation.SUM, 2, LocalDate.of(2026, 9, 11))
        assertEquals(2, weekly.size)
        assertEquals(LocalDate.of(2026, 9, 7), weekly[1].start)
    }

    @Test fun `turkish formatting`() {
        assertEquals("9 sa 57 dk", Tr.duration(597))
        assertEquals("45 dk", Tr.duration(45))
        assertEquals("12 sa", Tr.duration(720))
        assertEquals("78,4", Tr.number(78.4))
        assertEquals("12", Tr.number(12.0))
        assertEquals("−0,6", Tr.signedNumber(-0.6))
        assertEquals("11 Eylül 2026, Cuma", Tr.dateWithWeekday(LocalDate.of(2026, 9, 11)))
        assertEquals("Dün", Tr.relativeDay(LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 11)))
    }
}

class SuffixTest {
    @Test fun `ablative suffix follows harmony and hardening`() {
        assertEquals("Ağustos'tan", Tr.ablative("Ağustos"))
        assertEquals("Eylül'den", Tr.ablative("Eylül"))
        assertEquals("Nisan'dan", Tr.ablative("Nisan"))
        assertEquals("Ocak'tan", Tr.ablative("Ocak"))
        assertEquals("Ekim'den", Tr.ablative("Ekim"))
        assertEquals("Temmuz'dan", Tr.ablative("Temmuz"))
        assertEquals("28 Ağustos'tan beri", Tr.sinceDayMonth(LocalDate.of(2026, 8, 28)))
        assertEquals("02:55'ten beri", Tr.sinceTime(LocalTime.of(2, 55)))
        assertEquals("23:00'ten beri", Tr.sinceTime(LocalTime.of(23, 0)))
        assertEquals("12:30'dan beri", Tr.sinceTime(LocalTime.of(12, 30)))
        assertEquals("10:06'dan beri", Tr.sinceTime(LocalTime.of(10, 6)))
    }
}

class BackupTest {
    @Test fun `a version 1 backup parses`() {
        val b = io.github.kaptanlimonata.iz.data.backup.LegacyBackupFile(
            version = 1,
            exportedAt = "2026-09-13T16:00",
            trackers = listOf(
                io.github.kaptanlimonata.iz.data.backup.TrackerBackup(
                    name = "Uyku", type = "SLEEP", color = 0xFFB4A0FFL, icon = "moon",
                    sleeps = listOf(io.github.kaptanlimonata.iz.data.backup.SleepBackup(bedAt = 29_800_000L, wakeAt = 29_800_500L, note = "x")),
                ),
                io.github.kaptanlimonata.iz.data.backup.TrackerBackup(name = "Kilo", type = "NUMBER", color = 1L, icon = "scale", unit = "kg",
                    entries = listOf(io.github.kaptanlimonata.iz.data.backup.EntryBackup(20_700, 78.4, note = "sabah"))),
            ),
        )
        val text = io.github.kaptanlimonata.iz.data.backup.Backup.json.encodeToString(io.github.kaptanlimonata.iz.data.backup.LegacyBackupFile.serializer(), b)
        val back = io.github.kaptanlimonata.iz.data.backup.Backup.parse(text)
        assertEquals(1, back.version)
        assertEquals("2026-09-13T16:00", back.exportedAt)
        assertEquals(listOf("Uyku (uyku): 1 oturum", "Kilo (sayı): 1 kayıt"), io.github.kaptanlimonata.iz.data.backup.Backup.summary(back))
    }

    @Test fun `a backup newer than the app is refused`() {
        val e = runCatching { io.github.kaptanlimonata.iz.data.backup.Backup.parse("""{"app":"iz","version":4,"exportedAt":"","trackers":[]}""") }.exceptionOrNull()
        assertEquals("backup version 4 is not supported", e?.message)
    }

    @Test fun `csv file names are ascii slugs`() {
        val t = io.github.kaptanlimonata.iz.data.db.Tracker(name = "Ruh Hali Ölçümü", type = io.github.kaptanlimonata.iz.domain.TrackerType.RATING, color = 1L, icon = "smile")
        assertEquals("iz-ruh-hali-olcumu-2026-09-13.csv", io.github.kaptanlimonata.iz.data.backup.Csv.fileName(t, LocalDate.of(2026, 9, 13)))
    }
}

class MoodTest {
    @Test fun `palette C maps corners to red, amber and green and inverts`() {
        val red = io.github.kaptanlimonata.iz.domain.MoodPalette.toHsv(io.github.kaptanlimonata.iz.domain.MoodPoint(-1f, 1f))
        assertEquals(0f, red.hue, 1e-4f); assertEquals(1f, red.value, 1e-4f)
        val green = io.github.kaptanlimonata.iz.domain.MoodPalette.toHsv(io.github.kaptanlimonata.iz.domain.MoodPoint(1f, -1f))
        assertEquals(135f, green.hue, 1e-4f); assertEquals(0.4f, green.value, 1e-4f)
        val p = io.github.kaptanlimonata.iz.domain.MoodPoint(0.3f, -0.6f)
        val back = io.github.kaptanlimonata.iz.domain.MoodPalette.toPoint(io.github.kaptanlimonata.iz.domain.MoodPalette.toHsv(p))
        assertEquals(p.valence, back.valence, 1e-4f); assertEquals(p.arousal, back.arousal, 1e-4f)
        assertEquals("#FF2626", io.github.kaptanlimonata.iz.domain.MoodPalette.hex(io.github.kaptanlimonata.iz.domain.MoodPoint(-1f, 1f)))   // hue 0, sat .85, value 1
        assertEquals("#0F6625", io.github.kaptanlimonata.iz.domain.MoodPalette.hex(io.github.kaptanlimonata.iz.domain.MoodPoint(1f, -1f)))   // hue 135, sat .85, value .4
    }

    @Test fun `mean and delta over days`() {
        val d = LocalDate.of(2026, 9, 13)
        fun rec(id: Long, day: LocalDate, slot: io.github.kaptanlimonata.iz.domain.MoodSlot, v: Float, a: Float) =
            io.github.kaptanlimonata.iz.domain.MoodRecord(id, day, slot, day.atTime(9, 0), io.github.kaptanlimonata.iz.domain.MoodPoint(v, a))
        val recs = listOf(
            rec(1, d, io.github.kaptanlimonata.iz.domain.MoodSlot.MORNING, -0.5f, 0.5f), rec(2, d, io.github.kaptanlimonata.iz.domain.MoodSlot.EVENING, 0.5f, -0.5f),
            rec(3, d.minusDays(1), io.github.kaptanlimonata.iz.domain.MoodSlot.MORNING, 0f, 0f),
        )
        val days = io.github.kaptanlimonata.iz.domain.MoodStats.byDay(recs, d.minusDays(2), d)
        assertEquals(3, days.size)
        val mean = io.github.kaptanlimonata.iz.domain.MoodStats.mean(days.mapNotNull { it.morning })!!
        assertEquals(-0.25f, mean.valence, 1e-5f)
        val delta = io.github.kaptanlimonata.iz.domain.MoodStats.meanDelta(days)!!
        assertEquals(1f, delta.valence, 1e-5f); assertEquals(-1f, delta.arousal, 1e-5f)
        assertEquals("14:15'te", Tr.atTime(LocalTime.of(14, 15)))
        assertEquals("12:30'da", Tr.atTime(LocalTime.of(12, 30)))
    }
}
