package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.ExclusivityRules
import io.github.kaptanlimonata.iz.domain.SessionExclusivity
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exclusivity rule of architecture/tracking.md section 2 ("Dışlayıcılık kuralı"). */
class SessionExclusivityTest {
    private val rules = ExclusivityRules(pairs = emptySet(), alone = setOf("sleep"))

    @Test fun `nothing running allows the start`() {
        assertEquals(StartDecision.Allow(emptyList()), SessionExclusivity.decide(emptySet(), "reading", rules))
    }

    @Test fun `work and reading run together and two cards stay`() {
        assertEquals(StartDecision.Allow(emptyList()), SessionExclusivity.decide(setOf("work"), "reading", rules))
        assertEquals(StartDecision.Allow(emptyList()), SessionExclusivity.decide(setOf("work", "reading"), "chores", rules))
    }

    @Test fun `starting a running tracker again restarts it`() {
        assertEquals(StartDecision.Restart, SessionExclusivity.decide(setOf("reading", "work"), "reading", rules))
        assertEquals(StartDecision.Restart, SessionExclusivity.decide(setOf("sleep"), "sleep", rules))
    }

    @Test fun `nothing starts while sleep runs`() {
        assertEquals(StartDecision.Reject("sleep"), SessionExclusivity.decide(setOf("sleep"), "shower", rules))
        assertEquals(StartDecision.Reject("sleep"), SessionExclusivity.decide(setOf("sleep"), "meal", rules))
        assertEquals(StartDecision.Reject("sleep"), SessionExclusivity.decide(setOf("sleep"), "tracker:12", rules))
    }

    @Test fun `going to bed ends the running sessions`() {
        val d = SessionExclusivity.decide(setOf("reading", "shower"), "sleep", rules)
        assertTrue(d is StartDecision.Allow)
        assertEquals(setOf("reading", "shower"), (d as StartDecision.Allow).close.toSet())
    }

    @Test fun `a pair in E rejects either way`() {
        val r = ExclusivityRules(pairs = setOf(setOf("work", "sport")), alone = emptySet())
        assertEquals(StartDecision.Reject("work"), SessionExclusivity.decide(setOf("work"), "sport", r))
        assertEquals(StartDecision.Reject("sport"), SessionExclusivity.decide(setOf("reading", "sport"), "work", r))
        assertEquals(StartDecision.Allow(emptyList()), SessionExclusivity.decide(setOf("reading"), "work", r))
    }

    @Test fun `the rule numbers come from tracking json and unknown keys are ignored and logged`() {
        val log = ArrayList<String>()
        val c = TrackingConfig.parse(
            """{"sessions":{"alone":["sleep","nap"],"exclusive":[["sleep","meal"],["work","yoga"],["reading"]]}}""",
        ) { log += it }
        assertEquals(setOf("sleep"), c.exclusivity.alone)
        assertEquals(setOf(setOf("sleep", "meal")), c.exclusivity.pairs)
        assertTrue(log.toString(), log.any { "nap" in it } && log.any { "yoga" in it } && log.any { "reading" in it })
    }

    @Test fun `the shipped tracking json keeps sleep alone and no pairs`() {
        val c = TrackingConfig.parse(java.io.File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(ExclusivityRules(pairs = emptySet(), alone = setOf("sleep")), c.exclusivity)
    }

    @Test fun `the bridge numbers are read with their ranges`() {
        val shipped = TrackingConfig.parse(java.io.File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(500, shipped.bridgeNoteMaxChars); assertEquals(92, shipped.bridgeMaxRangeDays)
        val log = ArrayList<String>()
        val c = TrackingConfig.parse("""{"bridge":{"noteMaxChars":10,"maxRangeDays":400}}""") { log += it }
        assertEquals(500, c.bridgeNoteMaxChars); assertEquals(92, c.bridgeMaxRangeDays)
        assertEquals(2, log.size)
        assertEquals(200, TrackingConfig.parse("""{"bridge":{"noteMaxChars":200}}""") { throw AssertionError(it) }.bridgeNoteMaxChars)
    }
}
