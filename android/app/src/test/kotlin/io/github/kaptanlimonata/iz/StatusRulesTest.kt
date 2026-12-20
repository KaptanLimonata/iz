package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.Dimension
import io.github.kaptanlimonata.iz.domain.Level
import io.github.kaptanlimonata.iz.domain.MeasureState
import io.github.kaptanlimonata.iz.domain.Measures
import io.github.kaptanlimonata.iz.domain.StatusConfig
import io.github.kaptanlimonata.iz.domain.StatusRules
import io.github.kaptanlimonata.iz.domain.StatusTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** The Durum rule of architecture/status.md sections 3-5 and 8, with expected values worked out by hand. */
class StatusRulesTest {
    private val cfg = StatusConfig()
    private val today = LocalDate.of(2026, 12, 18)

    /** Values on consecutive days ending at [last] (oldest first). */
    private fun days(last: LocalDate, vararg v: Double?): Map<LocalDate, Double> =
        v.toList().reversed().mapIndexedNotNull { i, x -> x?.let { last.minusDays(i.toLong()) to it } }.toMap()

    /** A 14-day baseline 400…530 right before a 3-day window ending at [t]. */
    private fun baseline(t: LocalDate) = days(t.minusDays(3), 400.0, 410.0, 420.0, 430.0, 440.0, 450.0, 460.0, 470.0, 480.0, 490.0, 500.0, 510.0, 520.0, 530.0)

    @Test fun `median and scaled median absolute deviation`() {
        // sleep duration is complete on waking: T = today; window 16-18 Dec, baseline the 14 days before
        val series = baseline(today) + days(today, 360.0, 360.0, 360.0)
        val r = StatusRules.evaluateMeasure(Measures.get("sleep_duration"), series, today, cfg, null)
        assertEquals(MeasureState.COMPUTED, r.state)
        assertEquals(465.0, r.m!!, 1e-9)                       // (460 + 470) / 2
        assertEquals(1.4826 * 35, r.spread!!, 1e-9)            // MAD: median of 5,5,15,15,25,25,35,35,... = 35
        assertEquals(360.0, r.r!!, 1e-9)
        assertEquals((360 - 465) / (1.4826 * 35), r.s!!, 1e-9) // up: s = z = -2.0234
    }

    @Test fun `minSpread is the floor of the spread`() {
        val series = days(today.minusDays(3), *Array(14) { 480.0 }) + days(today, 470.0, 470.0, 470.0)
        val r = StatusRules.evaluateMeasure(Measures.get("sleep_duration"), series, today, cfg, null)
        assertEquals(20.0, r.spread!!, 1e-9)                   // MAD 0 → minSpread.sleep_duration
        assertEquals(-0.5, r.s!!, 1e-9)
    }

    @Test fun `the three directions and the clip`() {
        val y = today.minusDays(1)                              // screen time: T = yesterday
        val screen = baseline(y) + days(y, 600.0, 600.0, 600.0)
        val down = StatusRules.evaluateMeasure(Measures.get("screen_time"), screen, today, cfg, null)
        assertEquals(-(600 - 465) / (1.4826 * 35), down.s!!, 1e-9)    // more screen is worse
        val bed = baseline(today) + days(today, 400.0, 400.0, 400.0)   // earlier than usual
        val both = StatusRules.evaluateMeasure(Measures.get("bedtime"), bed, today, cfg, null)
        assertEquals(-(465 - 400) / (1.4826 * 35), both.s!!, 1e-9)     // both: -|z| = -1.2526
        val far = StatusRules.evaluateMeasure(Measures.get("sleep_duration"), baseline(today) + days(today, 0.0, 0.0, 0.0), today, cfg, null)
        assertEquals(-3.0, far.s!!, 1e-9)                               // clipped to -zClip
    }

    @Test fun `the window is not in the baseline and today is not complete for non-sleep measures`() {
        val y = today.minusDays(1)
        val steps = baseline(y) + days(y, 465.0, 465.0, 465.0) + (today to 100000.0)
        val r = StatusRules.evaluateMeasure(Measures.get("steps"), steps, today, cfg.copy(minSpread = cfg.minSpread + ("steps" to 20.0)), null)
        assertEquals(y, r.evalDay)
        assertEquals(465.0, r.r!!, 1e-9); assertEquals(465.0, r.m!!, 1e-9)   // the window's 465s are not in the baseline
        assertEquals(0.0, r.s!!, 1e-9)
    }

