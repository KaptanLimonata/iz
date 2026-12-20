package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate
import java.time.LocalDateTime

/** One awake day's span: from its wake-up to the next main bedtime, at most wakeWindowHours (tracking.md section 8). */
data class AwakeSpan(val date: LocalDate, val from: LocalDateTime, val to: LocalDateTime)

/**
 * The awake day (tracking.md section 8, "Uyanık gün"; section 4, "Kaydın günü"): an awake period runs from a main
 * or recovery sleep's wake-up to the next main or recovery sleep's start; its day is the wake-up's calendar day. Naps,
 * flagged and half sessions never open or split one; a recovery sleep opens its own; a running
 * sleep ends the period at its bedtime. A moment's day ([dayOf]) is the day of the latest wake-up at or before it
 * within [windowHours]; without one (sabahlama, a forgotten "Kalktım") it is its own calendar day. Sleeps are
 * classified once, so one instance serves many records. Every place that needs the awake day uses this class: the mood
 * rhythm and its records' day, the sleep statistics' awake stretches, Durum's sleep measures, the reminders, the bridge.
 */
class AwakeDays(sleeps: List<Sleep>, rules: SleepRules, private val windowHours: Int) {
    /** Main and recovery sleeps in the classification's order, each with the next one's bedtime. */
    private val opening: List<Sleep> = SleepStats.classify(sleeps, rules)
        .filter { it.kind == SleepKind.MAIN || it.kind == SleepKind.RECOVERY }.map { it.sleep }
    private val byWake: List<Sleep> = opening.sortedBy { it.wakeAt!! }
    private val wakes: List<LocalDateTime> = byWake.map { it.wakeAt!! }
    private val running: LocalDateTime? = sleeps.filter { it.bedAt != null && it.wakeAt == null && !it.flagged }.maxOfOrNull { it.bedAt!! }

    /** W of [at]: the latest wake-up at or before it, at most windowHours earlier; null when there is none. */
    fun wakeUp(at: LocalDateTime): LocalDateTime? = indexAt(at)?.let { wakes[it] }

    /** The awake day a moment belongs to (a record after midnight stays in the day before it). */
    fun dayOf(at: LocalDateTime): LocalDate = (wakeUp(at) ?: at).toLocalDate()

    /**
     * The awake day dated [date]: from its first wake-up to the end of its last period (the next main or recovery
     * bedtime, a running sleep's bedtime, or the window, whichever comes first); null when no wake-up falls on it.
     */
    fun day(date: LocalDate): AwakeSpan? {
        val on = byWake.filter { it.wakeAt!!.toLocalDate() == date }
        if (on.isEmpty()) return null
        val last = on.last()
        return AwakeSpan(date, on.first().wakeAt!!, end(last))
    }

    /** Awake stretches between a wake-up and the next main or recovery bedtime (no window), longest first. */
    fun stretches(): List<Pair<Sleep, Long>> =
        (0 until opening.size - 1).map { opening[it] to minutesBetween(opening[it].wakeAt!!, opening[it + 1].bedAt!!) }
            .sortedByDescending { it.second }

    private fun end(s: Sleep): LocalDateTime {
        val w = s.wakeAt!!
        val i = opening.indexOf(s)
        val next = opening.getOrNull(i + 1)?.bedAt ?: running?.takeIf { it.isAfter(w) }
        val window = w.plusHours(windowHours.toLong())
        return if (next != null && next.isBefore(window)) next else window
    }

    private fun indexAt(at: LocalDateTime): Int? {
        var i = wakes.binarySearch(at).let { if (it >= 0) it else -it - 2 }
        while (i + 1 < wakes.size && !wakes[i + 1].isAfter(at)) i++   // equal times: the last of them
        if (i < 0) return null
        return i.takeIf { minutesBetween(wakes[it], at) <= windowHours * 60L }
    }

    companion object {
        /** The awake day a main or recovery sleep opens: its wake-up's calendar day. */
        fun dateOf(sleep: Sleep): LocalDate = sleep.wakeAt!!.toLocalDate()
    }
}
