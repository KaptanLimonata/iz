package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate
import java.time.YearMonth

/** A generic day value as the UI sees it. */
data class DayValue(val date: LocalDate, val value: Double?, val text: String = "", val note: String = "") {
    val choices: List<String> get() = text.unpackList()
}

data class Streaks(val current: Int, val best: Int, val bestStart: LocalDate?, val bestEnd: LocalDate?)

object GenericStats {
    fun inRange(entries: List<DayValue>, from: LocalDate, to: LocalDate) = entries.filter { it.date in from..to }

    /** Summary value of a period according to the tracker's aggregation. */
    fun aggregate(entries: List<DayValue>, aggregation: Aggregation): Double? {
        val v = entries.mapNotNull { it.value }
        if (v.isEmpty()) return null
        return when (aggregation) {
            Aggregation.SUM -> v.sum()
            Aggregation.AVERAGE -> v.average()
            Aggregation.LAST -> entries.filter { it.value != null }.maxByOrNull { it.date }!!.value
        }
    }

    fun latest(entries: List<DayValue>): DayValue? = entries.filter { it.value != null || it.text.isNotEmpty() }.maxByOrNull { it.date }

    /** Change between the latest value and the latest value at least [days] days earlier. */
    fun delta(entries: List<DayValue>, days: Int): Double? {
        val withV = entries.filter { it.value != null }.sortedBy { it.date }
        val last = withV.lastOrNull() ?: return null
        val ref = withV.lastOrNull { it.date <= last.date.minusDays(days.toLong()) } ?: return null
        return last.value!! - ref.value!!
    }

    /** Boolean trackers: current streak (ending today or yesterday) and best streak. */
    fun streaks(entries: List<DayValue>, today: LocalDate): Streaks {
        val done = entries.filter { (it.value ?: 0.0) >= 1.0 }.map { it.date }.toSortedSet()
        if (done.isEmpty()) return Streaks(0, 0, null, null)
        var best = 0; var bestStart: LocalDate? = null; var bestEnd: LocalDate? = null
        var runStart: LocalDate? = null; var prev: LocalDate? = null; var run = 0
        for (d in done) {
            if (prev != null && prev.plusDays(1) == d) run++ else { run = 1; runStart = d }
            if (run > best) { best = run; bestStart = runStart; bestEnd = d }
            prev = d
        }
        var current = 0
        var cursor = if (today in done) today else today.minusDays(1)
        while (cursor in done) { current++; cursor = cursor.minusDays(1) }
        return Streaks(current, best, bestStart, bestEnd)
    }

    /** Boolean trackers: done days and the number of days in [from, to]. */
    fun completion(entries: List<DayValue>, from: LocalDate, to: LocalDate): Pair<Int, Int> {
        val done = inRange(entries, from, to).count { (it.value ?: 0.0) >= 1.0 }
        val total = (to.toEpochDay() - from.toEpochDay()).toInt() + 1
        return done to total
    }

    /** Choice trackers: how many days each option was picked. */
    fun choiceCounts(entries: List<DayValue>): List<Pair<String, Int>> =
        entries.flatMap { it.choices }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }

    data class Period(val label: String, val start: LocalDate, val end: LocalDate, val value: Double?, val count: Int)

    /** Weekly aggregates for the last [weeks] weeks (Monday-first), oldest first. */
    fun weekly(entries: List<DayValue>, aggregation: Aggregation, weeks: Int, today: LocalDate): List<Period> {
        val thisWeek = today.startOfWeek()
        return (weeks - 1 downTo 0).map { i ->
            val s = thisWeek.minusWeeks(i.toLong()); val e = s.plusDays(6)
            val inR = inRange(entries, s, e)
            Period(Tr.dayMonthShort(s), s, e, aggregate(inR, aggregation), inR.count { it.value != null })
        }
    }

    /** Monthly aggregates for the last [months] months, oldest first. */
    fun monthly(entries: List<DayValue>, aggregation: Aggregation, months: Int, today: LocalDate): List<Period> {
        val thisMonth = YearMonth.from(today)
        return (months - 1 downTo 0).map { i ->
            val m = thisMonth.minusMonths(i.toLong())
            val s = m.atDay(1); val e = m.atEndOfMonth()
            val inR = inRange(entries, s, e)
            Period(Tr.monthsShort[m.monthValue - 1], s, e, aggregate(inR, aggregation), inR.count { it.value != null })
        }
    }

    fun average(entries: List<DayValue>): Double? = entries.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average()
}