    @Test fun `a night without sleep is a missing day and does not lower the average`() {
        // 17 Dec stayed up (no main sleep, no value): the window's mean comes from 16 and 18 only
        val series = baseline(today) + days(today, 480.0, null, 480.0)
        val r = StatusRules.evaluateMeasure(Measures.get("sleep_duration"), series, today, cfg, null)
        assertEquals(480.0, r.r!!, 1e-9)
        assertEquals(MeasureState.COMPUTED, r.state)
    }

    @Test fun `learning, missing data and no data`() {
        val short = days(today.minusDays(3), *Array(10) { 480.0 }) + days(today, 480.0, 480.0, 480.0)
        assertEquals(MeasureState.LEARNING, StatusRules.evaluateMeasure(Measures.get("sleep_duration"), short, today, cfg, null).state)
        val noWindow = baseline(today) + days(today, null, null, 480.0)    // 1 of 3 days, minWindowDays 2
        assertEquals(MeasureState.MISSING_DATA, StatusRules.evaluateMeasure(Measures.get("sleep_duration"), noWindow, today, cfg, null).state)
        assertEquals(MeasureState.NO_DATA, StatusRules.evaluateMeasure(Measures.get("sleep_duration"), emptyMap(), today, cfg, null).state)
        val denied = StatusRules.evaluateMeasure(Measures.get("steps"), baseline(today), today, cfg, "health_connect")
        assertEquals(MeasureState.NO_DATA, denied.state); assertEquals("health_connect", denied.noDataReason)
    }

    @Test fun `level steps at their exact boundaries`() {
        assertEquals(Level.MARKED_LOW, StatusRules.level(-1.5, cfg)); assertEquals(Level.LOW, StatusRules.level(-1.4999, cfg))
        assertEquals(Level.LOW, StatusRules.level(-0.5, cfg)); assertEquals(Level.USUAL, StatusRules.level(-0.4999, cfg))
        assertEquals(Level.USUAL, StatusRules.level(0.4999, cfg)); assertEquals(Level.GOOD, StatusRules.level(0.5, cfg))
        assertEquals(Level.GOOD, StatusRules.level(1.4999, cfg)); assertEquals(Level.MARKED_GOOD, StatusRules.level(1.5, cfg))
    }

    private fun everything(): Map<String, Map<LocalDate, Double>> {
        val y = today.minusDays(1)
        return mapOf(
            "sleep_duration" to baseline(today) + days(today, 360.0, 360.0, 360.0),    // much less sleep
            "bedtime" to baseline(today) + days(today, 465.0, 465.0, 465.0),
            "steps" to baseline(y) + days(y, 465.0, 465.0, 465.0),
            "mood_valence" to days(y.minusDays(3), *Array(14) { 0.0 }) + days(y, 0.5, 0.5, 0.5),   // mood: T = yesterday; s clips to +3
        )
    }

    @Test fun `dimensions, the overall state and its reason`() {
        val st = StatusRules.evaluate(everything(), today, cfg, emptyMap())
        val rest = st.dimensions.single { it.dimension == Dimension.REST }
        // sleep_duration s = -2.0234 and bedtime s = 0: weighted mean -1.0117 → low
        assertEquals(-1.0117, rest.s!!, 1e-4); assertEquals(Level.LOW, rest.level)
        assertEquals("sleep_duration-", rest.reasonKey); assertEquals("aşağı", rest.arrow)
        assertEquals(Level.USUAL, st.dimensions.single { it.dimension == Dimension.MOVEMENT }.level)
        // three computed dimensions (rest -1.0117, rhythm +3, movement 0): their mean; the reason of the largest |s_D|
        assertEquals(3, st.dimensions.count { it.s != null })
        assertEquals((-1.0117 + 3.0 + 0.0) / 3, st.s!!, 1e-4); assertEquals(Level.GOOD, st.level)
        assertEquals("mood_valence+", st.reasonKey)
    }

    @Test fun `a dimension of both-direction measures never reaches the good steps`() {
        val only = mapOf("bedtime" to baseline(today) + days(today, 466.0, 466.0, 466.0), "waketime" to baseline(today) + days(today, 465.0, 465.0, 465.0))
        val rest = StatusRules.evaluate(only, today, cfg, emptyMap()).dimensions.single { it.dimension == Dimension.REST }
        assertTrue(rest.level in setOf(Level.USUAL, Level.LOW, Level.MARKED_LOW))
        assertTrue(rest.s!! <= 0.0)
    }

