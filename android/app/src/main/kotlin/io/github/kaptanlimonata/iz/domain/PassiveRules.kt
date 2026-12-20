package io.github.kaptanlimonata.iz.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Usage events İz reads (passive-sources.md row 4): screen on and off, keyguard gone (an unlock), device shutdown and startup. */
enum class ScreenEventType { ON, OFF, UNLOCK, SHUTDOWN, STARTUP }

data class ScreenEvent(val atMs: Long, val type: ScreenEventType)

/**
 * One `passive_samples` row of the screen tracker: [kind] [ScreenTime.SCREEN_ON] (an on interval within one local day,
 * [value] its minutes) or [ScreenTime.UNLOCK] (a point, value 1). No app name is read or stored.
 */
data class ScreenSample(val startMs: Long, val endMs: Long, val kind: String, val value: Double)

/** A poll's rows and the screen state it hands to the next poll: on since [onSince] (the poll's end), or off. */
data class ScreenPoll(val samples: List<ScreenSample>, val onSince: Long?)

/** Screen time and unlocks from usage events (tracking.md sections 1 and 5). */
object ScreenTime {
    const val SCREEN_ON = "screen_on"
    const val UNLOCK = "unlock"

    /**
     * Reads the events of (fromMs, toMs] in order with the carried state: ON opens an interval (a second ON does not
     * restart it); OFF or SHUTDOWN closes it; STARTUP leaves the screen off; UNLOCK is a point sample. An interval
     * still open at [toMs] is counted up to it and carried on as on since [toMs], so the next poll neither loses nor
     * repeats it. Intervals are split at local midnights of [zone].
     */
    fun poll(events: List<ScreenEvent>, onSince: Long?, fromMs: Long, toMs: Long, zone: ZoneId): ScreenPoll {
        val out = ArrayList<ScreenSample>()
        var since = onSince
        fun close(end: Long) { since?.let { if (end > it) out += split(it, end, zone) }; since = null }
        for (e in events.sortedBy { it.atMs }) {
            if (e.atMs <= fromMs || e.atMs > toMs) continue
            when (e.type) {
                ScreenEventType.ON -> if (since == null) since = e.atMs
                ScreenEventType.OFF, ScreenEventType.SHUTDOWN -> close(e.atMs)
                ScreenEventType.STARTUP -> since = null
                ScreenEventType.UNLOCK -> out += ScreenSample(e.atMs, e.atMs, UNLOCK, 1.0)
            }
        }
        val open = since
        if (open != null && toMs > open) out += split(open, toMs, zone)
        return ScreenPoll(out.sortedBy { it.startMs }, if (open != null) toMs else null)
    }

    private fun split(start: Long, end: Long, zone: ZoneId): List<ScreenSample> {
        val out = ArrayList<ScreenSample>()
        var a = start
        while (a < end) {
            val nextMidnight = Instant.ofEpochMilli(a).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val b = minOf(end, nextMidnight)
            out += ScreenSample(a, b, SCREEN_ON, (b - a) / 60_000.0)
            a = b
        }
        return out
    }

    /** Where a poll starts reading: the cursor, but never more than [lookbackHours] back (events are kept a few days). */
    fun readFrom(cursor: Long?, nowMs: Long, lookbackHours: Int): Long {
        val earliest = nowMs - lookbackHours * 3_600_000L
        return if (cursor == null || cursor < earliest) earliest else cursor
    }

    /** The carried "on since" state is valid only when the poll starts where the last one ended. */
    fun carried(onSince: Long?, cursor: Long?, from: Long): Long? = if (onSince != null && cursor == from) onSince else null

