package io.github.kaptanlimonata.iz.data.repo

import androidx.room.withTransaction
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.backup.BackupFile
import io.github.kaptanlimonata.iz.data.backup.Csv
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_USER
import io.github.kaptanlimonata.iz.data.db.DayEntry
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.LocationDay
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.data.db.MoodEntry
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.db.PlaceStay
import io.github.kaptanlimonata.iz.data.db.Profile
import io.github.kaptanlimonata.iz.data.db.Session
import io.github.kaptanlimonata.iz.data.db.SourceCursor
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.db.UserFood
import io.github.kaptanlimonata.iz.data.importer.LocationTextParser
import io.github.kaptanlimonata.iz.data.importer.SleepTextParser
import io.github.kaptanlimonata.iz.domain.AwakeDays
import io.github.kaptanlimonata.iz.domain.BuiltinField
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.Builtins
import io.github.kaptanlimonata.iz.domain.DayValue
import io.github.kaptanlimonata.iz.domain.Districts
import io.github.kaptanlimonata.iz.domain.EndAction
import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.HealthRules
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.LocDay
import io.github.kaptanlimonata.iz.domain.MoodPalette
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.MoodRecord
import io.github.kaptanlimonata.iz.domain.MoodRef
import io.github.kaptanlimonata.iz.domain.MoodRhythm
import io.github.kaptanlimonata.iz.domain.MoodSlot
import io.github.kaptanlimonata.iz.domain.Palette
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.ProfileRules
import io.github.kaptanlimonata.iz.domain.RhythmDay
import io.github.kaptanlimonata.iz.domain.ScreenPoll
import io.github.kaptanlimonata.iz.domain.SessionExclusivity
import io.github.kaptanlimonata.iz.domain.SessionLimits
import io.github.kaptanlimonata.iz.domain.SessionRules
import io.github.kaptanlimonata.iz.domain.SessionState
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.domain.StayDay
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.TrackerIcon
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.domain.minutesBetween
import io.github.kaptanlimonata.iz.domain.packList
import io.github.kaptanlimonata.iz.domain.toEpochDayInt
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.domain.toLocalDateFromEpochDay
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.domain.unpackList
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * Single entry point to the stored data for the UI, the collectors and the bridge: trackers and their records, the
 * text importers, backups. Foods and meal items live in [FoodRecords], collected values in [PassiveRecords], place
 * stays in [PlaceRecords]; this class is their one public face.
 */
class IzRepository(private val db: IzDatabase, val config: TrackingConfig, val catalog: FoodCatalog = FoodCatalog.EMPTY) {
    private val foodRecords = FoodRecords(db, config, catalog)
    private val passiveRecords = PassiveRecords(db, config, ensurePassiveTrackers = { ensurePassiveTrackers() })
    private val placeRecords = PlaceRecords(db, config, locationTrackerId = { locationTracker().id })

    // ---------- change listeners ----------

    /**
     * Run after any change that can move the last wake-up: a sleep session added, edited, deleted, started or ended,
     * a diary import, a restore, records or trackers deleted.
     */
    private val sleepListeners = CopyOnWriteArrayList<suspend () -> Unit>()
    private val sessionListeners = CopyOnWriteArrayList<suspend () -> Unit>()

    /** Registers a listener for those changes (the mood reminder, the sleep card service). */
    fun addSleepChangeListener(listener: suspend () -> Unit) { sleepListeners += listener }

    /** Registers a listener for any session start, end or edit (the session cards). */
    fun addSessionChangeListener(listener: suspend () -> Unit) { sessionListeners += listener }

    private suspend fun sleepChanged() { for (l in sleepListeners) l() }

    /** A change that can touch any session (records or trackers deleted, a restore): sleep and session listeners run. */
    private suspend fun everythingChanged() { sleepChanged(); for (l in sessionListeners) l() }

    private suspend fun sessionsChanged(trackers: Collection<Tracker>) {
        if (trackers.any { it.type == TrackerType.SLEEP }) sleepChanged()
        for (l in sessionListeners) l()
    }

    /** The bridge changed sessions of these trackers: the same listeners run as for a change made in the app. */
    suspend fun changedByBridge(trackerIds: Collection<Long>) = sessionsChanged(trackerIds.mapNotNull { db.trackerDao().get(it) })

    // ---------- trackers ----------

    fun observeTrackers(): Flow<List<Tracker>> = db.trackerDao().observeActive()
    fun observeTracker(id: Long): Flow<Tracker?> = db.trackerDao().observe(id)
    suspend fun getTracker(id: Long): Tracker? = db.trackerDao().get(id)
    suspend fun allTrackers(): List<Tracker> = db.trackerDao().getAll()

    suspend fun addTracker(t: Tracker): Long =
        db.trackerDao().insert(t.copy(sortOrder = db.trackerDao().nextSortOrder()))

    suspend fun updateTracker(t: Tracker) = db.trackerDao().update(t)
    suspend fun deleteTracker(t: Tracker) { db.trackerDao().delete(t); everythingChanged() }

    private suspend fun builtinTracker(key: String): Tracker? = db.trackerDao().getAll().firstOrNull { it.builtinKey == key }

    /**
     * Creates the two first trackers (sleep, location) in an empty database. Count and insert are one write
     * transaction, so callers racing at app start cannot both see it empty.
     */
    suspend fun seedIfEmpty() = db.withTransaction {
        if (db.trackerDao().count() > 0) return@withTransaction
        db.trackerDao().insert(Tracker(name = "Uyku", type = TrackerType.SLEEP, color = Palette.SLEEP, icon = TrackerIcon.MOON.key, sortOrder = 0, builtinKey = BuiltinKey.SLEEP))
        db.trackerDao().insert(Tracker(name = "Konum", type = TrackerType.LOCATION, color = Palette.LOCATION, icon = TrackerIcon.PIN.key, sortOrder = 1, builtinKey = BuiltinKey.LOCATION))
    }

