package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate

/** An explicit location record: the ordered places of one day. */
data class LocDay(val date: LocalDate, val places: List<String>, val note: String = "") {
    val isJourney: Boolean get() = places.size > 1
    val endPlace: String get() = places.last()
}

/** One day on the derived timeline; [explicit] is false when the place was carried forward. */
data class TimelineDay(val date: LocalDate, val places: List<String>, val explicit: Boolean) {
    val endPlace: String get() = places.last()
    val isJourney: Boolean get() = places.size > 1
}

/** A run of consecutive days ending in the same place. */
data class Stay(val place: String, val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (end.toEpochDay() - start.toEpochDay()).toInt() + 1
}

object LocationStats {
    /**
     * Fills the days between explicit records with the previous day's end place,
     * from the first record up to [until] (inclusive). Records after [until] are ignored.
     */
    fun timeline(explicit: List<LocDay>, until: LocalDate): List<TimelineDay> {
        val byDate = explicit.filter { it.places.isNotEmpty() && !it.date.isAfter(until) }.associateBy { it.date }
        if (byDate.isEmpty()) return emptyList()
        val first = byDate.keys.min()
        val out = ArrayList<TimelineDay>()
        var last: String? = null
        var d = first
        while (!d.isAfter(until)) {
            val rec = byDate[d]
            if (rec != null) {
                out.add(TimelineDay(d, rec.places, true)); last = rec.endPlace
            } else {
                out.add(TimelineDay(d, listOf(last!!), false))
            }
            d = d.plusDays(1)
        }
        return out
    }

    fun stays(timeline: List<TimelineDay>): List<Stay> {
        val out = ArrayList<Stay>()
        for (day in timeline) {
            val lastStay = out.lastOrNull()
            if (lastStay != null && lastStay.place == day.endPlace) out[out.size - 1] = lastStay.copy(end = day.date)
            else out.add(Stay(day.endPlace, day.date, day.date))
        }
        return out
    }

    /** Days per place, counting the place where each day ended. Sorted by count. */
    fun daysPerPlace(timeline: List<TimelineDay>): List<Pair<String, Int>> =
        timeline.groupingBy { it.endPlace }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }

    /** How many times each place was passed through: neither the origin nor the end of a journey day. */
    fun transitCounts(timeline: List<TimelineDay>): List<Pair<String, Int>> =
        timeline.filter { it.isJourney }.flatMap { it.places.drop(1).dropLast(1) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }

    fun journeyDays(timeline: List<TimelineDay>): List<TimelineDay> = timeline.filter { it.isJourney }

    fun currentStay(timeline: List<TimelineDay>): Stay? = stays(timeline).lastOrNull()

    fun longestStay(timeline: List<TimelineDay>): Stay? = stays(timeline).maxByOrNull { it.days }

    /** Distinct places ever recorded, most frequent (by any mention) first. */
    fun knownPlaces(explicit: List<LocDay>): List<String> =
        explicit.flatMap { it.places }.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
}
