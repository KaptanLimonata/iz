package io.github.kaptanlimonata.iz.data.relations

import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.data.status.StatusData
import io.github.kaptanlimonata.iz.domain.AwakeDays
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.HealthRules
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.MorningDay
import io.github.kaptanlimonata.iz.domain.MorningResult
import io.github.kaptanlimonata.iz.domain.NightState
import io.github.kaptanlimonata.iz.domain.PassiveValue
import io.github.kaptanlimonata.iz.domain.PlaceDayInput
import io.github.kaptanlimonata.iz.domain.PlacesResult
import io.github.kaptanlimonata.iz.domain.Relations
import io.github.kaptanlimonata.iz.domain.RhythmNight
import io.github.kaptanlimonata.iz.domain.RhythmResult
import io.github.kaptanlimonata.iz.domain.ScreenNight
import io.github.kaptanlimonata.iz.domain.ScreenResult
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.tracking.SleepServiceLog
import java.time.LocalDate
import java.time.ZoneId

/**
 * The four relations over a date range (architecture/tracking.md section 8) from the records as they are now; nothing
 * is stored. Every awake day of the range gets the merged night that opens it (its wake-up's day; [AwakeDays]),
 * marked recovery or missing (sabahladın); the watch's sleep and latency come from the watch's records;
 * the day's mood from the rhythm's placement; steps and stays per calendar day; the screen from the screen
 * field's on intervals and coverage. The screen and the bridge use this same computation.
 */
class RelationsData(private val repo: IzRepository, private val zone: ZoneId = ZoneId.systemDefault()) {
    data class Result(
        val from: LocalDate, val to: LocalDate, val access: StatusAccess,
        val morning: MorningResult, val rhythm: RhythmResult, val places: PlacesResult, val screen: ScreenResult,
    )

    private class Night(val date: LocalDate, val state: NightState, val sleep: Sleep?, val sleepMinutes: Double?, val latency: Long?)

    private fun localMinutes(utc: Long, offsetMin: Int) = (utc + offsetMin * 60_000L) / 60_000L

    suspend fun compute(from: LocalDate, to: LocalDate, access: StatusAccess): Result {
        val cfg = repo.config
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()

        // nights: the merged night that opens each awake day
        val sleeps = repo.allSleeps()
        val awake = AwakeDays(sleeps, cfg.sleepRules, cfg.rhythm.wakeWindowHours)
        val opening = SleepStats.classify(sleeps, cfg.sleepRules).filter { it.kind == SleepKind.MAIN || it.kind == SleepKind.RECOVERY }
        val watch = repo.watchSleeps()
        val nights = days.map { d ->
            val span = awake.day(d)
            val c = span?.let { s -> opening.firstOrNull { it.sleep.wakeAt == s.from } }
            if (c == null) return@map Night(d, NightState.SABAHLAMA, null, null, null)
            val s = c.sleep
            val bed = s.bedAt!!.toEpochMinutes(); val wake = s.wakeAt!!.toEpochMinutes()
            Night(d, if (c.kind == SleepKind.RECOVERY) NightState.RECOVERY else NightState.NIGHT, s,
                HealthRules.sleepOf(bed, wake, watch, zone), HealthRules.latency(bed, wake, watch, zone, cfg.maxLatencyMinutes))
        }

        // the day's mood, placed as the rhythm screen places it
        val moodField = repo.allTrackers().firstOrNull { it.builtinKey == BuiltinKey.MOOD }
        val points = moodField?.let { f -> repo.getMoods(f.id).associate { it.id to it.point } }.orEmpty()
        val rhythm = moodField?.let { repo.moodRhythmDays(it.id, from, to) }.orEmpty().associateBy { it.date }
        fun first(d: LocalDate): MoodPoint? = rhythm[d]?.let { r -> (r.positions.filterNotNull() + r.extras).minByOrNull { it.at }?.let { points[it.id] } }
        fun positions(d: LocalDate): List<MoodPoint?> = rhythm[d]?.positions?.map { ref -> ref?.let { points[it.id] } } ?: List(cfg.rhythm.count) { null }

        val motion = repo.sleepSamples(setOf(SleepServiceLog.MOTION, SleepServiceLog.STEPS, SleepServiceLog.SOURCES))
        val status = StatusData(repo, zone)

        val morning = Relations.morning(nights.map { n -> MorningDay(n.date, n.state, n.sleep?.bedAt?.toEpochMinutes(), n.latency, n.sleepMinutes, first(n.date)) }, cfg.relations)
        val rhythmResult = Relations.rhythm(nights.map { n ->
            RhythmNight(n.date, n.state, n.sleepMinutes, n.latency, n.sleep?.let { status.nightMotion(it, motion) }, positions(n.date))
        }, cfg.relations)

        // steps and places per calendar day
        val steps = repo.stepsDays(from, to, zone).associate { it.date to it.value }
        val stays = repo.placeDays(from, to)
        val places = Relations.places(days.map { PlaceDayInput(it, steps[it], stays[it]) }, cfg.relations)

        // the screen: the source's on intervals and coverage (the user's daily corrections are totals and do not apply)
        val screenField = repo.allTrackers().firstOrNull { it.builtinKey == BuiltinKey.SCREEN }
        val screenRows = if (!access.usage || screenField == null) null else repo.getPassiveSamples(screenField.id)
        val on = screenRows?.filter { it.kind == ScreenTime.SCREEN_ON }?.map { localMinutes(it.startUtc, it.zoneOffsetMin)..localMinutes(it.endUtc, it.zoneOffsetMin) }
        val coverage = screenRows?.filter { it.kind == PassiveValue.COVERAGE }?.map { localMinutes(it.startUtc, it.zoneOffsetMin)..localMinutes(it.endUtc, it.zoneOffsetMin) }
        val screen = Relations.screen(nights.map { n -> ScreenNight(n.date, n.state, n.sleep?.bedAt?.toEpochMinutes(), n.latency, on, coverage) }, cfg.relations)

        return Result(from, to, access, morning, rhythmResult, places, screen)
    }
}
