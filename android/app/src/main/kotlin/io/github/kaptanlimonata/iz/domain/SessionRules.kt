package io.github.kaptanlimonata.iz.domain

/**
 * Numbers of the session rules for one tracker (architecture/tracking.md section 2), read from tracking.json.
 * [misTapMinutes]: a session ended this many minutes or fewer after its start is a mis-tap and is deleted.
 * [openLimitHours]: a running session this old is a forgotten one and becomes a half session.
 */
data class SessionLimits(val misTapMinutes: Int, val openLimitHours: Int) {
    val openLimitMinutes: Long get() = openLimitHours * 60L
}

/** The part of a stored session the rules look at. Times are naive local epoch minutes. */
data class SessionState(val id: Long, val startAt: Long?, val endAt: Long?, val flagged: Boolean)

/** What to do with the stored sessions when a session is started. */
sealed interface StartAction {
    /** Open a new session at the given time. */
    data object Insert : StartAction
    /** The tracker already has a running session: move its start to now (restart). */
    data class Restart(val id: Long) : StartAction
}

/** What to do with the stored sessions when a session is ended. */
sealed interface EndAction {
    /** Ended right after it started: undo it. */
    data class Delete(val id: Long) : EndAction
    data class Close(val id: Long) : EndAction
    /** Nothing is running: store an end without a start (flagged half session). */
    data object InsertHalf : EndAction
}

/** Mis-tap, forgotten session and restart rules; they apply to every session tracker. */
object SessionRules {
    /** True when [s] is running at [now]: started, not ended, not flagged and younger than the open limit. */
    fun isRunning(s: SessionState, now: Long, limits: SessionLimits): Boolean =
        s.startAt != null && s.endAt == null && !s.flagged && now - s.startAt < limits.openLimitMinutes

    /** True when [s] was started and never ended, and is too old to be running: it becomes a half session. */
    fun isForgotten(s: SessionState, now: Long, limits: SessionLimits): Boolean =
        s.startAt != null && s.endAt == null && !s.flagged && now - s.startAt >= limits.openLimitMinutes

    /** [latest] is the tracker's most recent session after forgotten ones were flagged. */
    fun onStart(latest: SessionState?, now: Long, limits: SessionLimits): StartAction =
        if (latest != null && isRunning(latest, now, limits)) StartAction.Restart(latest.id) else StartAction.Insert

    fun onEnd(latest: SessionState?, now: Long, limits: SessionLimits): EndAction = when {
        latest == null || !isRunning(latest, now, limits) -> EndAction.InsertHalf
        now - latest.startAt!! <= limits.misTapMinutes -> EndAction.Delete(latest.id)
        else -> EndAction.Close(latest.id)
    }
}
