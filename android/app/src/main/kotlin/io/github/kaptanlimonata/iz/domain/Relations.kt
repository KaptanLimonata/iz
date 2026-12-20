package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate

/** tracking.json `relations` (architecture/tracking.md section 8): [minGroupNights] 1-14, [sleepGroupsHours] two rising values 3-12, [screenLookedMinutes] 0-30. */
data class RelationsConfig(val minGroupNights: Int = 3, val sleepGroupsHours: Pair<Int, Int> = 6 to 7, val screenLookedMinutes: Int = 2) {
    companion object {
        val MIN_GROUP_RANGE = 1..14
        val GROUP_HOURS_RANGE = 3..12
        val LOOKED_RANGE = 0..30
    }
}

/** How an awake day is opened: by a night, by a recovery sleep (marked, out of groups and averages), or not at all (sabahladın). */
enum class NightState { NIGHT, RECOVERY, SABAHLAMA }

// Sabah rengi ve gece: morning colour by the night's sleep

data class MorningDay(val date: LocalDate, val state: NightState, val bedMin: Long?, val latency: Long?, val sleepMinutes: Double?, val firstMood: MoodPoint?)
/** A sleep group: hours [fromHours, toHours) (null: open end), its nights and the average colour (null under minGroupNights: drawn faint). */
data class MoodGroup(val fromHours: Int?, val toHours: Int?, val nights: Int, val color: MoodPoint?)
/** [message]: "no_morning" (no morning record in the range), "no_watch" (no watch sleep), or null. */
data class MorningResult(val rows: List<MorningDay>, val groups: List<MoodGroup>, val message: String?)

// Uyku ve günün ritmi: the day's rhythm after short and long nights

data class RhythmNight(val date: LocalDate, val state: NightState, val sleepMinutes: Double?, val latency: Long?, val nightMotion: Double?, val positions: List<MoodPoint?>)
/** [short], [long]: per rhythm position, the average colour of the days after the shortest and the longest third of nights (null position: no record). */
data class RhythmResult(val rows: List<RhythmNight>, val n: Int, val third: Int, val shown: Boolean, val short: List<MoodPoint?>, val long: List<MoodPoint?>, val message: String?)

// Adım ve yerler: steps by the day's places

data class PlaceDayInput(val date: LocalDate, val steps: Double?, val stays: StayDay?)
data class PlaceDayRow(val date: LocalDate, val steps: Double?, val places: List<Pair<Place?, Long>>, val travelMinutes: Long)
/** Days whose longest stay was [place] (null: abroad), and their average steps (null under minGroupNights). */
data class PlaceSteps(val place: Place?, val days: Int, val avgSteps: Double?)
data class PlacesResult(val rows: List<PlaceDayRow>, val byPlace: List<PlaceSteps>, val message: String?)

// Son ekran ve uykuya geçiş: the last screen use and falling asleep

/** [screen]: screen-on intervals [start, end) in local minutes; [coverage] likewise; both null without usage access. */
data class ScreenNight(val date: LocalDate, val state: NightState, val bedMin: Long?, val latency: Long?, val screen: List<LongRange>?, val coverage: List<LongRange>?)
/** [a]: minutes on the screen after bedtime; [k]: minutes from the screen off to falling asleep; [why] when they are null: "no_sleep", "no_watch", "no_access", "no_coverage". */
data class ScreenRow(val date: LocalDate, val state: NightState, val bedMin: Long?, val asleepMin: Long?, val a: Long?, val k: Long?, val looked: Boolean, val why: String?)
data class ScreenResult(val rows: List<ScreenRow>, val avgK: Double?, val avgA: Double?, val lookedNights: Int, val message: String?)

/**
 * The four relations (architecture/tracking.md section 8), pure: the data layer brings each awake day's night
 * (the merged night), the watch's sleep and the records. Mood leaves only as a colour or an order:
 * averages are [MoodPoint]s for [MoodPalette], never shown as numbers.
 */
object Relations {
    private fun counts(state: NightState) = state == NightState.NIGHT

    /** The colour of several records: valence and arousal averaged apart (tracking.md section 8, "Ortalama renk"). */
    fun average(points: List<MoodPoint>): MoodPoint? =
        if (points.isEmpty()) null else MoodPoint(points.map { it.valence }.average().toFloat(), points.map { it.arousal }.average().toFloat())

    /** Sabah rengi ve gece: three groups by the watch's sleep U (< low, low ≤ U < high, ≥ high hours), each its average morning colour. */
    fun morning(days: List<MorningDay>, cfg: RelationsConfig): MorningResult {
        val (low, high) = cfg.sleepGroupsHours
        val eligible = days.filter { counts(it.state) && it.sleepMinutes != null && it.firstMood != null }
        fun group(from: Int?, to: Int?): MoodGroup {
            val inside = eligible.filter { (from == null || it.sleepMinutes!! >= from * 60) && (to == null || it.sleepMinutes!! < to * 60) }
            return MoodGroup(from, to, inside.size, if (inside.size >= cfg.minGroupNights) average(inside.map { it.firstMood!! }) else null)
        }
        val message = when {
            days.none { it.firstMood != null } -> "no_morning"
            days.none { counts(it.state) && it.sleepMinutes != null } -> "no_watch"
            else -> null
        }
        return MorningResult(days, listOf(group(null, low), group(low, high), group(high, null)), message)
    }