    /** Adds the missing ones of [fields] after the first trackers, in one write transaction with its check (see [seedIfEmpty]). */
    private suspend fun addMissing(fields: List<BuiltinField>, archived: (String) -> Boolean = { false }) = db.withTransaction {
        seedIfEmpty()
        val have = db.trackerDao().getAll().mapNotNull { it.builtinKey }.toSet()
        for (b in fields) {
            if (b.key in have) continue
            db.trackerDao().insert(Tracker(name = b.name, type = b.type, color = b.color, icon = b.icon.key, unit = b.unit, decimals = b.decimals,
                sortOrder = db.trackerDao().nextSortOrder(), builtinKey = b.key, archived = archived(b.key)))
        }
    }

    /** Adds every ready field whose built-in key no tracker has (an existing one is never added again) and archives the retired ones. */
    suspend fun ensureBuiltins() { addMissing(Builtins.SLICE_2); retire() }

    /**
     * Archives every field whose built-in key the user retired ([Builtins.RETIRED]): the field and its
     * rows stay, the lists, the sky, the cards and the pages no longer see it. Only the archive flag changes.
     */
    private suspend fun retire() = db.withTransaction {
        for (t in db.trackerDao().getAll()) if (t.builtinKey in Builtins.RETIRED && !t.archived) db.trackerDao().update(t.copy(archived = true))
    }

    // ---------- generic day values ----------

    fun observeValues(trackerId: Long): Flow<List<DayValue>> =
        db.dayEntryDao().observeAll(trackerId).map { list -> list.map { it.toDomain() } }

    suspend fun getValues(trackerId: Long): List<DayValue> = db.dayEntryDao().getAll(trackerId).map { it.toDomain() }
    suspend fun getValue(trackerId: Long, date: LocalDate): DayValue? = db.dayEntryDao().get(trackerId, date.toEpochDayInt())?.toDomain()

    suspend fun setValue(trackerId: Long, date: LocalDate, value: Double?, text: String = "", note: String = "") {
        val existing = db.dayEntryDao().get(trackerId, date.toEpochDayInt())
        db.dayEntryDao().upsert(
            DayEntry(id = existing?.id ?: 0, trackerId = trackerId, epochDay = date.toEpochDayInt(), value = value, text = text, note = note)
        )
    }

    suspend fun clearValue(trackerId: Long, date: LocalDate) = db.dayEntryDao().delete(trackerId, date.toEpochDayInt())

    // ---------- sleep (stored in the general sessions table) ----------

    /** Session rule numbers of a tracker; every sleep tracker uses the "sleep" entry of tracking.json. */
    fun sessionLimits(t: Tracker): SessionLimits =
        config.sessionLimits(t.builtinKey ?: if (t.type == TrackerType.SLEEP) BuiltinKey.SLEEP else null)

    private suspend fun sessionLimits(trackerId: Long): SessionLimits =
        db.trackerDao().get(trackerId)?.let { sessionLimits(it) } ?: config.sessionLimits(null)

    fun observeSleeps(trackerId: Long): Flow<List<Sleep>> =
        db.sessionDao().observeAll(trackerId).map { list -> list.map { it.toSleep() } }

    suspend fun getSleeps(trackerId: Long): List<Sleep> = db.sessionDao().getAll(trackerId).map { it.toSleep() }
    suspend fun latestSleep(trackerId: Long): Sleep? = db.sessionDao().latest(trackerId)?.toSleep()

    private suspend fun sleepTrackers() = db.trackerDao().getAll().filter { it.type == TrackerType.SLEEP }

    /** The sleep session running now, with its tracker; the newest one if several sleep trackers run. */
    suspend fun runningSleep(now: LocalDateTime): Pair<Tracker, Sleep>? =
        sleepTrackers().mapNotNull { t -> SleepStats.openSession(getSleeps(t.id), now, sessionLimits(t))?.let { t to it } }
            .maxByOrNull { it.second.bedAt!! }

    /** Stores one sample collected by the app (sleep service: motion, heartbeat). */
    suspend fun addPassiveSample(s: PassiveSample): Long = db.passiveDao().insert(s)

    suspend fun getPassiveSamples(trackerId: Long): List<PassiveSample> = db.passiveDao().getAll(trackerId)

    /** Every sleep of every sleep tracker (the rhythm's wake-up and the statistics look at all of them). */
    suspend fun allSleeps(): List<Sleep> = sleepTrackers().flatMap { getSleeps(it.id) }

    /** The latest wake-up of a main sleep (naps and half sessions do not count; tracking.md section 4). */
    suspend fun latestWakeUp(): LocalDateTime? =
        SleepStats.classify(allSleeps(), config.sleepRules).filter { it.kind == SleepKind.MAIN || it.kind == SleepKind.RECOVERY }
            .mapNotNull { it.sleep.wakeAt }.maxOrNull()

    suspend fun addSleep(trackerId: Long, bedAt: LocalDateTime?, wakeAt: LocalDateTime?, note: String = "", flagged: Boolean = false): Long =
        db.sessionDao().insert(Session(trackerId = trackerId, startAt = bedAt?.toEpochMinutes(), endAt = wakeAt?.toEpochMinutes(), flagged = flagged, note = note))
            .also { sleepChanged() }

    suspend fun updateSleep(id: Long, trackerId: Long, bedAt: LocalDateTime?, wakeAt: LocalDateTime?, note: String, flagged: Boolean = false) {
        val old = db.sessionDao().get(id) ?: return
        if (old.trackerId != trackerId) db.sessionDao().update(old.copy(trackerId = trackerId))
        updateSession(id, bedAt, wakeAt, note, flagged)
    }

    suspend fun deleteSleep(id: Long) = deleteSession(id)

    /** "Yattım": [startSession] on a sleep tracker (restart, or ends the running sessions since sleep runs alone). */
    suspend fun goToBed(trackerId: Long, at: LocalDateTime) { startSession(trackerId, at) }

    /** "Kalktım": [endSession]; a mis-tap deletes the session; without one, a half session (bedtime not entered). */
    suspend fun wakeUp(trackerId: Long, at: LocalDateTime) = endSession(trackerId, at)

