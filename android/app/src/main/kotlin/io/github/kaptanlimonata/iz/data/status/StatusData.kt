package io.github.kaptanlimonata.iz.data.status

import android.content.Context
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.AwakeDays
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.HealthRules
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.Measures
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.PassiveValue
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.StatusConfig
import io.github.kaptanlimonata.iz.domain.StatusResult
import io.github.kaptanlimonata.iz.domain.StatusRules
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.tracking.AndroidHealthSource
import io.github.kaptanlimonata.iz.tracking.PassiveAccess
import io.github.kaptanlimonata.iz.tracking.SleepServiceLog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Which sources İz may read now (status.md section 6): without one, its measures are "veri yok" and the reason names the
 * permission. [health] holds the granted Health Connect types (empty when Health Connect is missing).
 */
data class StatusAccess(val usage: Boolean, val notifications: Boolean, val health: Set<HealthType>) {
    /** The "veri yok" reason of each measure whose source is not allowed. */
    fun noData(): Map<String, String> = buildMap {
        if (!usage) put("screen_time", "usage_access")
        if (!notifications) put("notifications", "notification_access")
        if (HealthType.STEPS !in health) put("steps", "health_connect")
        if (HealthType.SLEEP !in health) { put("sleep_duration", "health_connect"); put("sleep_latency", "health_connect") }
    }

    companion object {
        val ALL = StatusAccess(true, true, HealthType.entries.toSet())

        suspend fun current(context: Context): StatusAccess {
            val hc = AndroidHealthSource(context)
            val health = runCatching { if (hc.available()) hc.granted() else emptySet() }.getOrDefault(emptySet())
            return StatusAccess(
                PassiveAccess.usageGranted(context),
                PassiveAccess.notificationsGranted(context),
                health,
            )
        }
    }
}

/**
 * The daily values of the 13 measures from the database (status.md section 2's table), for [StatusRules]. Nothing is
 * stored: every call reads the records as they are now (section 7). A missing day is absent from its series, never 0.
 */
class StatusData(private val repo: IzRepository, private val zone: ZoneId = ZoneId.systemDefault()) {

    /** The series of every measure for the days [from]..[to]. */
    suspend fun series(from: LocalDate, to: LocalDate, cfg: StatusConfig): Map<String, Map<LocalDate, Double>> {
        val out = HashMap<String, Map<LocalDate, Double>>()
        out += sleepSeries(from, to, cfg)
        val moods = repo.moodPointsByDay(from, to)
        out["mood_valence"] = moods.mapValues { (_, v) -> v.map { it.valence }.average() }
        out["mood_arousal"] = moods.mapValues { (_, v) -> v.map { it.arousal }.average() }
        out["steps"] = repo.stepsDays(from, to, zone).mapNotNull { d -> d.value?.let { d.date to it } }.toMap()
        out["sport_minutes"] = sport(from, to)
        out["water"] = repo.waterByDay(from, to)
        out["screen_time"] = collected(BuiltinKey.SCREEN, ScreenTime.SCREEN_ON, from, to, cfg)
        out["notifications"] = collected(BuiltinKey.NOTIFICATIONS, NotificationRule.KIND, from, to, cfg)
        return out
    }

    /** The state of [today] (status.md sections 3-5): enough days for every measure's baseline and window. */
    suspend fun status(today: LocalDate, cfg: StatusConfig, access: StatusAccess): StatusResult {
        val longest = Measures.ALL.maxOf { cfg.window(it.key) }
        val from = today.minusDays(cfg.baselineDays.toLong() + longest + 1)
        return StatusRules.evaluate(series(from, today, cfg), today, cfg, access.noData())
    }

