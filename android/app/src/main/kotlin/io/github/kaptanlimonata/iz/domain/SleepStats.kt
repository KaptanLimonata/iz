package io.github.kaptanlimonata.iz.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

/** A sleep as the UI and statistics see it (mapped from the Room entity). */
data class Sleep(
    val id: Long,
    val bedAt: LocalDateTime?,
    val wakeAt: LocalDateTime?,
    val flagged: Boolean = false,
    val note: String = "",
    /** A night of split sleeps: its sessions; empty for a session of its own. */
    val parts: List<Sleep> = emptyList(),
) {
    val isComplete: Boolean get() = bedAt != null && wakeAt != null

    /** Time in bed; for a night of [parts] their sum, the awake gaps between them out. */
    val durationMinutes: Long? get() = when {
        parts.isNotEmpty() -> parts.sumOf { it.durationMinutes!! }
        bedAt != null && wakeAt != null -> minutesBetween(bedAt, wakeAt)
        else -> null
    }

    /** True for a bed-only session that is still in progress at [now] ([SessionRules.isRunning]). */
    fun isOpenAt(now: LocalDateTime, limits: SessionLimits): Boolean = SessionRules.isRunning(state(), now.toEpochMinutes(), limits)

    /** True for a bed-only session never closed and too old to be in progress ([SessionRules.isForgotten]). */
    fun isForgottenAt(now: LocalDateTime, limits: SessionLimits): Boolean = SessionRules.isForgotten(state(), now.toEpochMinutes(), limits)

    fun state() = SessionState(id, bedAt?.toEpochMinutes(), wakeAt?.toEpochMinutes(), flagged)

    /** The calendar day a sleep belongs to: the day you got up (or went to bed, if unknown). */
    val dayKey: LocalDate get() = (wakeAt ?: bedAt)!!.toLocalDate()
    val sortKey: LocalDateTime get() = (bedAt ?: wakeAt)!!
}

/**
 * Statistics of time in bed (the manual sessions; tracking.md section 1, "Uyku istatistikleri"). Averages, median,
 * mean bed and wake times and spreads come from main sleeps without recovery sleeps; the total, shortest and longest
 * count recovery sleeps too; naps and recovery sleeps have their own count and total. [avgSleepMinutes] is the
 * watch's sleep duration: null while İz reads no watch data, never filled from time in bed.
 */
data class SleepSummary(
    val count: Int,
    val avgMinutes: Double?,
    val medianMinutes: Long?,
    val shortest: Sleep?,
    val longest: Sleep?,
    val avgBed: LocalTime?,
    val avgWake: LocalTime?,
    /** Spread of bedtimes in minutes: lower = more regular. */
    val bedSpreadMinutes: Double?,
    val wakeSpreadMinutes: Double?,
    val totalMinutes: Long,
    val napCount: Int = 0,
    val napMinutes: Long = 0,
    val recoveryCount: Int = 0,
    val recoveryMinutes: Long = 0,
    val avgSleepMinutes: Double? = null,
)

/**
 * The thresholds of tracking.json `sleep`: [mainSleepMinutes] (60-360, shared with the mood rhythm), [recoveryGapHours]
 * (12-72), [mergeGapMinutes] (0-120, a sleep starting at most this long after the previous one ends is the same
 * night; 0 merges nothing).
 */
data class SleepRules(val mainSleepMinutes: Int = 180, val recoveryGapHours: Int = 24, val mergeGapMinutes: Int = 30) {
    companion object {
        val MERGE_RANGE = 0..120
        val DEFAULT = SleepRules()
        val MAIN_RANGE = 60..360
        val RECOVERY_RANGE = 12..72
    }
}

/** MAIN: a main sleep in the averages; RECOVERY: a main sleep after staying up; NAP: shorter; EXCLUDED: half or flagged. */
enum class SleepKind { MAIN, RECOVERY, NAP, EXCLUDED }

data class ClassifiedSleep(val sleep: Sleep, val kind: SleepKind)

/** One sleep with its two measures: time in bed (manual session) and the watch's sleep (null: "saat verisi yok"). */
data class SleepNight(val sleep: Sleep, val kind: SleepKind, val timeInBedMinutes: Long?, val sleepMinutes: Long?)

data class MonthSleep(val month: YearMonth, val avgMinutes: Double, val count: Int)