    /** Sleep duration of a manual sleep from the watch; null = "saat verisi yok", never filled from time in bed. */
    suspend fun watchSleepMinutes(sleep: Sleep): Double? {
        val b = sleep.bedAt?.toEpochMinutes() ?: return null; val w = sleep.wakeAt?.toEpochMinutes() ?: return null
        return HealthRules.sleepOf(b, w, watchSleeps(), ZoneId.systemDefault())
    }

    /** Sleep latency of a manual sleep (tracking.md section 1, "Uykuya dalma süresi"); computed on every display, not stored. */
    suspend fun sleepLatency(sleep: Sleep): Long? {
        val b = sleep.bedAt?.toEpochMinutes() ?: return null; val w = sleep.wakeAt?.toEpochMinutes() ?: return null
        return HealthRules.latency(b, w, watchSleeps(), ZoneId.systemDefault(), config.maxLatencyMinutes)
    }

    /** The sleeps of a tracker as nights with both measures (time in bed, the watch's sleep). */
    suspend fun sleepNights(trackerId: Long): List<SleepNight> {
        val watch = watchSleeps(); val zone = ZoneId.systemDefault()
        return SleepStats.nights(getSleeps(trackerId), config.sleepRules).map { n ->
            n.copy(sleepMinutes = HealthRules.sleepOf(n.sleep.bedAt!!.toEpochMinutes(), n.sleep.wakeAt!!.toEpochMinutes(), watch, zone)?.let { Math.round(it) })
        }
    }

    // ---------- sessions (tracking.md section 2) ----------

    private fun isSessionTracker(t: Tracker) = t.type == TrackerType.SESSION || t.type == TrackerType.SLEEP
    private fun ruleKey(t: Tracker) = SessionExclusivity.key(t.builtinKey, t.id)
    private fun Session.state() = SessionState(id, startAt, endAt, flagged)

    /** A never-closed session too old to be in progress becomes a half session (end not entered). */
    private suspend fun retireForgotten(trackerId: Long, now: Long, limits: SessionLimits) {
        val latest = db.sessionDao().latest(trackerId) ?: return
        if (SessionRules.isForgotten(latest.state(), now, limits)) {
            db.sessionDao().update(latest.copy(flagged = true, updatedAt = System.currentTimeMillis()))
        }
    }

    /** Every session running at [now] with its tracker (one per tracker: its latest session). */
    suspend fun runningSessions(now: LocalDateTime): List<Pair<Tracker, Session>> {
        val n = now.toEpochMinutes()
        return db.trackerDao().getAll().filter { isSessionTracker(it) }.mapNotNull { t ->
            db.sessionDao().latest(t.id)?.takeIf { SessionRules.isRunning(it.state(), n, sessionLimits(t)) }?.let { t to it }
        }
    }

    /**
     * Starts a session of [trackerId] at [at] under the exclusivity rule: a running session of the same tracker
     * restarts, a forbidding running session rejects, a tracker that runs alone ends the others first.
     */
    suspend fun startSession(trackerId: Long, at: LocalDateTime): StartDecision {
        val t = db.trackerDao().get(trackerId) ?: throw IllegalArgumentException("no tracker $trackerId")
        val now = at.toEpochMinutes()
        retireForgotten(trackerId, now, sessionLimits(t))
        val running = runningSessions(at)
        val decision = SessionExclusivity.decide(running.map { ruleKey(it.first) }.toSet(), ruleKey(t), config.exclusivity)
        val touched = mutableListOf(t)
        when (decision) {
            is StartDecision.Reject -> return decision
            StartDecision.Restart -> {
                val latest = db.sessionDao().latest(trackerId)!!
                db.sessionDao().update(latest.copy(startAt = now, updatedAt = System.currentTimeMillis()))
            }
            is StartDecision.Allow -> {
                for ((other, _) in running.filter { ruleKey(it.first) in decision.close }) { closeLatest(other, now); touched += other }
                db.sessionDao().insert(Session(trackerId = trackerId, startAt = now))
            }
        }
        sessionsChanged(touched)
        return decision
    }

    /** Ends the tracker's running session at [at]: a mis-tap deletes it; without one, a half session (start not entered). */
    suspend fun endSession(trackerId: Long, at: LocalDateTime) {
        val t = db.trackerDao().get(trackerId) ?: return
        val now = at.toEpochMinutes()
        retireForgotten(trackerId, now, sessionLimits(t))
        closeLatest(t, now)
        sessionsChanged(listOf(t))
    }

    private suspend fun closeLatest(t: Tracker, now: Long) {
        val latest = db.sessionDao().latest(t.id)
        when (SessionRules.onEnd(latest?.state(), now, sessionLimits(t))) {
            is EndAction.Delete -> db.sessionDao().delete(latest!!)
            is EndAction.Close -> db.sessionDao().update(latest!!.copy(endAt = now, updatedAt = System.currentTimeMillis()))
            EndAction.InsertHalf -> db.sessionDao().insert(Session(trackerId = t.id, endAt = now, flagged = true))
        }
    }

    /**
     * A closed session entered afterwards (a meal eaten earlier). A meal without an end lasts `meal.defaultMinutes`.
     * The exclusivity and mis-tap rules do not apply; an overlap is allowed.
     */
    suspend fun addPastSession(trackerId: Long, start: LocalDateTime, end: LocalDateTime?, note: String = "", addedBy: String = ADDED_BY_USER): Long {
        val t = db.trackerDao().get(trackerId) ?: throw IllegalArgumentException("no tracker $trackerId")
        require(isSessionTracker(t)) { "tracker $trackerId is not a session tracker" }
        val s = start.toEpochMinutes()
        val e = end?.toEpochMinutes() ?: if (t.builtinKey == BuiltinKey.MEAL) s + config.meal.defaultMinutes else throw IllegalArgumentException("end needed")
        require(s < e) { "start must be before end" }
        val id = db.sessionDao().insert(Session(trackerId = trackerId, startAt = s, endAt = e, note = note, addedBy = addedBy))
        sessionsChanged(listOf(t))
        return id
    }

