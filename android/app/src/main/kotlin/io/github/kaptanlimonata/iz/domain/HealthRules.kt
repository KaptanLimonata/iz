package io.github.kaptanlimonata.iz.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** The device a step record came from (Health Connect's `metadata.device.type`); null when the record does not say. */
enum class StepDevice { WATCH, PHONE, OTHER }

/** A Health Connect steps record: `[startMs, endMs)`, [count] steps. */
data class StepRecord(val id: String, val startMs: Long, val endMs: Long, val count: Long, val device: StepDevice?)

/** A stage of the watch's sleep; [type] is Health Connect's `SleepSessionRecord.STAGE_TYPE_*` value. */
data class SleepStage(val startMs: Long, val endMs: Long, val type: Int) {
    companion object {
        const val UNKNOWN = 0; const val AWAKE = 1; const val SLEEPING = 2; const val OUT_OF_BED = 3
        const val LIGHT = 4; const val DEEP = 5; const val REM = 6; const val AWAKE_IN_BED = 7
        /** Stages that are sleep; awake, awake in bed, out of bed and unknown are not. */
        val ASLEEP = setOf(SLEEPING, LIGHT, DEEP, REM)
    }
}

/** A Health Connect sleep session record (the watch's sleep, written by the watch's companion app); [offsetSeconds] its own zone offset. */
data class WatchSleep(val id: String, val startMs: Long, val endMs: Long, val stages: List<SleepStage>, val offsetSeconds: Int? = null)

/** The Health Connect types İz reads (no oxygen, no exercise; no heart rate). */
enum class HealthType { STEPS, SLEEP }

/** Steps and the watch's sleep (tracking.md section 1). */
object HealthRules {
    private val PRIORITY = mapOf(StepDevice.WATCH to 0, StepDevice.PHONE to 1, StepDevice.OTHER to 2)

    /**
     * Daily steps, each moment counted once (tracking.md section 1, "Adım"): records are taken watch first, then phone,
     * then other or unknown (ties: earlier start, then id); a record adds the steps of the time no earlier-taken record
     * covers, by its share of time; the same id counts once. A record across local midnight is split by its share of
     * time. A day without records is absent (status.md: missing, not 0).
     */
    fun stepsByDay(records: List<StepRecord>, zone: ZoneId): Map<LocalDate, Double> {
        val ordered = records.distinctBy { it.id }.filter { it.endMs > it.startMs && it.count >= 0 }
            .sortedWith(compareBy<StepRecord>({ PRIORITY[it.device] ?: 3 }, { it.startMs }, { it.id }))
        val taken = Taken()
        val out = sortedMapOf<LocalDate, Double>()
        for (r in ordered) {
            val perMs = r.count.toDouble() / (r.endMs - r.startMs)
            for ((a, b) in taken.uncovered(r.startMs, r.endMs)) {
                for ((d, part) in splitByDay(a, b, zone)) out[d] = (out[d] ?: 0.0) + part * perMs
            }
            taken.add(r.startMs, r.endMs)
        }
        return out
    }

    /** Accepted time as disjoint, merged `[start, end)` ranges by start (ms), so a record looks only at the ranges it meets. */
    private class Taken {
        private val ranges = java.util.TreeMap<Long, Long>()

        /** The parts of `[a, b)` no accepted range covers. */
        fun uncovered(a: Long, b: Long): List<Pair<Long, Long>> {
            val out = ArrayList<Pair<Long, Long>>()
            var s = a
            for ((ts, te) in ranges.subMap(ranges.floorKey(a) ?: a, true, b, false)) {
                if (te <= s) continue
                if (ts > s) out += s to ts
                s = te
                if (s >= b) break
            }
            if (s < b) out += s to b
            return out
        }

        fun add(a: Long, b: Long) {
            var s = a; var e = b
            ranges.floorEntry(a)?.let { if (it.value >= a) { s = it.key; e = maxOf(e, it.value); ranges.remove(it.key) } }
            while (true) {
                val next = ranges.ceilingEntry(s) ?: break
                if (next.key > e) break
                e = maxOf(e, next.value); ranges.remove(next.key)
            }
            ranges[s] = e
        }
    }

    /** `[a, b)` cut at local midnights: (day, milliseconds in it). */
    private fun splitByDay(a: Long, b: Long, zone: ZoneId): List<Pair<LocalDate, Long>> {
        val out = ArrayList<Pair<LocalDate, Long>>()
        var s = a
        while (s < b) {
            val d = Instant.ofEpochMilli(s).atZone(zone).toLocalDate()
            val e = minOf(b, d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            out += d to (e - s); s = e
        }
        return out
    }

    private fun asleep(s: WatchSleep) = s.stages.filter { it.type in SleepStage.ASLEEP }.sortedBy { it.startMs }

    /** A record's sleeping time: its sleeping stages; without stages the whole record. */
    private fun asleepIntervals(s: WatchSleep): List<Pair<Long, Long>> =
        if (s.stages.isEmpty()) listOf(s.startMs to s.endMs) else asleep(s).map { it.startMs to it.endMs }

    /** Sleep duration: the sleeping stages' total; without stages the whole record. Minutes. */
    fun sleepMinutes(s: WatchSleep): Double = sleepMinutes(listOf(s))

    /** Sleep duration of several records, each minute once (overlapping records, as steps, are not added twice). */
    fun sleepMinutes(records: List<WatchSleep>): Double {
        var total = 0L; var end = Long.MIN_VALUE
        for ((a, b) in records.flatMap { asleepIntervals(it) }.sortedBy { it.first }) {
            val s = maxOf(a, end)
            if (b > s) { total += b - s; end = b }
        }
        return total / 60_000.0
    }

    /** Falling asleep: the first sleeping stage's start; without stages the record's start. */
    fun fellAsleep(s: WatchSleep): Long = if (s.stages.isEmpty()) s.startMs else asleep(s).firstOrNull()?.startMs ?: s.startMs

    /** Waking: the last sleeping stage's end; without stages the record's end. */
    fun wokeUp(s: WatchSleep): Long = if (s.stages.isEmpty()) s.endMs else asleep(s).lastOrNull()?.endMs ?: s.endMs

    private fun minutes(ms: Long, zone: ZoneId) = localMinutes(ms, null, zone)

    /** The watch's sleep of a manual sleep `[bedMin, wakeMin]` (naive local minutes): records overlapping it; null = "saat verisi yok". */
    fun sleepOf(bedMin: Long, wakeMin: Long, records: List<WatchSleep>, zone: ZoneId): Double? =
        records.filter { minutes(it.startMs, zone) < wakeMin && minutes(it.endMs, zone) > bedMin }.takeIf { it.isNotEmpty() }?.let { sleepMinutes(it) }

    /**
     * Sleep latency (tracking.md section 1, "Uykuya dalma süresi"): b the manual bedtime, s the watch's falling asleep
     * (of the earliest record overlapping the session); L = s − b when s is within the session and 0 ≤ L ≤ [maxMinutes].
     */
    fun latency(bedMin: Long, wakeMin: Long, records: List<WatchSleep>, zone: ZoneId, maxMinutes: Int): Long? {
        val r = records.filter { minutes(it.startMs, zone) < wakeMin && minutes(it.endMs, zone) > bedMin }.minByOrNull { it.startMs } ?: return null
        val s = minutes(fellAsleep(r), zone)
        if (s < bedMin || s > wakeMin) return null
        return (s - bedMin).takeIf { it in 0..maxMinutes.toLong() }
    }

    /** An instant as naive local epoch minutes (the time base of manual records): with the record's own offset, else the zone's. */
    fun localMinutes(ms: Long, offsetSeconds: Int?, zone: ZoneId): Long {
        val offset = offsetSeconds?.let { ZoneOffset.ofTotalSeconds(it) } ?: zone.rules.getOffset(Instant.ofEpochMilli(ms))
        return Math.floorDiv(ms / 1000 + offset.totalSeconds, 60L)
    }
}