object SleepStats {
    fun complete(sessions: List<Sleep>) = sessions.filter { it.isComplete }.sortedBy { it.sortKey }

    /**
     * Main sleep rule: a sleep without both ends, or flagged, is out of the statistics; at least [SleepRules.mainSleepMinutes]
     * is a main sleep, shorter a nap. Recovery rule: a main sleep starting at least [SleepRules.recoveryGapHours] after the
     * end of the previous complete sleep (main or nap); without a previous complete sleep it is not one.
     */
    fun classify(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): List<ClassifiedSleep> {
        val done = mergeNights(complete(sessions).filter { !it.flagged }, rules)
        val kinds = HashMap<Long, SleepKind>()
        var previousEnd: LocalDateTime? = null
        for (s in done) {
            val main = s.durationMinutes!! >= rules.mainSleepMinutes
            val gap = previousEnd?.let { minutesBetween(it, s.bedAt!!) }
            kinds[s.id] = when {
                !main -> SleepKind.NAP
                gap != null && gap >= rules.recoveryGapHours * 60L -> SleepKind.RECOVERY
                else -> SleepKind.MAIN
            }
            previousEnd = s.wakeAt
        }
        val inNights = done.flatMap { n -> if (n.parts.isEmpty()) listOf(n.id) else n.parts.map { it.id } }.toSet()
        return (done.map { ClassifiedSleep(it, kinds.getValue(it.id)) } + sessions.filter { it.id !in inNights }.map { ClassifiedSleep(it, SleepKind.EXCLUDED) })
            .sortedBy { it.sleep.sortKey }
    }

    /**
     * Complete, unflagged sleeps by time; one that starts at most [SleepRules.mergeGapMinutes] after the
     * previous one ends joins its night (a chain joins whole). A night of several parts is one [Sleep] with the first
     * part's id, bedtime and note, the last wake-up and the parts in [Sleep.parts]. The sessions stay as they are.
     */
    fun mergeNights(done: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): List<Sleep> {
        val out = ArrayList<Sleep>()
        var chain = ArrayList<Sleep>()
        fun close() {
            if (chain.size == 1) out += chain[0]
            else if (chain.size > 1) out += Sleep(chain[0].id, chain[0].bedAt, chain.maxOf { it.wakeAt!! }, false, chain[0].note, chain.toList())
            chain = ArrayList()
        }
        for (s in done) {
            val end = chain.maxOfOrNull { it.wakeAt!! }
            if (end != null && !(rules.mergeGapMinutes > 0 && minutesBetween(end, s.bedAt!!) <= rules.mergeGapMinutes)) close()
            chain += s
        }
        close()
        return out
    }

    private fun of(sessions: List<Sleep>, rules: SleepRules, vararg kinds: SleepKind) =
        classify(sessions, rules).filter { it.kind in kinds }.map { it.sleep }

    /** Main sleeps that enter the averages (no naps, no recovery sleeps), by time. */
    fun mainSleeps(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT) = of(sessions, rules, SleepKind.MAIN)

    /** Every sleep with its kind and its two measures. */
    fun nights(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): List<SleepNight> =
        classify(sessions, rules).filter { it.kind != SleepKind.EXCLUDED }.map { SleepNight(it.sleep, it.kind, it.sleep.durationMinutes, null) }

    /** The session currently in progress, if any. */
    fun openSession(sessions: List<Sleep>, now: LocalDateTime, limits: SessionLimits): Sleep? =
        sessions.filter { it.bedAt != null && it.wakeAt == null && !it.flagged }.maxByOrNull { it.bedAt!! }?.takeIf { it.isOpenAt(now, limits) }

    /** Bed-only sessions that were never closed and are too old to be in progress. */
    fun staleOpen(sessions: List<Sleep>, now: LocalDateTime, limits: SessionLimits): List<Sleep> =
        sessions.filter { it.isForgottenAt(now, limits) }

    fun summarize(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): SleepSummary = summarizeKinds(classify(sessions, rules))