    /**
     * Edits a session record of any session field (sleep included): times, note, half-session mark. The listeners of
     * its field run: sleep's (statistics, rhythm) and the session cards', so closing a running session on its page
     * takes its card away (tracking.md section 3).
     */
    suspend fun updateSession(id: Long, start: LocalDateTime?, end: LocalDateTime?, note: String, flagged: Boolean = false) {
        val old = db.sessionDao().get(id) ?: return
        db.sessionDao().update(old.copy(startAt = start?.toEpochMinutes(), endAt = end?.toEpochMinutes(), flagged = flagged, note = note, updatedAt = System.currentTimeMillis()))
        sessionsChanged(listOfNotNull(db.trackerDao().get(old.trackerId)))
    }

    /** Deletes a session record (its meal items go with it) and runs its field's listeners: a running session's card goes. */
    suspend fun deleteSession(id: Long) {
        val old = db.sessionDao().get(id) ?: return
        db.sessionDao().delete(old)
        sessionsChanged(listOfNotNull(db.trackerDao().get(old.trackerId)))
    }

    // ---------- location days ----------

    fun observeLocations(trackerId: Long): Flow<List<LocDay>> =
        db.locationDao().observeAll(trackerId).map { list -> list.map { it.toDomain() } }

    suspend fun getLocations(trackerId: Long): List<LocDay> = db.locationDao().getAll(trackerId).map { it.toDomain() }
    suspend fun getLocation(trackerId: Long, date: LocalDate): LocDay? = db.locationDao().get(trackerId, date.toEpochDayInt())?.toDomain()