    /**
     * Sleep measures on the awake day (the wake-up's calendar day). Sleep duration, wake and bed time take main sleeps
     * only (recovery sleeps out); latency and night motion take the night's longest main or
     * recovery sleep. Naps and flagged sleeps never enter.
     */
    private suspend fun sleepSeries(from: LocalDate, to: LocalDate, cfg: StatusConfig): Map<String, Map<LocalDate, Double>> {
        val classified = SleepStats.classify(repo.allSleeps(), repo.config.sleepRules)
            .filter { (it.kind == SleepKind.MAIN || it.kind == SleepKind.RECOVERY) && AwakeDays.dateOf(it.sleep) in from..to }
        val watch = repo.watchSleeps()
        if (classified.isEmpty()) return emptyMap()
        val motion = repo.sleepSamples(setOf(SleepServiceLog.MOTION, SleepServiceLog.STEPS, SleepServiceLog.SOURCES))

        val duration = HashMap<LocalDate, Double>(); val wake = HashMap<LocalDate, Double>(); val bed = HashMap<LocalDate, Double>()
        val latency = HashMap<LocalDate, Double>(); val night = HashMap<LocalDate, Double>()
        for ((day, list) in classified.groupBy { AwakeDays.dateOf(it.sleep) }) {
            val main = list.filter { it.kind == SleepKind.MAIN }.map { it.sleep }
            main.maxByOrNull { it.durationMinutes!! }?.let { s ->
                wake[day] = (s.wakeAt!!.hour * 60 + s.wakeAt.minute).toDouble()
                bed[day] = Math.floorMod(s.bedAt!!.hour * 60 + s.bedAt.minute - 720, 1440).toDouble()
            }
            val watched = main.mapNotNull { HealthRules.sleepOf(it.bedAt!!.toEpochMinutes(), it.wakeAt!!.toEpochMinutes(), watch, zone) }
            if (watched.isNotEmpty()) duration[day] = watched.sum()
            val s = list.maxBy { it.sleep.durationMinutes!! }.sleep
            HealthRules.latency(s.bedAt!!.toEpochMinutes(), s.wakeAt!!.toEpochMinutes(), watch, zone, repo.config.maxLatencyMinutes)?.let { latency[day] = it.toDouble() }
            nightMotion(s, motion)?.let { night[day] = it }
        }
        return mapOf("sleep_duration" to duration, "waketime" to wake, "bedtime" to bed, "sleep_latency" to latency, "night_motion" to night)
    }

    /**
     * (motion + night step rows) per hour asleep in bed; null when no source was listened to in the session
     * (tracking.md section 5). Samples up to a minute outside the session count.
     */
    internal fun nightMotion(s: Sleep, samples: List<PassiveSample>): Double? {
        val a = ms(s.bedAt!!) - 60_000; val b = ms(s.wakeAt!!) + 60_000
        val inside = samples.filter { it.startUtc in a..b }
        if (inside.none { it.kind == SleepServiceLog.SOURCES }) return null
        val events = inside.count { it.kind == SleepServiceLog.MOTION || it.kind == SleepServiceLog.STEPS }
        return events / (s.durationMinutes!! / 60.0)
    }

    /** A screen or notification series: only days whose coverage reaches minCoverageHours; a correction counts as its day. */
    private suspend fun collected(field: String, kind: String, from: LocalDate, to: LocalDate, cfg: StatusConfig): Map<LocalDate, Double> {
        val t = repo.allTrackers().firstOrNull { it.builtinKey == field }
        val coverage = t?.let { repo.getPassiveSamples(it.id) }.orEmpty().filter { it.kind == PassiveValue.COVERAGE }.map { it.startUtc to it.endUtc }
        return repo.passiveDays(kind, from, to, zone).mapNotNull { d ->
            val v = d.value ?: return@mapNotNull null
            if (d.addedBy == null && !StatusRules.fullDay(PassiveValue.coveredMinutes(coverage, d.date, zone), cfg)) null else d.date to v
        }.toMap()
    }

    /** Sport minutes per calendar day from the day the field was made; a day without a session is 0 (no field, no days before it). */
    private suspend fun sport(from: LocalDate, to: LocalDate): Map<LocalDate, Double> {
        val (t, sessions) = repo.closedSessions(BuiltinKey.SPORT) ?: return emptyMap()
        val made = Instant.ofEpochMilli(t.createdAt).atZone(zone).toLocalDate()
        val start = maxOf(from, made)
        val out = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.associateWith { 0.0 }.toMutableMap()
        for ((a, b) in sessions) {
            val day = a.toLocalDateTimeFromMinutes().toLocalDate()
            if (day in out) out[day] = out[day]!! + (b - a)
        }
        return out
    }

    private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()
}