    @Test fun `the overall state needs minDimensions computed dimensions`() {
        val one = mapOf("sleep_duration" to baseline(today) + days(today, 465.0, 465.0, 465.0))
        assertEquals(Level.LEARNING, StatusRules.evaluate(one, today, cfg, emptyMap()).level)
        assertEquals(Level.USUAL, StatusRules.evaluate(one, today, cfg.copy(minDimensions = 1), emptyMap()).level)
    }

    @Test fun `weights of 0 leave a measure out, and all zero means nothing is computed`() {
        val w0 = cfg.copy(weights = mapOf("sleep_duration" to 0.0, "bedtime" to 0.0))
        val rest = StatusRules.evaluate(everything(), today, w0, emptyMap()).dimensions.single { it.dimension == Dimension.REST }
        assertNull(rest.s); assertEquals(Level.NO_DATA, rest.level)
    }

    @Test fun `the reason speaks only from the threshold, and an amount rounding to 0 is usual`() {
        val y = today.minusDays(1)
        val calm = mapOf("sleep_duration" to baseline(today) + days(today, 455.0, 455.0, 455.0))   // s = -0.19
        assertEquals("usual", StatusRules.evaluate(calm, today, cfg, emptyMap()).dimensions.single { it.dimension == Dimension.REST }.reasonKey)
        // steps 200 below with a spread of 100: s = -2, but 200 rounds to 0 at 500 steps
        val steps = mapOf("steps" to days(y.minusDays(3), *Array(14) { 1000.0 }) + days(y, 800.0, 800.0, 800.0))
        val tight = cfg.copy(minSpread = cfg.minSpread + ("steps" to 100.0))
        val mv = StatusRules.evaluate(steps, today, tight, emptyMap()).dimensions.single { it.dimension == Dimension.MOVEMENT }
        assertEquals(-2.0, mv.s!!, 1e-9); assertEquals("usual", mv.reasonKey)
    }

    @Test fun `the reason's sign follows r minus M, not s`() {
        // bedtime later than usual: s is negative (both), the key is "+"
        val later = mapOf("bedtime" to baseline(today) + days(today, 600.0, 600.0, 600.0))
        val rest = StatusRules.evaluate(later, today, cfg, emptyMap()).dimensions.single { it.dimension == Dimension.REST }
        assertEquals("bedtime+", rest.reasonKey); assertEquals("yukarı", rest.arrow); assertTrue(rest.s!! < 0)
    }

    @Test fun `sentences round their amounts and rhythm sentences carry no number`() {
        val texts = StatusTexts.parse(File("src/main/assets/status_texts.json").readText())
        assertEquals("Son 3 gecede saate göre her zamankinden 1 saat 45 dakika az uyudun.", texts.reason("sleep_duration-", 105.0 + 4, 3, cfg))
        assertEquals("Son 3 gecede her zamankinden yarım saat geç yattın.", texts.reason("bedtime+", 37.0, 3, cfg))
        assertEquals("Son 3 günde her zamankinden 3.000 daha az adım attın.", texts.reason("steps-", 3120.0, 3, cfg))
        for (k in listOf("mood_valence+", "mood_valence-", "mood_arousal+", "mood_arousal-")) {
            val s = texts.reason(k, 0.37, 3, cfg)
            assertFalse("$k: $s", Regex("[0-9]").containsMatchIn(s))          // the window in words too ("son üç günde")
            assertFalse("$k: $s", Regex("[0-9]").containsMatchIn(texts.template(k)))
        }
        assertEquals("Son üç günde kendini her zamankinden kötü hissettin.", texts.reason("mood_valence-", 0.4, 3, cfg))
        for (m in Measures.ALL) for (sign in listOf("+", "-")) assertTrue("${m.key}$sign", texts.template(m.key + sign).isNotBlank())
        assertEquals("Her zamanki gibi.", texts.reason("usual", null, 3, cfg))
        // the app's sentences are the designer's approved file, key for key
        val approved = kotlinx.serialization.json.Json.parseToJsonElement(File("../../design/iz2/status_texts.json").readText())
        assertEquals(approved, kotlinx.serialization.json.Json.parseToJsonElement(File("src/main/assets/status_texts.json").readText()))
    }