    suspend fun setLocation(trackerId: Long, date: LocalDate, places: List<String>, note: String = "") {
        val clean = places.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) { db.locationDao().delete(trackerId, date.toEpochDayInt()); return }
        val existing = db.locationDao().get(trackerId, date.toEpochDayInt())
        db.locationDao().upsert(LocationDay(id = existing?.id ?: 0, trackerId = trackerId, epochDay = date.toEpochDayInt(), placesPacked = clean.packList(), note = note))
    }

    suspend fun clearLocation(trackerId: Long, date: LocalDate) = db.locationDao().delete(trackerId, date.toEpochDayInt())

    // ---------- mood rhythm (tracking.md section 4) ----------

    fun observeMoods(trackerId: Long): Flow<List<MoodRecord>> =
        db.moodDao().observeAll(trackerId).map { list -> list.map { it.toDomain() } }

    suspend fun getMoods(trackerId: Long): List<MoodRecord> = db.moodDao().getAll(trackerId).map { it.toDomain() }

    /**
     * A mood record of the rhythm: stored on the day of its wake-up (its own day without one) with `slot = 10 + i`,
     * i its nearest rhythm position at the time it is written. Screens show [moodRhythmDays], which derives day and
     * position again from `at`, so a sleep entered later moves the record.
     */
    suspend fun addMood(trackerId: Long, point: MoodPoint, at: LocalDateTime, note: String, addedBy: String = ADDED_BY_USER): Long {
        val (day, slot) = rhythmPlace(at)
        val hsv = MoodPalette.toHsv(point); val c = point.clamped()
        return db.moodDao().upsert(MoodEntry(trackerId = trackerId, epochDay = day.toEpochDayInt(), slot = slot, at = at.toEpochMinutes(),
            valence = c.valence, arousal = c.arousal, hue = hsv.hue, sat = hsv.sat, value = hsv.value, note = note, addedBy = addedBy))
    }

    /**
     * The day rows of the rhythm between [from] and [to]: v0.2 records keep their stored day (morning first, evening last);
     * the others are placed by their time against the current sleeps. Days without a record are left out.
     */
    suspend fun moodRhythmDays(trackerId: Long, from: LocalDate, to: LocalDate): List<RhythmDay> {
        val byDay = placedMoods(trackerId).filter { it.day in from..to }.groupBy { it.day }
        return byDay.toSortedMap().map { (day, list) ->
            MoodRhythm.arrange(list.map { MoodRef(it.entry.id, it.at, it.entry.slot) }, list.firstNotNullOfOrNull { it.wake }, day, config.rhythm)
        }
    }

    /** The mood points of the ready mood field per awake day between [from] and [to], placed as [moodRhythmDays] places them. */
    suspend fun moodPointsByDay(from: LocalDate, to: LocalDate): Map<LocalDate, List<MoodPoint>> {
        val t = builtinTracker(BuiltinKey.MOOD) ?: return emptyMap()
        return placedMoods(t.id).filter { it.day in from..to }.groupBy({ it.day }) { MoodPoint(it.entry.valence, it.entry.arousal) }
    }

    private class PlacedMood(val entry: MoodEntry, val at: LocalDateTime, val wake: LocalDateTime?, val day: LocalDate)

    /** v0.2 records (slot < [RHYTHM_SLOT_BASE]) keep their stored day; rhythm records take the day of their wake-up from the current sleeps. */
    private suspend fun placedMoods(trackerId: Long): List<PlacedMood> {
        val awake = AwakeDays(allSleeps(), config.sleepRules, config.rhythm.wakeWindowHours)
        return db.moodDao().getAll(trackerId).map { e ->
            val at = e.at.toLocalDateTimeFromMinutes()
            val w = if (e.slot < RHYTHM_SLOT_BASE) null else awake.wakeUp(at)
            PlacedMood(e, at, w, if (e.slot < RHYTHM_SLOT_BASE) e.epochDay.toLocalDateFromEpochDay() else (w ?: at).toLocalDate())
        }
    }

    /** A mood record by its id, with its stored slot as it is ([MoodRecord.slotId]). */
    suspend fun getMoodById(id: Long): MoodRecord? = db.moodDao().byId(id)?.toDomain()

    /**
     * Edits a mood record. A rhythm record gets its day and position again from the new time; a v0.2 morning or
     * evening record keeps its day and slot, which are decisive for it. False when there is no record.
     */
    suspend fun updateMood(id: Long, point: MoodPoint, at: LocalDateTime, note: String): Boolean {
        val old = db.moodDao().byId(id) ?: return false
        val (day, slot) = if (old.slot < RHYTHM_SLOT_BASE) old.epochDay.toLocalDateFromEpochDay() to old.slot else rhythmPlace(at)
        val hsv = MoodPalette.toHsv(point); val c = point.clamped()
        db.moodDao().upsert(old.copy(epochDay = day.toEpochDayInt(), slot = slot, at = at.toEpochMinutes(), valence = c.valence, arousal = c.arousal,
            hue = hsv.hue, sat = hsv.sat, value = hsv.value, note = note, updatedAt = System.currentTimeMillis()))
        return true
    }

    suspend fun deleteMood(id: Long): Boolean = db.moodDao().byId(id)?.let { db.moodDao().deleteRow(it); true } ?: false

    /** The day (its wake-up's) and the stored `10 + position` of a rhythm record taken at [at]. */
    private suspend fun rhythmPlace(at: LocalDateTime): Pair<LocalDate, Int> {
        val w = MoodRhythm.wakeUp(allSleeps(), at, config.sleepRules, config.rhythm)
        val day = (w ?: at).toLocalDate()
        val t = MoodRhythm.times(w ?: day.atTime(config.rhythm.fallbackWakeTime), config.rhythm)
        return day to RHYTHM_SLOT_BASE + t.indices.minBy { abs(minutesBetween(t[it], at)) }
    }

    // ---------- instant records: water, weight ----------

    /** One drink (ml, 1-3000) on the ready water field; null when out of range. */
    suspend fun addWater(at: LocalDateTime, ml: Double, addedBy: String = ADDED_BY_USER): Long? {
        if (ml < 1 || ml > 3000) return null
        return addInstant(BuiltinKey.WATER, at, ml, addedBy)
    }

    /** A weight measurement (kg, 20-300 in steps of 0.1) on the ready weight field; null when out of range. */
    suspend fun addWeight(at: LocalDateTime, kg: Double, addedBy: String = ADDED_BY_USER): Long? {
        if (ProfileRules.weight(kg) != null) return null
        return addInstant(BuiltinKey.WEIGHT, at, kg, addedBy)
    }

    private suspend fun addInstant(key: String, at: LocalDateTime, value: Double, addedBy: String): Long {
        ensureBuiltins()
        val t = db.trackerDao().getAll().first { it.builtinKey == key }
        return db.instantDao().insert(InstantEntry(trackerId = t.id, at = at.toEpochMinutes(), value = value, addedBy = addedBy))
    }

    /** Water per calendar day between [from] and [to]; a day without a record is absent (not 0; status.md "Eksik gün"). */
    suspend fun waterByDay(from: LocalDate, to: LocalDate): Map<LocalDate, Double> {
        val t = builtinTracker(BuiltinKey.WATER) ?: return emptyMap()
        return db.instantDao().getAll(t.id).groupBy { it.at.toLocalDateTimeFromMinutes().toLocalDate() }
            .filterKeys { it in from..to }.mapValues { (_, v) -> v.sumOf { it.value ?: 0.0 } }.toSortedMap()
    }

    /** The records of an instant field (water, weight) by time, as they change. */
    fun observeInstants(trackerId: Long): Flow<List<InstantEntry>> = db.instantDao().observeAll(trackerId)

    /**
     * Moves or corrects one instant record: water 1-3000 ml, weight [ProfileRules.weight] (20-300 kg in steps of 0.1),
     * any other field a value as given. Null and nothing changed when out of range or there is no such record.
     */
    suspend fun updateInstant(id: Long, at: LocalDateTime, value: Double): InstantEntry? {
        val old = db.instantDao().get(id) ?: return null
        val ok = when (db.trackerDao().get(old.trackerId)?.builtinKey) {
            BuiltinKey.WATER -> value in 1.0..3000.0
            BuiltinKey.WEIGHT -> ProfileRules.weight(value) == null
            else -> true
        }
        if (!ok) return null
        val row = old.copy(at = at.toEpochMinutes(), value = value, updatedAt = System.currentTimeMillis())
        db.instantDao().update(row)
        return row
    }

    /** Deletes one instant record (the user's own, confirmed on the screen); false when there is none. */
    suspend fun deleteInstant(id: Long): Boolean = db.instantDao().get(id)?.let { db.instantDao().delete(it); true } ?: false

    // ---------- profile ----------

    suspend fun profile(): Profile? = db.profileDao().get()

    /** Sets the birth date and/or the height (the other keeps its value); null on success, otherwise why not. */
    suspend fun setProfile(birthDate: LocalDate?, heightCm: Double?, today: LocalDate): String? {
        if (birthDate == null && heightCm == null) return "doğum tarihi ya da boy gerekli"
        birthDate?.let { ProfileRules.birthDate(it, today) }?.let { return it }
        heightCm?.let { ProfileRules.height(it) }?.let { return it }
        val old = db.profileDao().get() ?: Profile()
        db.profileDao().put(old.copy(birthDate = birthDate?.toEpochDay() ?: old.birthDate, heightCm = heightCm ?: old.heightCm, updatedAt = System.currentTimeMillis()))
        return null
    }

    // ---------- text import ----------

    data class ImportReport(val imported: Int, val flagged: Int, val skipped: Int, val problems: List<String>, val repairs: List<String>, val anomalies: List<String>, val notes: List<String>)

    /**
     * Imports a sleep diary text. Existing sessions of the tracker are replaced when [replace] is true,
     * otherwise sessions that already exist (same bed or wake time) are skipped.
     */
    suspend fun importSleepText(trackerId: Long, text: String, now: LocalDateTime, replace: Boolean): ImportReport {
        val r = SleepTextParser.parse(text)
        val limits = sessionLimits(trackerId)
        if (replace) db.sessionDao().deleteAll(trackerId)
        val existing = if (replace) emptyList() else db.sessionDao().getAll(trackerId)
        val knownBeds = existing.mapNotNull { it.startAt }.toHashSet()
        val knownWakes = existing.mapNotNull { it.endAt }.toHashSet()
        val rows = ArrayList<Session>()
        var skipped = 0
        for (s in r.sessions) {
            val bed = s.bedAt?.toEpochMinutes(); val wake = s.wakeAt?.toEpochMinutes()
            if ((bed != null && bed in knownBeds) || (wake != null && wake in knownWakes)) { skipped++; continue }
            // A trailing open bedtime far in the past cannot be "still asleep": it becomes a half session.
            val stale = SessionRules.isForgotten(SessionState(0, bed, wake, s.flagged), now.toEpochMinutes(), limits)
            rows.add(Session(trackerId = trackerId, startAt = bed, endAt = wake, flagged = s.flagged || stale))
        }
        db.sessionDao().insertAll(rows)
        sleepChanged()
        return ImportReport(
            imported = rows.size, flagged = rows.count { it.flagged }, skipped = skipped,
            problems = r.problems.map { "Satır ${it.line}: ${it.text} (${it.reason})" },
            repairs = r.repairs, anomalies = r.anomalies, notes = r.notes,
        )
    }

    /** Imports a location diary text; [replace] as in [importSleepText], an existing day is skipped. */
    suspend fun importLocationText(trackerId: Long, text: String, today: LocalDate, replace: Boolean): ImportReport {
        val r = LocationTextParser.parse(text, today)
        if (replace) db.locationDao().deleteAll(trackerId)
        val existing = if (replace) emptySet() else db.locationDao().getAll(trackerId).map { it.epochDay }.toHashSet()
        val rows = ArrayList<LocationDay>()
        var skipped = 0
        for ((date, places) in r.days) {
            if (date.toEpochDayInt() in existing) { skipped++; continue }
            rows.add(LocationDay(trackerId = trackerId, epochDay = date.toEpochDayInt(), placesPacked = places.packList()))
        }
        db.locationDao().upsertAll(rows)
        return ImportReport(rows.size, 0, skipped, r.problems.map { "Satır ${it.line}: ${it.text} (${it.reason})" }, emptyList(), emptyList(), emptyList())
    }

    // ---------- data management ----------

    /** Deletes a tracker's records but keeps the tracker itself. */
    suspend fun clearRecords(t: Tracker) {
        when (t.type) {
            // a sleep tracker's passive samples (night motion, service heartbeat) belong to its sessions
            TrackerType.SLEEP -> { db.sessionDao().deleteAll(t.id); db.passiveDao().deleteAll(t.id) }
            TrackerType.SESSION -> db.sessionDao().deleteAll(t.id)
            TrackerType.LOCATION -> db.locationDao().deleteAll(t.id)
            TrackerType.MOOD -> db.moodDao().deleteAll(t.id)
            TrackerType.INSTANT -> db.instantDao().deleteAll(t.id)
            TrackerType.PASSIVE -> db.passiveDao().deleteAll(t.id)
            TrackerType.NUMBER, TrackerType.DURATION, TrackerType.BOOLEAN, TrackerType.RATING, TrackerType.CHOICE -> db.dayEntryDao().deleteAll(t.id)
        }
        everythingChanged()
    }

    /** Deletes everything and recreates the two built-in trackers. */
    suspend fun wipeAll() {
        db.trackerDao().getAll().forEach { db.trackerDao().delete(it) }
        seedIfEmpty()
        everythingChanged()
    }

    suspend fun recordCount(t: Tracker): Int = when (t.type) {
        TrackerType.SLEEP, TrackerType.SESSION -> db.sessionDao().count(t.id)
        TrackerType.LOCATION -> db.locationDao().getAll(t.id).size
        TrackerType.MOOD -> db.moodDao().count(t.id)
        TrackerType.INSTANT -> db.instantDao().getAll(t.id).size
        TrackerType.PASSIVE -> db.passiveDao().getAll(t.id).size
        TrackerType.NUMBER, TrackerType.DURATION, TrackerType.BOOLEAN, TrackerType.RATING, TrackerType.CHOICE -> db.dayEntryDao().getAll(t.id).size
    }

    suspend fun exportCsv(t: Tracker): String = Csv.export(db, t)
    suspend fun exportBackup(): String = Backup.export(db)

    /** Restores a backup; a retired ready field it brings back visible is archived again (tracking.md section 1, "Kaldırılan hazır alan"). */
    suspend fun restoreBackup(b: BackupFile) { Backup.restore(db, b); retire(); everythingChanged() }

    // ---------- foods and meal items (tracking.md section 1, "Yemek") ----------

    /** The catalog the meal entry offers: foods.json with the user's rows applied. */
    suspend fun foods(includeHidden: Boolean = false): List<Food> = foodRecords.foods(includeHidden)

    /** Search results, or the favourites when [query] is blank. */
    suspend fun searchFoods(query: String, now: LocalDateTime): List<Food> = foodRecords.searchFoods(query, now)

    /** The unit and quantity proposed for a new item of [food]: its latest item's. */
    suspend fun proposedQuantity(food: Food): Pair<String, Double> = foodRecords.proposedQuantity(food)

    /** Adds an item to a meal session; grams and kcal come from the calorie rule. Null when the values are out of range. */
    suspend fun addMealItem(sessionId: Long, food: Food, unit: String, quantity: Double, grams: Double? = null, addedBy: String = ADDED_BY_USER): MealItem? =
        foodRecords.addMealItem(sessionId, food, unit, quantity, grams, addedBy)

    /** A meal's items in their order, as they change. */
    fun observeMealItems(sessionId: Long): Flow<List<MealItem>> = foodRecords.observeMealItems(sessionId)

    suspend fun mealItems(sessionId: Long): List<MealItem> = foodRecords.mealItems(sessionId)

    /**
     * Changes an item's unit, quantity and written grams with the same calorie rule as [addMealItem] (its food from the
     * catalog, the user's edits applied, hidden ones included); null and nothing changed when the values are out of range,
     * the unit is not the food's, the food is no longer in the catalog or there is no such item.
     */
    suspend fun updateMealItem(id: Long, unit: String, quantity: Double, grams: Double? = null): MealItem? = foodRecords.updateMealItem(id, unit, quantity, grams)

    /** Deletes one item; false when there is none. The others keep their order. */
    suspend fun deleteMealItem(id: Long): Boolean = foodRecords.deleteMealItem(id)

    /** Calories per calendar day of the meal's start (the meal page's daily total); a day without an item is absent. */
    suspend fun mealKcalByDay(from: LocalDate, to: LocalDate): Map<LocalDate, Double> = foodRecords.mealKcalByDay(from, to)

    /**
     * The user's catalog row: an edit of the ready food [baseKey] (replacing an earlier edit) or, with [baseKey]
     * null, a food the user adds. Null when a value is out of range: kcal/100 g 0-900, unit grams 1-2000, kcal per unit
     * 0-5000, every unit with grams or kcal per unit, exactly one default unit.
     */
    suspend fun saveUserFood(
        baseKey: String?, name: String, category: String, kcalPer100g: Double?, aliases: List<String>, units: List<FoodUnit>,
        hidden: Boolean = false, addedBy: String = ADDED_BY_USER,
    ): Long? = foodRecords.saveUserFood(baseKey, name, category, kcalPer100g, aliases, units, hidden, addedBy)

    /**
     * Edits one of the user's food rows (the user's own food or the user's edit of a ready one) with [saveUserFood]'s checks.
     * Null and nothing changed when a check fails or there is no such row. Past meal items keep the name and calories
     * they were saved with.
     */
    suspend fun updateUserFood(id: Long, name: String, category: String, kcalPer100g: Double?, aliases: List<String>, units: List<FoodUnit>): UserFood? =
        foodRecords.updateUserFood(id, name, category, kcalPer100g, aliases, units)

    /** Hides a ready food (or shows it again); a hidden food is never deleted and its edit row keeps a full copy. */
    suspend fun hideFood(key: String, hidden: Boolean) = foodRecords.hideFood(key, hidden)

    /** Hides one of the user's food rows from search and lists, or shows it again; never deletes it. False when there is none. */
    suspend fun hideUserFood(id: Long, hidden: Boolean): Boolean = foodRecords.hideUserFood(id, hidden)

    /** "Varsayılana dön": deletes the user's row of a ready food; the food shows foods.json's values again. */
    suspend fun revertFood(key: String) = foodRecords.revertFood(key)

    // ---------- collected values: screen time, unlocks, notifications, charging ----------

    /** A passive day as screens and the bridge see it: the source's value, the effective value and who corrected it. */
    data class PassiveDay(val date: LocalDate, val source: Double?, val value: Double?, val addedBy: String?)

    /** The screen, notification and charging fields, added once before the collector's first write; charging is archived (invisible). */
    suspend fun ensurePassiveTrackers() = addMissing(Builtins.PASSIVE) { it == BuiltinKey.CHARGING }

    /** The usage cursor: last read instant and the carried "screen on since" ([SourceCursor.token]). */
    suspend fun usageCursor(): Pair<Long?, Long?> = passiveRecords.usageCursor()

    /**
     * Stores one usage poll of `[fromMs, toMs)` in one transaction: rows of that range are replaced (a re-read never
     * doubles), the coverage row `[fromMs, toMs]` says the range was read, and the cursor moves to [toMs].
     */
    suspend fun storeScreenPoll(fromMs: Long, toMs: Long, poll: ScreenPoll, zone: ZoneId) = passiveRecords.storeScreenPoll(fromMs, toMs, poll, zone)

    /** A `plugged` point row when the state differs from the last row. */
    suspend fun recordPlugged(atMs: Long, plugged: Boolean, zone: ZoneId = ZoneId.systemDefault()) = passiveRecords.recordPlugged(atMs, plugged, zone)

    /** The notification listener bound: a coverage row starts. */
    suspend fun listenerBound(atMs: Long) = passiveRecords.listenerBound(atMs)

    /** The listener is still bound, or was until now: its last coverage row reaches [atMs]. */
    suspend fun extendListenerCoverage(atMs: Long) = passiveRecords.extendListenerCoverage(atMs)

    suspend fun listenerUnbound(atMs: Long) = extendListenerCoverage(atMs)

    /** One counted notification: its hour row (`[hour, hour + 1 h)`, value = count) grows by one; only the number is kept. */
    suspend fun countNotification(atMs: Long) = passiveRecords.countNotification(atMs)

    /** Daily values of a passive kind between [from] and [to]: source per coverage rule, then the correction (tracking.md section 1). */
    suspend fun passiveDays(kind: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<PassiveDay> = passiveRecords.passiveDays(kind, from, to, zone)

    /** A correction of a daily total (screen_on, notifications); null on success, otherwise why not. */
    suspend fun setPassiveOverride(kind: String, day: LocalDate, value: Double?, addedBy: String): String? = passiveRecords.setPassiveOverride(kind, day, value, addedBy)

    /** "Kaynağa dön": the correction goes, the source's value is in force again. */
    suspend fun revertPassiveOverride(kind: String, day: LocalDate) = passiveRecords.revertPassiveOverride(kind, day)

    // ---------- Health Connect: steps and the watch's sleep ----------

    /** The steps and watch sleep fields, added once before the first write (see [addMissing]). */
    suspend fun ensureHealthTrackers() = addMissing(Builtins.HEALTH) { it == BuiltinKey.WATCH_SLEEP }

    /**
     * The Health Connect cursor: the types its token covers, the token, the last successful read. A token whose type
     * list names a type İz no longer reads has no valid types: its changes would bring that type's records and
     * deletions, so the next round takes a new token (tracking.md section 5).
     */
    suspend fun healthCursor(): Triple<Set<HealthType>?, String?, Long?> = passiveRecords.healthCursor()

    /** Moves the cursor and leaves a coverage row `[coverFrom, nowMs]` on each read type's field. */
    suspend fun storeHealthCursor(types: Set<HealthType>, token: String, nowMs: Long, coverFrom: Long) = passiveRecords.storeHealthCursor(types, token, nowMs, coverFrom)

    /** Changes from Health Connect: upserts by record id, deletions by id; one transaction. */
    suspend fun storeHealth(steps: List<StepRecord>, sleeps: List<WatchSleep>, deleted: List<String>) = passiveRecords.storeHealth(steps, sleeps, deleted)

    /** A full read of `[fromMs, toMs)`: each read type's rows in the window are replaced (a re-read never doubles). */
    suspend fun replaceHealthWindow(fromMs: Long, toMs: Long, steps: List<StepRecord>?, sleeps: List<WatchSleep>?) =
        passiveRecords.replaceHealthWindow(fromMs, toMs, steps, sleeps)

    /** Daily steps (each moment once, [HealthRules.stepsByDay]); a day without records is "yok"; a correction takes its place. */
    suspend fun stepsDays(from: LocalDate, to: LocalDate, zone: ZoneId): List<PassiveDay> = passiveRecords.stepsDays(from, to, zone)

    /** The watch's sleep records, with the user's corrections applied (hidden ones left out, corrected times in force). */
    suspend fun watchSleeps(): List<WatchSleep> = passiveRecords.watchSleeps()

    /** A correction of the watch's sleep record: new start and end (naive local minutes, start < end, at most the sleep limit) or hidden. */
    suspend fun setWatchSleepOverride(recordId: String, startAt: Long?, endAt: Long?, hidden: Boolean, addedBy: String): String? =
        passiveRecords.setWatchSleepOverride(recordId, startAt, endAt, hidden, addedBy)

    /** "Kaynağa dön" for a watch sleep record. */
    suspend fun revertRecordOverride(kind: String, externalId: String) = passiveRecords.revertRecordOverride(kind, externalId)

    // ---------- place stays (tracking.md section 1, "Konum") ----------

    /** What an import wrote (numbers only: no place name or coordinate is reported). */
    data class TimelineImport(val stays: Int, val trips: Int, val abroadStays: Int, val provinces: Int, val districts: Int, val travelMinutes: Long, val fromUtc: Long?, val toUtc: Long?)

    private suspend fun locationTracker(): Tracker {
        seedIfEmpty()
        return db.trackerDao().getAll().first { it.builtinKey == BuiltinKey.LOCATION }
    }

    /**
     * A Google Maps Timeline export: parsed as a stream, turned into stays and trips with
     * [io.github.kaptanlimonata.iz.domain.StayRules] (province and district from [districts], tracking.json's
     * maxSnapMeters and stayMergeHours), written to `place_stays` without any coordinate. The Timeline rows overlapping
     * the file's span are replaced in one transaction, so the same file or an overlapping newer export does not
     * duplicate; the user's own stays are not touched. The file itself is not kept.
     */
    suspend fun importTimeline(input: InputStream, districts: Districts): TimelineImport = placeRecords.importTimeline(input, districts)

    /** One of the user's own stays (il, ilçe, start, end; null place: abroad); null when the end is not after the start. */
    suspend fun addPlaceStay(place: Place?, start: LocalDateTime, end: LocalDateTime, offset: ZoneOffset): Long? = placeRecords.addPlaceStay(place, start, end, offset)

    suspend fun deletePlaceStay(id: Long): Boolean = placeRecords.deletePlaceStay(id)

    /** The location field's stays and trips as they change (the place screen). */
    fun observePlaceStays(): Flow<List<PlaceStay>> = placeRecords.observePlaceStays()

    /** Minutes per local day, per district (null key: abroad) and on the road, from the stored rows. */
    suspend fun placeDays(from: LocalDate, to: LocalDate): Map<LocalDate, StayDay> = placeRecords.placeDays(from, to)

    // ---------- Durum sources (status.md section 2) ----------

    /** A ready field with its closed, unflagged sessions as (start, end) local minutes; null when the field does not exist. */
    suspend fun closedSessions(builtinKey: String): Pair<Tracker, List<Pair<Long, Long>>>? {
        val t = builtinTracker(builtinKey) ?: return null
        return t to db.sessionDao().getAll(t.id).filter { !it.flagged && it.startAt != null && it.endAt != null && it.endAt > it.startAt }
            .map { it.startAt!! to it.endAt!! }
    }

    /** The sleep fields' samples of [kinds] (night motion, night steps, the listened sources), by time. */
    suspend fun sleepSamples(kinds: Set<String>): List<PassiveSample> =
        sleepTrackers().flatMap { db.passiveDao().getAll(it.id) }.filter { it.kind in kinds }.sortedBy { it.startUtc }

    // ---------- mapping ----------

    private fun DayEntry.toDomain() = DayValue(epochDay.toLocalDateFromEpochDay(), value, text, note)
    private fun Session.toSleep() = Sleep(id, startAt?.toLocalDateTimeFromMinutes(), endAt?.toLocalDateTimeFromMinutes(), flagged, note)
    private fun LocationDay.toDomain() = LocDay(epochDay.toLocalDateFromEpochDay(), placesPacked.unpackList(), note)
    private fun MoodEntry.toDomain() = MoodRecord(id, epochDay.toLocalDateFromEpochDay(), MoodSlot.of(slot), at.toLocalDateTimeFromMinutes(), MoodPoint(valence, arousal), note, slotId = slot)

    companion object {
        const val USAGE_CURSOR = "usage"
        const val HEALTH_CURSOR = "health_connect"
        /** A Health Connect steps record (`externalId` = `<device>:<id>`); daily steps are computed from these rows. */
        const val STEPS_KIND = "steps"
        /** A stage of the watch's sleep (`externalId` = the sleep record's id, `value` = stage type). */
        const val STAGE_KIND = "sleep_stage"
        /** Mood slots below this are v0.2 morning (0) and evening (1) records; rhythm records are `base + position`. */
        private const val RHYTHM_SLOT_BASE = 10
    }
}
