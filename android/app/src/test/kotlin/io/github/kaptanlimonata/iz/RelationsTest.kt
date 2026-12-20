package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.MorningDay
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.NightState
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.PlaceDayInput
import io.github.kaptanlimonata.iz.domain.Relations
import io.github.kaptanlimonata.iz.domain.RelationsConfig
import io.github.kaptanlimonata.iz.domain.RhythmNight
import io.github.kaptanlimonata.iz.domain.ScreenNight
import io.github.kaptanlimonata.iz.domain.StayDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The four relations of architecture/tracking.md section 8, with values worked out by hand. */
class RelationsTest {
    private val cfg = RelationsConfig()                       // 3 nights, groups at 6 and 7 hours, 2 minutes looked
    private fun d(n: Int) = LocalDate.of(2026, 12, n)
    private fun mp(v: Float, a: Float) = MoodPoint(v, a)
    private fun assertMood(expected: MoodPoint, actual: MoodPoint?) {
        assertEquals(expected.valence, actual!!.valence, 1e-5f); assertEquals(expected.arousal, actual.arousal, 1e-5f)
    }

    @Test fun `the average colour averages valence and arousal apart`() {
        assertMood(mp(0.2f, 0.3f), Relations.average(listOf(mp(0.0f, 0.1f), mp(0.4f, 0.5f))))
        assertNull(Relations.average(emptyList()))
    }

    // ------------------------------------------------------------ sabah rengi ve gece

    @Test fun `morning colours group by the watch's sleep, recovery, sabahlama and unknown sleep stay out`() {
        val days = listOf(
            MorningDay(d(1), NightState.NIGHT, 1380, 20, 300.0, mp(-0.4f, 0.1f)),
            MorningDay(d(2), NightState.NIGHT, 1380, 20, 360.0, mp(0.0f, 0.2f)),      // exactly 6 h: the middle group
            MorningDay(d(3), NightState.NIGHT, 1380, 20, 420.0, mp(0.6f, 0.3f)),      // exactly 7 h: the long group
            MorningDay(d(4), NightState.NIGHT, 1380, 20, 480.0, mp(0.4f, 0.1f)),
            MorningDay(d(5), NightState.NIGHT, 1380, 20, 480.0, mp(0.2f, 0.5f)),
            MorningDay(d(6), NightState.RECOVERY, 600, 20, 600.0, mp(0.9f, 0.9f)),
            MorningDay(d(7), NightState.SABAHLAMA, null, null, null, mp(-1f, -1f)),
            MorningDay(d(8), NightState.NIGHT, 1380, null, null, mp(1f, 1f)),
        )
        val r = Relations.morning(days, cfg)
        assertEquals(days, r.rows)
        assertEquals(listOf(null to 6, 6 to 7, 7 to null), r.groups.map { it.fromHours to it.toHours })
        assertEquals(listOf(1, 1, 3), r.groups.map { it.nights })
        assertNull("under minGroupNights: faint, no colour", r.groups[0].color)
        assertMood(mp(0.4f, 0.3f), r.groups[2].color)
        assertNull(r.message)
        assertEquals("no_morning", Relations.morning(days.map { it.copy(firstMood = null) }, cfg).message)
        assertEquals("no_watch", Relations.morning(days.map { it.copy(sleepMinutes = null) }, cfg).message)
    }

    // ------------------------------------------------------------ uyku ve günün ritmi

    @Test fun `the rhythm after the shortest and the longest third of nights, per position`() {
        fun night(day: Int, sleep: Double?, v: Float, state: NightState = NightState.NIGHT) =
            RhythmNight(d(day), state, sleep, 15, 1.0, listOf(mp(v, 0f), mp(v + 0.1f, 0f), null, mp(v, 0.2f)))
        val nights = listOf(night(1, 300.0, -0.6f), night(2, 330.0, -0.4f), night(3, 360.0, 0f), night(4, 420.0, 0f), night(5, 450.0, 0.4f), night(6, 480.0, 0.6f),
            night(7, 200.0, -1f, NightState.RECOVERY), night(8, null, 1f))
        val r = Relations.rhythm(nights, cfg.copy(minGroupNights = 2))
        assertEquals(6, r.n); assertEquals(2, r.third); assertTrue(r.shown)
        assertMood(mp(-0.5f, 0f), r.short[0]); assertMood(mp(-0.4f, 0f), r.short[1]); assertNull("no record at position 3", r.short[2]); assertMood(mp(-0.5f, 0.2f), r.short[3])
        assertMood(mp(0.5f, 0f), r.long[0])
        assertFalse("⌊6/3⌋ = 2 < 3", Relations.rhythm(nights, cfg).shown)
        assertEquals("no_sleep", Relations.rhythm(nights.map { it.copy(state = NightState.SABAHLAMA, sleepMinutes = null) }, cfg).message)
        assertEquals("no_watch", Relations.rhythm(nights.map { it.copy(sleepMinutes = null) }, cfg).message)
    }

    // ------------------------------------------------------------ adım ve yerler