    @Test fun `the status numbers come from tracking json with their ranges`() {
        val shipped = StatusConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(StatusConfig(), shipped)
        val log = ArrayList<String>()
        val c = StatusConfig.parse("""{"status":{"baselineDays":10,"minBaselineDays":61,"t1":2.0,"t2":1.0,"zClip":11,"windowDays":{"steps":15},"minWindowDays":{"steps":5,"water":4},"minSpread":{"steps":-1},"weights":{"water":6}}}""") { log += it }
        assertEquals(28, c.baselineDays); assertEquals(14, c.minBaselineDays)
        assertEquals(0.5, c.t1, 0.0); assertEquals(1.5, c.t2, 0.0); assertEquals(3.0, c.zClip, 0.0)
        assertEquals(3, c.window("steps")); assertEquals(2, c.minWindow("steps")); assertEquals(2, c.minWindow("water"))
        assertEquals(1000.0, c.spreadFloor("steps"), 0.0); assertEquals(1.0, c.weight("water"), 0.0)
        assertTrue(log.toString(), log.size >= 9)
        assertEquals(0.4, StatusConfig.parse("""{"status":{"t1":0.4}}""") { throw AssertionError(it) }.t1, 0.0)
    }

    /** Screen time and notifications need a day covered at least minCoverageHours. */
    @Test fun `a partly collected day is missing below minCoverageHours`() {
        val z = java.time.ZoneOffset.ofHours(3); val d = LocalDate.of(2026, 12, 10)
        fun at(h: Int) = d.atTime(h, 0).atZone(z).toInstant().toEpochMilli()
        val hour = 3_600_000L
        assertEquals("one hour", 60.0, io.github.kaptanlimonata.iz.domain.PassiveValue.coveredMinutes(listOf(at(10) to at(11)), d, z), 1e-9)
        assertEquals("overlaps count once, parts outside the day not at all", 24 * 60.0,
            io.github.kaptanlimonata.iz.domain.PassiveValue.coveredMinutes(listOf(at(0) - hour to at(12), at(11) to at(23) + 2 * hour, at(5) to at(6)), d, z), 1e-9)
        assertEquals("no coverage", 0.0, io.github.kaptanlimonata.iz.domain.PassiveValue.coveredMinutes(listOf(at(0) - 2 * hour to at(0) - hour), d, z), 1e-9)
        assertFalse("one hour is not a day", StatusRules.fullDay(60.0, cfg))
        assertTrue("exactly minCoverageHours is enough", StatusRules.fullDay(20 * 60.0, cfg))
        assertFalse("one minute short is not", StatusRules.fullDay(20 * 60.0 - 1, cfg))
        val log = ArrayList<String>()
        assertEquals(20, StatusConfig.parse("""{"status":{"minCoverageHours":0}}""") { log += it }.minCoverageHours)
        assertEquals(20, StatusConfig.parse("""{"status":{"minCoverageHours":25}}""") { log += it }.minCoverageHours)
        assertEquals(2, log.size)
        assertEquals(24, StatusConfig.parse("""{"status":{"minCoverageHours":24}}""") { throw AssertionError(it) }.minCoverageHours)
        assertEquals(1, StatusConfig.parse("""{"status":{"minCoverageHours":1}}""") { throw AssertionError(it) }.minCoverageHours)
    }

    /** (g) Heart rate is not in the status (status.md section 2): no sleep heart rate measure, four dimensions, minDimensions 1-4. */
    @Test fun `heart rate is not a measure and recovery is not a dimension`() {
        assertTrue(Measures.ALL.map { it.key }.toString(), Measures.ALL.none { it.key == "sleep_heart_rate" })
        assertEquals(listOf("REST", "RHYTHM", "MOVEMENT", "BALANCE"), Dimension.entries.map { it.name })
        val log = mutableListOf<String>()
        assertEquals(StatusConfig().minDimensions, StatusConfig.parse("""{"status":{"minDimensions":5}}""") { log += it }.minDimensions)
        assertTrue(log.toString(), log.any { "minDimensions" in it })
        assertEquals(4, StatusConfig.parse("""{"status":{"minDimensions":4}}""") { throw AssertionError(it) }.minDimensions)
    }

}