    /**
     * Uyku ve günün ritmi: n nights with a known watch sleep (no recovery); the days after the shortest and the longest
     * ⌊n/3⌋ nights, per rhythm position, their average colour; shown when ⌊n/3⌋ ≥ minGroupNights.
     */
    fun rhythm(nights: List<RhythmNight>, cfg: RelationsConfig): RhythmResult {
        val known = nights.filter { counts(it.state) && it.sleepMinutes != null }.sortedBy { it.sleepMinutes }
        val third = known.size / 3
        val width = nights.maxOfOrNull { it.positions.size } ?: 0
        fun byPosition(group: List<RhythmNight>) = (0 until width).map { i -> average(group.mapNotNull { it.positions.getOrNull(i) }) }
        val short = byPosition(known.take(third)); val long = byPosition(known.takeLast(third))
        val message = when {
            nights.none { it.state != NightState.SABAHLAMA } -> "no_sleep"
            known.isEmpty() -> "no_watch"
            else -> null
        }
        return RhythmResult(nights, known.size, third, third >= cfg.minGroupNights && third > 0, short, long, message)
    }

    /** Adım ve yerler: every district of the day by minutes, and steps by the day's longest district (days with steps and stays). */
    fun places(days: List<PlaceDayInput>, cfg: RelationsConfig): PlacesResult {
        val rows = days.map { d ->
            PlaceDayRow(d.date, d.steps, d.stays?.minutes.orEmpty().entries.sortedByDescending { it.value }.map { it.key to it.value }, d.stays?.travelMinutes ?: 0)
        }
        val assigned = rows.filter { it.steps != null && it.places.isNotEmpty() }.groupBy { it.places.first().first }
        val byPlace = assigned.map { (place, list) ->
            PlaceSteps(place, list.size, if (list.size >= cfg.minGroupNights) list.map { it.steps!! }.average() else null)
        }.sortedByDescending { it.days }
        return PlacesResult(rows, byPlace, if (rows.all { it.places.isEmpty() && it.travelMinutes == 0L }) "no_stays" else null)
    }

    /** Ranges [first, last) merged where one ends where the next starts (midnight-split screen samples are one interval). */
    private fun merge(ranges: List<LongRange>): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (r in ranges.sortedBy { it.first }) {
            val l = out.lastOrNull()
            if (l != null && r.first <= l.last) out[out.size - 1] = l.first..maxOf(l.last, r.last) else out += r
        }
        return out
    }

    private fun covers(coverage: List<LongRange>, from: Long, to: Long): Boolean {
        var at = from
        for (c in merge(coverage)) { if (c.first <= at && c.last > at) at = c.last; if (at >= to) return true }
        return at >= to
    }

    /**
     * Son ekran ve uykuya geçiş: b the night's bedtime, s = b + L (no L, no s); A the screen time in [b, s); e the end
     * of the last screen interval starting before s; K = 0 if e ≥ s, else s − max(e, b). None without usage access or
     * when coverage does not hold [min(b, e), s). Averages and the looked count leave recovery nights out.
     */
    fun screen(nights: List<ScreenNight>, cfg: RelationsConfig): ScreenResult {
        val rows = nights.map { n ->
            val b = n.bedMin
            if (n.state == NightState.SABAHLAMA || b == null) return@map ScreenRow(n.date, n.state, null, null, null, null, false, "no_sleep")
            val s = n.latency?.let { b + it } ?: return@map ScreenRow(n.date, n.state, b, null, null, null, false, "no_watch")
            if (n.screen == null || n.coverage == null) return@map ScreenRow(n.date, n.state, b, s, null, null, false, "no_access")
            val on = merge(n.screen)
            val e = on.lastOrNull { it.first < s }?.last
            if (!covers(n.coverage, minOf(b, e ?: b), s)) return@map ScreenRow(n.date, n.state, b, s, null, null, false, "no_coverage")
            val a = on.sumOf { maxOf(0L, minOf(it.last, s) - maxOf(it.first, b)) }
            val k = if (e != null && e >= s) 0L else s - maxOf(e ?: b, b)
            ScreenRow(n.date, n.state, b, s, a, k, a >= cfg.screenLookedMinutes, null)
        }
        val counted = rows.filter { counts(it.state) && it.a != null }
        val enough = counted.size >= cfg.minGroupNights
        val message = when {
            rows.none { it.why != "no_sleep" } -> "no_sleep"
            rows.filter { it.why != "no_sleep" }.all { it.why == "no_watch" } -> "no_watch"
            rows.filter { it.why != "no_sleep" && it.why != "no_watch" }.let { r -> r.isNotEmpty() && r.all { it.why == "no_access" } } -> "no_access"
            else -> null
        }
        return ScreenResult(rows, if (enough) counted.map { it.k!! }.average() else null, if (enough) counted.map { it.a!! }.average() else null,
            counted.count { it.looked }, message)
    }
}
