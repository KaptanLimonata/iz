package io.github.kaptanlimonata.iz.data.repo

import androidx.room.withTransaction
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_SYSTEM
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.PassiveOverride
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.db.SOURCE_HEALTH_CONNECT
import io.github.kaptanlimonata.iz.data.db.Session
import io.github.kaptanlimonata.iz.data.db.SourceCursor
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository.Companion.HEALTH_CURSOR
import io.github.kaptanlimonata.iz.data.repo.IzRepository.Companion.STAGE_KIND
import io.github.kaptanlimonata.iz.data.repo.IzRepository.Companion.STEPS_KIND
import io.github.kaptanlimonata.iz.data.repo.IzRepository.Companion.USAGE_CURSOR
import io.github.kaptanlimonata.iz.data.repo.IzRepository.PassiveDay
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.Builtins
import io.github.kaptanlimonata.iz.domain.HealthRules
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.PassiveValue
import io.github.kaptanlimonata.iz.domain.ScreenPoll
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.domain.SleepStage
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.domain.toEpochDayInt
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Collected values: screen time, unlocks, notifications and charging (the app's own collectors) and Health Connect's
 * steps and watch sleep. [IzRepository] exposes these; see its KDoc for the rules.
 */
internal class PassiveRecords(
    private val db: IzDatabase,
    private val config: TrackingConfig,
    private val ensurePassiveTrackers: suspend () -> Unit,
) {
    /** Serialises the collectors' writes: a poll, a plug change and a notification may arrive at once. */
    private val lock = Mutex()

    private suspend fun trackerOf(key: String): Tracker? = db.trackerDao().getAll().firstOrNull { it.builtinKey == key }

    private fun trackerKeyOf(kind: String) = when (kind) {
        ScreenTime.SCREEN_ON, ScreenTime.UNLOCK -> BuiltinKey.SCREEN
        STEPS_KIND -> BuiltinKey.STEPS
        NotificationRule.KIND -> BuiltinKey.NOTIFICATIONS
        PassiveValue.PLUGGED -> BuiltinKey.CHARGING
        else -> null
    }

    private suspend fun healthTracker(t: HealthType) = trackerOf(when (t) {
        HealthType.STEPS -> BuiltinKey.STEPS
        HealthType.SLEEP -> BuiltinKey.WATCH_SLEEP
    })

    /** Zone offset at [ms] in minutes. */
    private fun offset(ms: Long, zone: ZoneId) = zone.rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds / 60

    private fun coverageRow(trackerId: Long, fromMs: Long, toMs: Long, offsetMin: Int) =
        PassiveSample(trackerId = trackerId, startUtc = fromMs, endUtc = toMs, zoneOffsetMin = offsetMin, kind = PassiveValue.COVERAGE)

    // ---------- screen, notifications, charging ----------

    suspend fun usageCursor(): Pair<Long?, Long?> = db.cursorDao().get(USAGE_CURSOR).let { it?.lastReadUtc to it?.token?.toLongOrNull() }

    suspend fun storeScreenPoll(fromMs: Long, toMs: Long, poll: ScreenPoll, zone: ZoneId) = lock.withLock {
        val t = trackerOf(BuiltinKey.SCREEN) ?: return@withLock
        db.withTransaction {
            db.passiveDao().deleteRange(t.id, listOf(ScreenTime.SCREEN_ON, ScreenTime.UNLOCK, PassiveValue.COVERAGE), fromMs, toMs)
            db.passiveDao().insertAll(poll.samples.map {
                PassiveSample(trackerId = t.id, startUtc = it.startMs, endUtc = it.endMs, zoneOffsetMin = offset(it.startMs, zone), value = it.value, kind = it.kind)
            } + coverageRow(t.id, fromMs, toMs, offset(fromMs, zone)))
            db.cursorDao().put(SourceCursor(USAGE_CURSOR, toMs, poll.onSince?.toString()))
        }
    }

    suspend fun recordPlugged(atMs: Long, plugged: Boolean, zone: ZoneId) = lock.withLock {
        val t = trackerOf(BuiltinKey.CHARGING) ?: return@withLock
        if (PassiveValue.pluggedChanged(db.passiveDao().latest(t.id, PassiveValue.PLUGGED)?.value, plugged))
            db.passiveDao().insert(PassiveSample(trackerId = t.id, startUtc = atMs, endUtc = atMs, zoneOffsetMin = offset(atMs, zone),
                value = if (plugged) 1.0 else 0.0, kind = PassiveValue.PLUGGED))
    }

    suspend fun listenerBound(atMs: Long) = lock.withLock {
        ensurePassiveTrackers()
        val t = trackerOf(BuiltinKey.NOTIFICATIONS) ?: return@withLock
        db.passiveDao().insert(coverageRow(t.id, atMs, atMs, offset(atMs, ZoneId.systemDefault())))
    }

    suspend fun extendListenerCoverage(atMs: Long) = lock.withLock { extendCoverage(atMs) }

    private suspend fun extendCoverage(atMs: Long) {
        val t = trackerOf(BuiltinKey.NOTIFICATIONS) ?: return
        val c = db.passiveDao().latest(t.id, PassiveValue.COVERAGE) ?: return
        if (atMs > c.endUtc) db.passiveDao().update(c.copy(endUtc = atMs))
    }

    suspend fun countNotification(atMs: Long) = lock.withLock {
        ensurePassiveTrackers()
        val t = trackerOf(BuiltinKey.NOTIFICATIONS) ?: return@withLock
        val h = NotificationRule.hourStart(atMs)
        db.withTransaction {
            val row = db.passiveDao().at(t.id, NotificationRule.KIND, h)
            if (row == null) db.passiveDao().insert(PassiveSample(trackerId = t.id, startUtc = h, endUtc = h + MS_PER_HOUR,
                zoneOffsetMin = offset(h, ZoneId.systemDefault()), value = 1.0, kind = NotificationRule.KIND))
            else db.passiveDao().update(row.copy(value = (row.value ?: 0.0) + 1))
            extendCoverage(atMs)
        }
    }

    suspend fun passiveDays(kind: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<PassiveDay> {
        if (kind == STEPS_KIND) return stepsDays(from, to, zone)
        val t = trackerKeyOf(kind)?.let { trackerOf(it) }
        val rows = t?.let { db.passiveDao().getAll(it.id) } ?: emptyList()
        val source = rows.filter { it.kind == kind }.groupBy { Instant.ofEpochMilli(it.startUtc).atZone(zone).toLocalDate() }
            .mapValues { (_, v) -> v.sumOf { it.value ?: 0.0 } }
        val coverage = rows.filter { it.kind == PassiveValue.COVERAGE }.map { it.startUtc to it.endUtc }
        val overrides = dailyOverrides(t, kind)
        return PassiveValue.daily(source, coverage, from, to, zone).map { (d, v) -> withOverride(d, v, overrides) }
    }

    /** The tracker's corrections of daily totals of [kind], by epoch day. */
    private suspend fun dailyOverrides(t: Tracker?, kind: String): Map<Int?, PassiveOverride> =
        t?.let { db.passiveOverrideDao().getAll(it.id) }.orEmpty().filter { it.kind == kind && it.externalId == null }.associateBy { it.epochDay }

    private fun withOverride(d: LocalDate, source: Double?, overrides: Map<Int?, PassiveOverride>): PassiveDay {
        val o = overrides[d.toEpochDayInt()]
        return PassiveDay(d, source, PassiveValue.effective(source, o?.value, o?.hidden == true), o?.addedBy)
    }

    suspend fun setPassiveOverride(kind: String, day: LocalDate, value: Double?, addedBy: String): String? {
        PassiveValue.checkOverride(kind, value)?.let { return it }
        val t = trackerKeyOf(kind)?.let { trackerOf(it) } ?: return "$kind has no field yet"
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t.id, kind = kind, epochDay = day.toEpochDayInt(), value = value, addedBy = addedBy))
        return null
    }

    suspend fun revertPassiveOverride(kind: String, day: LocalDate) {
        val t = trackerKeyOf(kind)?.let { trackerOf(it) } ?: return
        db.passiveOverrideDao().forTarget(t.id, kind, day.toEpochDayInt(), null)?.let { db.passiveOverrideDao().delete(it) }
    }

    // ---------- Health Connect: steps and the watch's sleep ----------

    /**
     * The token is stored as `<TYPE,TYPE>|<token>`. A type name İz no longer reads (an earlier version's `HEART_RATE`)
     * makes the type set null, so the caller takes a new token instead of replaying that type's changes.
     */
    suspend fun healthCursor(): Triple<Set<HealthType>?, String?, Long?> {
        val c = db.cursorDao().get(HEALTH_CURSOR) ?: return Triple(null, null, null)
        val parts = c.token?.split('|', limit = 2)
        val names = parts?.getOrNull(0)?.split(',')?.filter { it.isNotEmpty() }
        val types = names?.map { n -> HealthType.entries.firstOrNull { it.name == n } }?.takeIf { null !in it }?.filterNotNull()?.toSet()
        return Triple(types, parts?.getOrNull(1), c.lastReadUtc)
    }

    suspend fun storeHealthCursor(types: Set<HealthType>, token: String, nowMs: Long, coverFrom: Long) = db.withTransaction {
        db.cursorDao().put(SourceCursor(HEALTH_CURSOR, nowMs, types.map { it.name }.sorted().joinToString(",") + "|" + token))
        for (t in types) healthTracker(t)?.let { tr ->
            db.passiveDao().insert(coverageRow(tr.id, coverFrom, nowMs, offset(nowMs, ZoneId.systemDefault())))
        }
    }

    /** Deletes one Health Connect record's rows; a retired field's rows are never touched ([Builtins.RETIRED]). */
    private suspend fun deleteRecord(id: String) = db.passiveDao().deleteRecord(id, Builtins.RETIRED.toList())

    private suspend fun writeSteps(t: Tracker, r: StepRecord) {
        deleteRecord(r.id)
        db.passiveDao().insert(PassiveSample(trackerId = t.id, startUtc = r.startMs, endUtc = r.endMs, zoneOffsetMin = offset(r.startMs, ZoneId.systemDefault()),
            value = r.count.toDouble(), kind = STEPS_KIND, externalId = "${(r.device?.name ?: "UNKNOWN").lowercase()}:${r.id}"))
    }

    private suspend fun writeSleep(t: Tracker, w: WatchSleep) {
        val zone = ZoneId.systemDefault()
        deleteRecord(w.id)
        val row = Session(trackerId = t.id, startAt = HealthRules.localMinutes(w.startMs, w.offsetSeconds, zone), endAt = HealthRules.localMinutes(w.endMs, w.offsetSeconds, zone),
            source = SOURCE_HEALTH_CONNECT, externalId = w.id, addedBy = ADDED_BY_SYSTEM)
        val old = db.sessionDao().byExternal(SOURCE_HEALTH_CONNECT, w.id)
        // the user's note on a watch sleep survives a re-read of the record
        if (old == null) db.sessionDao().insert(row) else db.sessionDao().update(row.copy(id = old.id, note = old.note))
        db.passiveDao().insertAll(w.stages.map {
            PassiveSample(trackerId = t.id, startUtc = it.startMs, endUtc = it.endMs, zoneOffsetMin = offset(it.startMs, zone), value = it.type.toDouble(), kind = STAGE_KIND, externalId = w.id)
        })
    }

    suspend fun storeHealth(steps: List<StepRecord>, sleeps: List<WatchSleep>, deleted: List<String>) = db.withTransaction {
        healthTracker(HealthType.STEPS)?.let { t -> steps.forEach { writeSteps(t, it) } }
        healthTracker(HealthType.SLEEP)?.let { t -> sleeps.forEach { writeSleep(t, it) } }
        for (id in deleted) { deleteRecord(id); db.sessionDao().deleteExternal(SOURCE_HEALTH_CONNECT, id) }
    }

    suspend fun replaceHealthWindow(fromMs: Long, toMs: Long, steps: List<StepRecord>?, sleeps: List<WatchSleep>?) = db.withTransaction {
        val zone = ZoneId.systemDefault()
        steps?.let { list ->
            healthTracker(HealthType.STEPS)?.let { t ->
                db.passiveDao().deleteRange(t.id, listOf(STEPS_KIND), fromMs, toMs)
                list.forEach { writeSteps(t, it) }
            }
        }
        sleeps?.let { list ->
            healthTracker(HealthType.SLEEP)?.let { t ->
                db.passiveDao().deleteRange(t.id, listOf(STAGE_KIND), fromMs, toMs)
                db.sessionDao().deleteRange(t.id, HealthRules.localMinutes(fromMs, null, zone), HealthRules.localMinutes(toMs, null, zone) + 1)
                list.forEach { writeSleep(t, it) }
            }
        }
    }

    suspend fun stepsDays(from: LocalDate, to: LocalDate, zone: ZoneId): List<PassiveDay> {
        val t = healthTracker(HealthType.STEPS)
        val rows = t?.let { db.passiveDao().getAll(it.id) }.orEmpty().filter { it.kind == STEPS_KIND }
        val byDay = HealthRules.stepsByDay(rows.map { r ->
            val (dev, id) = r.externalId!!.split(':', limit = 2)
            StepRecord(id, r.startUtc, r.endUtc, (r.value ?: 0.0).toLong(), StepDevice.entries.firstOrNull { it.name.lowercase() == dev })
        }, zone)
        val overrides = dailyOverrides(t, BuiltinKey.STEPS)
        return generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { d -> withOverride(d, byDay[d], overrides) }.toList()
    }

    suspend fun watchSleeps(): List<WatchSleep> {
        val t = healthTracker(HealthType.SLEEP) ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val overrides = db.passiveOverrideDao().getAll(t.id).filter { it.kind == BuiltinKey.WATCH_SLEEP && it.externalId != null }.associateBy { it.externalId }
        fun ms(min: Long) = LocalDateTime.of(1970, 1, 1, 0, 0).plusMinutes(min).atZone(zone).toInstant().toEpochMilli()
        // one read of the stage rows for every record: a query per record is too slow for a year of nights
        val stagesOf = db.passiveDao().getAll(t.id).filter { it.kind == STAGE_KIND && it.externalId != null }.groupBy { it.externalId!! }
        return db.sessionDao().getAll(t.id).filter { it.source == SOURCE_HEALTH_CONNECT && it.startAt != null && it.endAt != null }.mapNotNull { s ->
            val o = overrides[s.externalId]
            if (o?.hidden == true) return@mapNotNull null
            // corrected times make the watch's stages meaningless for the record
            val stages = if (o?.startAt != null) emptyList() else stagesOf[s.externalId].orEmpty().map { SleepStage(it.startUtc, it.endUtc, (it.value ?: 0.0).toInt()) }
            WatchSleep(s.externalId!!, ms(o?.startAt ?: s.startAt!!), ms(o?.endAt ?: s.endAt!!), stages)
        }
    }

    suspend fun setWatchSleepOverride(recordId: String, startAt: Long?, endAt: Long?, hidden: Boolean, addedBy: String): String? {
        if (!hidden && (startAt == null || endAt == null || startAt >= endAt || endAt - startAt > config.sessionLimits(BuiltinKey.SLEEP).openLimitMinutes))
            return "watch_sleep needs start before end within the sleep limit"
        val t = healthTracker(HealthType.SLEEP) ?: return "watch_sleep has no field yet"
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t.id, kind = BuiltinKey.WATCH_SLEEP, externalId = recordId,
            startAt = startAt, endAt = endAt, hidden = hidden, addedBy = addedBy))
        return null
    }

    suspend fun revertRecordOverride(kind: String, externalId: String) {
        val t = healthTracker(HealthType.SLEEP) ?: return
        db.passiveOverrideDao().forTarget(t.id, kind, null, externalId)?.let { db.passiveOverrideDao().delete(it) }
    }

    private companion object {
        const val MS_PER_HOUR = 3_600_000L
    }
}
