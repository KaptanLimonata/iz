package io.github.kaptanlimonata.iz.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A Timeline visit: its interval (UTC ms), the local offset and the place's point (only in memory, never stored). */
data class TimelineVisit(val startMs: Long, val endMs: Long, val offsetMin: Int, val lat: Double, val lng: Double, val level: Int)

/** A Timeline activity (a move): its interval and its two ends. */
data class TimelineActivity(val startMs: Long, val endMs: Long, val offsetMin: Int, val startLat: Double, val startLng: Double, val endLat: Double, val endLng: Double)

/** A point of a Timeline path. */
data class TimelinePoint(val timeMs: Long, val lat: Double, val lng: Double)

/** What a Timeline file holds for İz. */
data class TimelineData(val visits: List<TimelineVisit>, val activities: List<TimelineActivity>, val points: List<TimelinePoint>)

/** A stay or a trip as `place_stays` keeps it: no coordinate, only the district (null place: abroad, or a trip). */
data class StayRow(val startMs: Long, val endMs: Long, val offsetMin: Int, val kind: String, val place: Place?, val passed: List<String>) {
    /** Derived from the interval and the kind: the same file, or an overlapping new export, gives the same id. */
    val externalId: String get() = "$kind:$startMs:$endMs"
    companion object { const val STAY = "stay"; const val TRAVEL = "travel"; const val ABROAD = "yurt dışı" }
}

/** One local day: minutes per district (null key: abroad) and minutes on the road. */
data class StayDay(val minutes: Map<Place?, Long>, val travelMinutes: Long)

/**
 * The stay rule (architecture/tracking.md section 1, "Kalış kuralı"):
 * - Every `visit` of hierarchy level 0 is a stay at its point's district (null: abroad). A visit of a deeper level lies
 *   inside a level-0 visit and adds nothing.
 * - Every `activity` is a trip: its time is "on the road"; the districts it passes come from its two ends and the path
 *   points inside its interval, in order, once each. `timelinePath` segments are not trips: they trace the whole day and
 *   mostly lie inside visits; their points only name the districts a trip passes.
 * - Two consecutive stays in one district (or both abroad) with nothing between them and a gap shorter than
 *   mergeHours merge; the gap counts as spent there. 0 merges nothing.
 * - A stretch without any record is unknown: no row.
 */
object StayRules {
    private fun sameSpot(x: Place?, y: Place?) = x?.districtCode == y?.districtCode

    fun rows(data: TimelineData, locate: (Double, Double) -> Place?, mergeHours: Int): List<StayRow> {
        val stays = data.visits.filter { it.level == 0 }.map { StayRow(it.startMs, it.endMs, it.offsetMin, StayRow.STAY, locate(it.lat, it.lng), emptyList()) }
        val points = data.points.sortedBy { it.timeMs }
        val trips = data.activities.map { a ->
            val inside = points.filter { it.timeMs in a.startMs..a.endMs }
            val codes = (listOf(a.startLat to a.startLng) + inside.map { it.lat to it.lng } + listOf(a.endLat to a.endLng))
                .mapNotNull { (lat, lng) -> locate(lat, lng)?.districtCode }.distinct()
            StayRow(a.startMs, a.endMs, a.offsetMin, StayRow.TRAVEL, null, codes)
        }
        val gap = mergeHours * 3_600_000L
        val out = ArrayList<StayRow>()
        for (r in (stays + trips).sortedWith(compareBy({ it.startMs }, { it.endMs }))) {
            val last = out.lastOrNull()
            if (gap > 0 && last != null && last.kind == StayRow.STAY && r.kind == StayRow.STAY && sameSpot(last.place, r.place) && r.startMs - last.endMs < gap) {
                out[out.size - 1] = last.copy(endMs = maxOf(last.endMs, r.endMs))
            } else out += r
        }
        return out
    }

    /** Minutes per local day (each row's own offset) in [from, to], stays per district and trips, split at local midnight. */
    fun byDay(rows: List<StayRow>, from: LocalDate, to: LocalDate): Map<LocalDate, StayDay> {
        val minutes = HashMap<LocalDate, HashMap<Place?, Long>>()
        val travel = HashMap<LocalDate, Long>()
        for (r in rows) {
            val zone = ZoneOffset.ofTotalSeconds(r.offsetMin * 60)
            var s = r.startMs
            while (s < r.endMs) {
                val day = Instant.ofEpochMilli(s).atOffset(zone).toLocalDate()
                val end = minOf(r.endMs, day.plusDays(1).atStartOfDay().toInstant(zone).toEpochMilli())
                if (day in from..to) {
                    val m = (end - s) / 60_000
                    if (r.kind == StayRow.TRAVEL) travel[day] = (travel[day] ?: 0) + m
                    else minutes.getOrPut(day) { HashMap() }.merge(r.place, m, Long::plus)
                }
                s = end
            }
        }
        return (minutes.keys + travel.keys).associateWith { StayDay(minutes[it].orEmpty(), travel[it] ?: 0) }.toSortedMap()
    }
}