    private fun summarizeKinds(k: List<ClassifiedSleep>): SleepSummary {
        fun with(vararg kinds: SleepKind) = k.filter { it.kind in kinds }.map { it.sleep }
        val main = with(SleepKind.MAIN)
        val withRecovery = with(SleepKind.MAIN, SleepKind.RECOVERY)
        val naps = with(SleepKind.NAP)
        val recovery = with(SleepKind.RECOVERY)
        val durs = main.map { it.durationMinutes!! }.sorted()
        val beds = main.map { it.bedAt!!.toLocalTime() }
        val wakes = main.map { it.wakeAt!!.toLocalTime() }
        val none = main.isEmpty()
        return SleepSummary(
            count = main.size,
            avgMinutes = if (none) null else durs.average(),
            medianMinutes = if (none) null else if (durs.size % 2 == 1) durs[durs.size / 2] else (durs[durs.size / 2 - 1] + durs[durs.size / 2]) / 2,
            shortest = withRecovery.minByOrNull { it.durationMinutes!! },
            longest = withRecovery.maxByOrNull { it.durationMinutes!! },
            avgBed = if (none) null else circularMeanOfDay(beds),
            avgWake = if (none) null else circularMeanOfDay(wakes),
            bedSpreadMinutes = if (none) null else circularStdDevMinutes(beds),
            wakeSpreadMinutes = if (none) null else circularStdDevMinutes(wakes),
            totalMinutes = withRecovery.sumOf { it.durationMinutes!! },
            napCount = naps.size, napMinutes = naps.sumOf { it.durationMinutes!! },
            recoveryCount = recovery.size, recoveryMinutes = recovery.sumOf { it.durationMinutes!! },
            avgSleepMinutes = null,
        )
    }

    /** Sessions whose day key falls in [from, to], grouped by day (a day can hold two sleeps); every complete sleep, for the daily view. */
    fun byDay(sessions: List<Sleep>, from: LocalDate, to: LocalDate): Map<LocalDate, List<Sleep>> =
        sessions.filter { it.dayKey in from..to }.groupBy { it.dayKey }.mapValues { (_, v) -> v.sortedBy { it.sortKey } }

    /** The last N main sleeps that enter the averages (by time). */
    fun lastN(sessions: List<Sleep>, n: Int, rules: SleepRules = SleepRules.DEFAULT): List<Sleep> = mainSleeps(sessions, rules).takeLast(n)

    /** The summary of the last [n] main sleeps, kinds decided on the whole history (not summarize(lastN()): that re-classifies). */
    fun summarizeLast(sessions: List<Sleep>, n: Int, rules: SleepRules = SleepRules.DEFAULT): SleepSummary =
        summarizeKinds(classify(sessions, rules).filter { it.kind == SleepKind.MAIN }.takeLast(n))

    /**
     * The summary of the sleeps whose day key is in the last [days] days ending at [today], with kinds decided on the
     * whole history, so a recovery sleep at the window's start stays one.
     */
    fun summarizeDays(sessions: List<Sleep>, days: Int, today: LocalDate, rules: SleepRules = SleepRules.DEFAULT): SleepSummary =
        summarizeKinds(classify(sessions, rules).filter { it.sleep.isComplete && it.sleep.dayKey > today.minusDays(days.toLong()) && it.sleep.dayKey <= today })

    /** Average main-sleep duration per weekday (Monday first) by day key; null where there is no data. */
    fun weekdayPattern(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): List<Double?> {
        val c = mainSleeps(sessions, rules)
        return DayOfWeek.entries.map { dow ->
            val d = c.filter { it.dayKey.dayOfWeek == dow }.map { it.durationMinutes!!.toDouble() }
            if (d.isEmpty()) null else d.average()
        }
    }

    fun monthly(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): List<MonthSleep> =
        mainSleeps(sessions, rules).groupBy { YearMonth.from(it.dayKey) }.map { (m, v) ->
            MonthSleep(m, v.map { it.durationMinutes!!.toDouble() }.average(), v.size)
        }.sortedBy { it.month }

    /** Awake stretches between a main sleep's end and the next main sleep's start (recovery sleeps close them too), longest first. */
    fun awakeStretches(sessions: List<Sleep>, rules: SleepRules = SleepRules.DEFAULT): List<Pair<Sleep, Long>> =
        AwakeDays(sessions, rules, windowHours = 24).stretches()   // stretches do not use the window

    /** Sleep debt/surplus versus a target per night over the last N main sleeps, in minutes. */
    fun balance(sessions: List<Sleep>, n: Int, targetMinutes: Long, rules: SleepRules = SleepRules.DEFAULT): Long? {
        val last = lastN(sessions, n, rules)
        if (last.isEmpty()) return null
        return last.sumOf { it.durationMinutes!! - targetMinutes }
    }
}