    @Test fun `steps by the day's longest district, every district of the day with its province`() {
        val a = Place("P1", "İl 1", "D1", "A"); val b = Place("P1", "İl 1", "D2", "B")
        val days = listOf(
            PlaceDayInput(d(1), 5000.0, StayDay(mapOf(a to 600L, b to 120L), 30)),
            PlaceDayInput(d(2), 7000.0, StayDay(mapOf(a to 500L), 0)),
            PlaceDayInput(d(3), 9000.0, StayDay(mapOf(b to 700L, a to 100L), 0)),
            PlaceDayInput(d(4), null, StayDay(mapOf(a to 800L), 0)),            // no steps: not in the averages
            PlaceDayInput(d(5), 3000.0, null),                                   // no stay: no place
        )
        val r = Relations.places(days, cfg.copy(minGroupNights = 2))
        assertEquals(listOf(a to 600L, b to 120L), r.rows.single { it.date == d(1) }.places)
        assertEquals(30L, r.rows.single { it.date == d(1) }.travelMinutes)
        assertEquals(listOf(b to 700L, a to 100L), r.rows.single { it.date == d(3) }.places)
        val byA = r.byPlace.single { it.place == a }; val byB = r.byPlace.single { it.place == b }
        assertEquals(2, byA.days); assertEquals(6000.0, byA.avgSteps!!, 0.0)
        assertEquals(1, byB.days); assertNull("one day < 2", byB.avgSteps)
        assertNull(r.message)
        assertEquals("no_stays", Relations.places(days.map { it.copy(stays = null) }, cfg).message)
    }

    // ------------------------------------------------------------ son ekran ve uykuya geçiş

    @Test fun `screen after bedtime and screen off to falling asleep`() {
        val cover = listOf(900L..1100L)
        fun n(day: Int, screen: List<LongRange>?, latency: Long? = 30, coverage: List<LongRange>? = cover, state: NightState = NightState.NIGHT) =
            ScreenNight(d(day), state, if (state == NightState.SABAHLAMA) null else 1000, latency, screen, coverage)
        // ranges are [first, last + 1): 990..1010 is [990, 1010)
        val nights = listOf(
            n(1, listOf(990L..1010L, 1010L..1015L)),   // two parts touching at 1010 are one interval [990, 1015): A 15, K 1030 − 1015 = 15
            n(2, listOf(1020L..1040L)),                 // on when falling asleep: K 0, A 10
            n(3, listOf(995L..1001L)),                  // the "Yattım" press: A 1 (not looked), K 29
            n(4, listOf(990L..1010L), latency = null),  // no watch: no s
            n(5, null, coverage = null),                // no usage access
            n(6, listOf(990L..1010L), coverage = listOf(1010L..1100L)),   // coverage does not cover [1000, 1030)
            n(7, null, state = NightState.SABAHLAMA),
            n(8, listOf(990L..1010L), state = NightState.RECOVERY),       // computed, out of the averages
        )
        val r = Relations.screen(nights, cfg)
        val by = r.rows.associateBy { it.date.dayOfMonth }
        assertEquals(15L to 15L, by[1]!!.a to by[1]!!.k); assertTrue(by[1]!!.looked); assertEquals(1030L, by[1]!!.asleepMin)
        assertEquals(10L to 0L, by[2]!!.a to by[2]!!.k)
        assertEquals(1L to 29L, by[3]!!.a to by[3]!!.k); assertFalse(by[3]!!.looked)
        assertEquals("no_watch", by[4]!!.why); assertNull(by[4]!!.a)
        assertEquals("no_access", by[5]!!.why)
        assertEquals("no_coverage", by[6]!!.why)
        assertEquals("no_sleep", by[7]!!.why)
        assertEquals(10L to 20L, by[8]!!.a to by[8]!!.k)
        assertEquals((15 + 0 + 29) / 3.0, r.avgK!!, 1e-9); assertEquals((15 + 10 + 1) / 3.0, r.avgA!!, 1e-9)
        assertEquals(2, r.lookedNights)
        assertNull("2 nights < 3", Relations.screen(nights.filter { it.date.dayOfMonth != 3 }, cfg).avgK)
        assertEquals("no_access", Relations.screen(listOf(n(5, null, coverage = null)), cfg).message)
    }

    @Test fun `the relation numbers come from tracking json with their ranges`() {
        val shipped = io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse(java.io.File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(RelationsConfig(3, 6 to 7, 2), shipped.relations)
        val log = ArrayList<String>()
        val bad = io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse("""{"relations":{"minGroupNights":15,"sleepGroupsHours":[7,6],"screenLookedMinutes":31}}""") { log += it }
        assertEquals(RelationsConfig(), bad.relations); assertEquals(3, log.size)
        log.clear()
        assertEquals(6 to 7, io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse("""{"relations":{"sleepGroupsHours":[2,7]}}""") { log += it }.relations.sleepGroupsHours)
        assertEquals(6 to 7, io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse("""{"relations":{"sleepGroupsHours":[6]}}""") { log += it }.relations.sleepGroupsHours)
        assertEquals(2, log.size)
        assertEquals(RelationsConfig(1, 3 to 12, 0), io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse("""{"relations":{"minGroupNights":1,"sleepGroupsHours":[3,12],"screenLookedMinutes":0}}""") { throw AssertionError(it) }.relations)
    }

    /** (h) Four relations, three lines on the sky; heart rate is none of them (tracking.md section 8). */
    @Test fun `four relations and three sky lines without heart rate`() {
        assertEquals(listOf("MORNING", "RHYTHM", "STEPS", "SCREEN"), io.github.kaptanlimonata.iz.ui.relations.RelationKind.entries.map { it.name })
        assertEquals(listOf("MORNING", "STEPS", "SCREEN"), io.github.kaptanlimonata.iz.ui.sky.SKY_LINKS.map { it.name })
        assertTrue(io.github.kaptanlimonata.iz.ui.relations.RelationKind.entries.none { "pulse" in listOf(it.a, it.b) })
    }

}
