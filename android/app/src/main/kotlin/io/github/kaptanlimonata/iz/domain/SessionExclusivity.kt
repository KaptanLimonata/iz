package io.github.kaptanlimonata.iz.domain

/**
 * The exclusivity numbers of tracking.json: [pairs] are unordered key pairs that cannot run together ("E"),
 * [alone] the trackers that run by themselves ("X"). Keys are built-in keys or "tracker:<id>".
 */
data class ExclusivityRules(val pairs: Set<Set<String>>, val alone: Set<String>)

/** What starting a session does to the running ones. */
sealed interface StartDecision {
    /** The tracker is already running: its start moves to now. */
    data object Restart : StartDecision
    /** A running session forbids the start; nothing changes. */
    data class Reject(val blocker: String) : StartDecision
    /** The session starts; the running sessions in [close] end at the start. */
    data class Allow(val close: List<String>) : StartDecision
}

/** Exclusivity rule of architecture/tracking.md section 2. */
object SessionExclusivity {
    /** The key of a tracker in the rule: its built-in key, or "tracker:<id>" for a tracker the user defined. */
    fun key(builtinKey: String?, trackerId: Long): String = builtinKey ?: "tracker:$trackerId"

    /**
     * (1) [key] running → restart. (2) a running r with {r, key} in E, or r in X → reject (blocker r).
     * (3) [key] in X → allow and end every running session. (4) otherwise allow.
     */
    fun decide(running: Set<String>, key: String, rules: ExclusivityRules): StartDecision {
        if (key in running) return StartDecision.Restart
        running.sorted().firstOrNull { r -> r in rules.alone || setOf(r, key) in rules.pairs }?.let { return StartDecision.Reject(it) }
        return StartDecision.Allow(if (key in rules.alone) running.sorted() else emptyList())
    }
}