    private fun day(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun minutesByDay(samples: List<ScreenSample>, zone: ZoneId): Map<LocalDate, Double> =
        samples.filter { it.kind == SCREEN_ON }.groupBy { day(it.startMs, zone) }.mapValues { (_, v) -> v.sumOf { it.value } }

    fun unlocksByDay(samples: List<ScreenSample>, zone: ZoneId): Map<LocalDate, Int> =
        samples.filter { it.kind == UNLOCK }.groupBy { day(it.startMs, zone) }.mapValues { (_, v) -> v.size }
}

/** Which posted notification counts and the hour row it goes to. Only the count is kept. */
object NotificationRule {
    const val KIND = "notifications"

    /** Counts unless it is İz's own, ongoing, a group summary, or an update of a key already counted. */
    fun counts(pkg: String, ownPkg: String, ongoing: Boolean, groupSummary: Boolean, seenKey: Boolean): Boolean =
        pkg != ownPkg && !ongoing && !groupSummary && !seenKey

    /** The start of the UTC hour of [ms]: one `passive_samples` row per hour, `[start, start + 1 h)`, value = count. */
    fun hourStart(ms: Long): Long = ms - Math.floorMod(ms, 3_600_000L)
}

/** Charging rows and corrected passive values (tracking.md section 1, "Pasif verinin elle düzeltilmesi"). */
object PassiveValue {
    const val PLUGGED = "plugged"

    /**
     * A `plugged` row is a point at a poll moment, value 1 (on power) or 0 (on battery), written only when it differs
     * from the last row: the rows are the state changes seen at polls (a change and its undo between two polls is missed).
     */
    fun pluggedChanged(last: Double?, pluggedNow: Boolean): Boolean = last == null || (last >= 0.5) != pluggedNow

    /** The value shown and analysed: the correction if there is one (none when hidden), else the source's. */
    fun effective(source: Double?, override: Double?, hidden: Boolean): Double? = when {
        hidden -> null
        override != null -> override
        else -> source
    }

    /** The kind of a `passive_samples` row that says a source was read (a poll's range) or listened (the listener bound). */
    const val COVERAGE = "coverage"

    /**
     * A day's source value: a day no coverage interval reaches is "yok" (null); a covered day
     * without events is 0. Coverage `[start, end]` reaches a day when it overlaps it (today is covered while it runs).
     */
    fun daily(source: Map<LocalDate, Double>, coverage: List<Pair<Long, Long>>, from: LocalDate, to: LocalDate, zone: ZoneId): Map<LocalDate, Double?> {
        val out = LinkedHashMap<LocalDate, Double?>()
        var d = from
        while (!d.isAfter(to)) {
            val a = d.atStartOfDay(zone).toInstant().toEpochMilli(); val b = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val covered = coverage.any { (s, e) -> s < b && e > a }
            out[d] = source[d] ?: if (covered) 0.0 else null
            d = d.plusDays(1)
        }
        return out
    }

    /** Minutes of local [day] that coverage intervals `[start, end)` reach, overlaps counted once. */
    fun coveredMinutes(coverage: List<Pair<Long, Long>>, day: LocalDate, zone: ZoneId): Double {
        val a = day.atStartOfDay(zone).toInstant().toEpochMilli(); val b = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var total = 0L; var end = a
        for ((s, e) in coverage.map { maxOf(it.first, a) to minOf(it.second, b) }.filter { it.second > it.first }.sortedBy { it.first }) {
            if (e <= end) continue
            total += e - maxOf(s, end); end = e
        }
        return total / 60_000.0
    }

    /** Correctable kinds that have a range; watch_sleep is correctable without one. */
    val RANGES = mapOf(
        "steps" to 0.0..100000.0, "screen_on" to 0.0..1440.0, "notifications" to 0.0..10000.0,
    )
    val KINDS = RANGES.keys + "watch_sleep"

    /** Why [value] cannot correct [kind]; null when it can. */
    fun checkOverride(kind: String, value: Double?): String? {
        if (kind !in KINDS) return "$kind cannot be corrected"
        val r = RANGES[kind] ?: return null
        return if (value == null || value !in r) "$kind must be ${r.start.toLong()}-${r.endInclusive.toLong()}" else null
    }
}
