package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs

/**
 * Numbers of tracking.json `mood` (tracking.md section 4, "Ritim kuralı"): [count] N (3-8), [intervalMinutes] (60-480),
 * [firstOffsetMinutes] (30-240), [skipIfRecentMinutes] (0-180), [wakeWindowHours] (1-24), [fallbackWakeTime] (05:00-12:00).
 */
data class RhythmConfig(
    val count: Int = 4,
    val intervalMinutes: Int = 240,
    val firstOffsetMinutes: Int = 90,
    val skipIfRecentMinutes: Int = 60,
    val wakeWindowHours: Int = 20,
    val fallbackWakeTime: LocalTime = LocalTime.of(7, 30),
) {
    companion object {
        val COUNT_RANGE = 3..8
        val INTERVAL_RANGE = 60..480
        val OFFSET_RANGE = 30..240
        val SKIP_RANGE = 0..180
        val WINDOW_RANGE = 1..24
        val FALLBACK_EARLIEST: LocalTime = LocalTime.of(5, 0)
        val FALLBACK_LATEST: LocalTime = LocalTime.of(12, 0)
    }
}

/** The alarms of the current awake period: [wake] W (null: fallback day), the times still ahead, and when to compute again. */
data class RhythmPlan(val wake: LocalDateTime?, val times: List<LocalDateTime>, val resyncAt: LocalDateTime)

/** A mood record as the rhythm sees it; [slot] < 10 is a morning (0) or evening (1) record from before schema 3. */
data class MoodRef(val id: Long, val at: LocalDateTime, val slot: Int)

/** One awake day's rhythm: one record (or none) per position, and the extra measurements not shown in the row. */
data class RhythmDay(val date: LocalDate, val wake: LocalDateTime?, val positions: List<MoodRef?>, val extras: List<MoodRef>)

/** Mood rhythm of tracking.md section 4: notification times from the wake-up, the record's day and its place in the day. */
object MoodRhythm {
    /** `t_i = W + firstOffsetMinutes + i · intervalMinutes`, i = 0 … N−1. */
    fun times(w: LocalDateTime, cfg: RhythmConfig): List<LocalDateTime> =
        (0 until cfg.count).map { w.plusMinutes(cfg.firstOffsetMinutes + it.toLong() * cfg.intervalMinutes) }

    /**
     * W: the end of the last closed main sleep (at least mainSleepMinutes, not flagged; naps and half sessions do not
     * count) that ends at or before [at] and at most wakeWindowHours before it; null when there is none.
     */
    fun wakeUp(sleeps: List<Sleep>, at: LocalDateTime, rules: SleepRules, cfg: RhythmConfig): LocalDateTime? =
        AwakeDays(sleeps, rules, cfg.wakeWindowHours).wakeUp(at)

    /**
     * The times to set now: none while a sleep runs; from W, or from today's fallbackWakeTime without one; only times
     * after [now]. [RhythmPlan.resyncAt]: W + wakeWindowHours (the period ends and the fallback takes over), or the next
     * midnight on a fallback day, so a day without a record change still gets its alarms.
     */
    fun plan(sleeps: List<Sleep>, now: LocalDateTime, sleepRunning: Boolean, rules: SleepRules, cfg: RhythmConfig): RhythmPlan {
        val w = wakeUp(sleeps, now, rules, cfg)
        val resync = w?.plusHours(cfg.wakeWindowHours.toLong()) ?: now.toLocalDate().plusDays(1).atStartOfDay()
        if (sleepRunning) return RhythmPlan(w, emptyList(), resync)
        val base = w ?: now.toLocalDate().atTime(cfg.fallbackWakeTime)
        return RhythmPlan(w, times(base, cfg).filter { it.isAfter(now) }, resync)
    }

    /** At an alarm: no notification while a sleep runs or when a mood was recorded within skipIfRecentMinutes before [t]. */
    fun shouldNotify(t: LocalDateTime, sleepRunning: Boolean, moodTimes: List<LocalDateTime>, cfg: RhythmConfig): Boolean =
        !sleepRunning && moodTimes.none { !it.isAfter(t) && minutesBetween(it, t) < cfg.skipIfRecentMinutes }

    /** A record's day: the calendar day of its W, or its own day without one (a late record stays in its awake day). */
    fun dayOf(at: LocalDateTime, sleeps: List<Sleep>, rules: SleepRules, cfg: RhythmConfig): LocalDate =
        AwakeDays(sleeps, rules, cfg.wakeWindowHours).dayOf(at)

    /**
     * The day's row: a morning record from before schema 3 is the first position and an evening record the last; any other record
     * takes the position whose time is nearest; of two on one position the nearer stays and the other is an extra.
     * Without a wake-up the day's times start at fallbackWakeTime. Derived on every display; nothing is stored.
     */
    fun arrange(records: List<MoodRef>, wake: LocalDateTime?, date: LocalDate, cfg: RhythmConfig): RhythmDay {
        val t = times(wake ?: date.atTime(cfg.fallbackWakeTime), cfg)
        val positions = arrayOfNulls<MoodRef>(cfg.count)
        val extras = ArrayList<MoodRef>()
        fun distance(r: MoodRef, i: Int) = abs(minutesBetween(t[i], r.at))
        fun place(r: MoodRef, i: Int) {
            val old = positions[i]
            if (old == null) positions[i] = r
            else if (old.slot < 10 || distance(old, i) <= distance(r, i)) extras += r
            else { positions[i] = r; extras += old }
        }
        for (r in records.sortedBy { it.at }) when {
            r.slot == 0 -> place(r, 0)
            r.slot in 1..9 -> place(r, cfg.count - 1)
            else -> place(r, t.indices.minBy { distance(r, it) })
        }
        return RhythmDay(date, wake, positions.toList(), extras.sortedBy { it.at })
    }
}
