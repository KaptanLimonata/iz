package io.github.kaptanlimonata.iz.data.backup

import io.github.kaptanlimonata.iz.data.db.DayEntry
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.LocationDay
import io.github.kaptanlimonata.iz.data.db.MoodEntry
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.db.Session
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.Aggregation
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.LIST_SEPARATOR
import io.github.kaptanlimonata.iz.domain.TrackerType
import androidx.room.withTransaction
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_USER
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_SYSTEM
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.data.db.PassiveOverride
import io.github.kaptanlimonata.iz.data.db.PlaceStay
import io.github.kaptanlimonata.iz.data.db.Profile
import io.github.kaptanlimonata.iz.data.db.SOURCE_HEALTH_CONNECT
import io.github.kaptanlimonata.iz.data.db.UserFood
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDateTime

/**
 * Full backup of everything the app stores, as JSON (architecture/tracking.md section 7).
 * Version 3 (the current format) is a flat dump: every tracker and every row of every record table with its own id,
 * updatedAt, addedBy and link ids ([BackupDump]); restoring maps the old ids to new ones. Versions 1 (v0.2: sleep in
 * `sleeps`) and 2 (v0.3: per-tracker `sessions`, `instants`, `passives`) are read only ([LegacyBackupFile]); their
 * records restore with addedBy "user", Health Connect sessions with "system", and the parts of schema 4 stay empty.
 */
class BackupFile internal constructor(
    val app: String,
    val version: Int,
    val exportedAt: String,
    internal val legacy: LegacyBackupFile?,
    internal val dump: BackupDump?,
)

/** Versions 1 and 2. */
@Serializable
data class LegacyBackupFile(
    val app: String = "iz",
    val version: Int,
    val exportedAt: String,
    val trackers: List<TrackerBackup>,
)

/** Version 3: the flat dump the bridge reads too (its full backups and encrypted copy, claude-bridge.md section 2). */
@Serializable
data class BackupDump(
    val app: String = "iz",
    val version: Int = Backup.VERSION,
    val exportedAt: String,
    val trackers: List<Tracker>,
    val tables: BackupTables,
)

/** One list per record table, keyed by the table's name. `source_cursors` and `bridge_log` are device state, not data. */
@Serializable
data class BackupTables(
    val sessions: List<Session> = emptyList(),
    @SerialName("mood_entries") val moodEntries: List<MoodEntry> = emptyList(),
    @SerialName("instant_entries") val instantEntries: List<InstantEntry> = emptyList(),
    @SerialName("day_entries") val dayEntries: List<DayEntry> = emptyList(),
    @SerialName("location_days") val locationDays: List<LocationDay> = emptyList(),
    @SerialName("passive_samples") val passiveSamples: List<PassiveSample> = emptyList(),
    @SerialName("meal_items") val mealItems: List<MealItem> = emptyList(),
    @SerialName("user_foods") val userFoods: List<UserFood> = emptyList(),
    val profile: List<Profile> = emptyList(),
    @SerialName("place_stays") val placeStays: List<PlaceStay> = emptyList(),
    @SerialName("passive_overrides") val passiveOverrides: List<PassiveOverride> = emptyList(),
)

@Serializable
data class TrackerBackup(
    val name: String,
    val type: String,
    val color: Long,
    val icon: String,
    val unit: String = "",
    val decimals: Int = 1,
    val ratingMax: Int = 10,
    val choices: List<String> = emptyList(),
    val multiChoice: Boolean = false,
    val aggregation: String = "SUM",
    val target: Double? = null,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long = 0,
    val builtinKey: String? = null,
    val entries: List<EntryBackup> = emptyList(),
    /** Version 1. */
    val sleeps: List<SleepBackup> = emptyList(),
    val sessions: List<SessionBackup> = emptyList(),
    val locations: List<LocationBackup> = emptyList(),
    val moods: List<MoodBackup> = emptyList(),
    val instants: List<InstantBackup> = emptyList(),
    val passives: List<PassiveBackup> = emptyList(),
)

@Serializable data class EntryBackup(val epochDay: Int, val value: Double? = null, val text: String = "", val note: String = "")
@Serializable data class SleepBackup(val bedAt: Long? = null, val wakeAt: Long? = null, val flagged: Boolean = false, val note: String = "")
@Serializable data class SessionBackup(
    val startAt: Long? = null, val endAt: Long? = null, val flagged: Boolean = false, val note: String = "",
    val source: String = Session.SOURCE_MANUAL, val externalId: String? = null, val text: String = "", val value: Double? = null, val photo: String? = null,
)
@Serializable data class LocationBackup(val epochDay: Int, val places: List<String>, val note: String = "")
@Serializable data class MoodBackup(val epochDay: Int, val slot: Int, val at: Long, val valence: Float, val arousal: Float, val hue: Float, val sat: Float, val value: Float, val note: String = "")
@Serializable data class InstantBackup(val at: Long, val value: Double? = null, val note: String = "")
@Serializable data class PassiveBackup(
    val startUtc: Long, val endUtc: Long, val zoneOffsetMin: Int, val value: Double? = null, val kind: String,
    val externalId: String? = null, val lat: Double? = null, val lng: Double? = null,
)

object Backup {
    const val VERSION = 3
    val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    /** The whole database as a version 3 dump. */
    suspend fun dump(db: IzDatabase): BackupDump {
        val trackers = db.trackerDao().getAll()
        val ids = trackers.map { it.id }
        return BackupDump(
            exportedAt = LocalDateTime.now().toString(),
            trackers = trackers,
            tables = BackupTables(
                sessions = ids.flatMap { db.sessionDao().getAll(it) },
                moodEntries = ids.flatMap { db.moodDao().getAll(it) },
                instantEntries = ids.flatMap { db.instantDao().getAll(it) },
                dayEntries = ids.flatMap { db.dayEntryDao().getAll(it) },
                locationDays = ids.flatMap { db.locationDao().getAll(it) },
                passiveSamples = ids.flatMap { db.passiveDao().getAll(it) },
                mealItems = db.mealItemDao().getAll(),
                userFoods = db.userFoodDao().getAll(),
                profile = listOfNotNull(db.profileDao().get()),
                placeStays = ids.flatMap { db.placeStayDao().getAll(it) },
                passiveOverrides = ids.flatMap { db.passiveOverrideDao().getAll(it) },
            ),
        )
    }

    private val compact = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** [pretty] for a file the user keeps; the bridge reads it compact (about half the size). */
    suspend fun export(db: IzDatabase, pretty: Boolean = true): String = (if (pretty) json else compact).encodeToString(BackupDump.serializer(), dump(db))

    /** Reads a backup of any version; a version newer than [VERSION] is refused. */
    fun parse(text: String): BackupFile {
        val version = json.parseToJsonElement(text).jsonObject["version"]?.jsonPrimitive?.intOrNull
            ?: throw IllegalArgumentException("not an İz backup: no version")
        require(version in 1..VERSION) { "backup version $version is not supported" }
        return if (version >= 3) {
            val d = json.decodeFromString(BackupDump.serializer(), text)
            BackupFile(d.app, d.version, d.exportedAt, null, d)
        } else {
            val l = json.decodeFromString(LegacyBackupFile.serializer(), text)
            BackupFile(l.app, l.version, l.exportedAt, l, null)
        }
    }

    /**
     * Built-in keys of a version 1 file, which has none: like the 2 → 3 migration, the first sleep,
     * location and mood tracker of the file gets its key.
     */
    private fun version1Keys(trackers: List<TrackerBackup>): Map<Int, String> {
        val keyOfType = mapOf("SLEEP" to BuiltinKey.SLEEP, "LOCATION" to BuiltinKey.LOCATION, "MOOD" to BuiltinKey.MOOD)
        val seen = HashSet<String>()
        val out = HashMap<Int, String>()
        trackers.forEachIndexed { i, t -> keyOfType[t.type]?.let { if (seen.add(t.type)) out[i] = it } }
        return out
    }

    /** Replaces everything in the database with the backup contents, in one transaction. */
    suspend fun restore(db: IzDatabase, backup: BackupFile) {
        db.withTransaction {
            db.trackerDao().getAll().forEach { db.trackerDao().delete(it) }   // cascades to records and meal items
            db.userFoodDao().deleteAll()
            db.profileDao().deleteAll()
            // the restored samples are not where the cursors stopped: the next poll reads its look-back range again
            db.cursorDao().deleteAll()
            backup.dump?.let { restoreDump(db, it) }
            backup.legacy?.let { restoreLegacy(db, it) }
        }
    }

    private suspend fun restoreDump(db: IzDatabase, d: BackupDump) {
        val tracker = HashMap<Long, Long>()
        for (t in d.trackers) tracker[t.id] = db.trackerDao().insert(t.copy(id = 0))
        val session = HashMap<Long, Long>()
        for (s in d.tables.sessions) tracker[s.trackerId]?.let { session[s.id] = db.sessionDao().insert(s.copy(id = 0, trackerId = it)) }
        val food = HashMap<Long, Long>()
        for (f in d.tables.userFoods) food[f.id] = db.userFoodDao().insert(f.copy(id = 0))
        db.mealItemDao().insertAll(d.tables.mealItems.mapNotNull { m ->
            session[m.sessionId]?.let { m.copy(id = 0, sessionId = it, userFoodId = m.userFoodId?.let { u -> food[u] }) }
        })
        d.tables.profile.firstOrNull()?.let { db.profileDao().put(it) }
        db.moodDao().upsertAll(d.tables.moodEntries.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
        db.instantDao().insertAll(d.tables.instantEntries.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
        db.dayEntryDao().upsertAll(d.tables.dayEntries.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
        db.locationDao().upsertAll(d.tables.locationDays.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
        db.passiveDao().insertAll(d.tables.passiveSamples.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
        db.placeStayDao().insertAll(d.tables.placeStays.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
        db.passiveOverrideDao().insertAll(d.tables.passiveOverrides.mapNotNull { r -> tracker[r.trackerId]?.let { r.copy(id = 0, trackerId = it) } })
    }

    private suspend fun restoreLegacy(db: IzDatabase, backup: LegacyBackupFile) {
        val v1Keys = if (backup.version < 2) version1Keys(backup.trackers) else emptyMap()
        for ((index, tb) in backup.trackers.withIndex()) {
            val type = runCatching { TrackerType.valueOf(tb.type) }.getOrNull() ?: continue
            val id = db.trackerDao().insert(
                Tracker(
                    name = tb.name, type = type, color = tb.color, icon = tb.icon, unit = tb.unit, decimals = tb.decimals,
                    ratingMax = tb.ratingMax, choices = tb.choices.joinToString(LIST_SEPARATOR), multiChoice = tb.multiChoice,
                    aggregation = runCatching { Aggregation.valueOf(tb.aggregation) }.getOrDefault(Aggregation.SUM),
                    target = tb.target, sortOrder = tb.sortOrder, archived = tb.archived,
                    createdAt = if (tb.createdAt == 0L) System.currentTimeMillis() else tb.createdAt,
                    builtinKey = tb.builtinKey ?: v1Keys[index],
                )
            )
            if (tb.entries.isNotEmpty()) db.dayEntryDao().upsertAll(tb.entries.map { DayEntry(trackerId = id, epochDay = it.epochDay, value = it.value, text = it.text, note = it.note) })
            val sessions = tb.sleeps.map { Session(trackerId = id, startAt = it.bedAt, endAt = it.wakeAt, flagged = it.flagged, note = it.note) } +
                tb.sessions.map {
                    Session(
                        trackerId = id, startAt = it.startAt, endAt = it.endAt, flagged = it.flagged, note = it.note, source = it.source, externalId = it.externalId,
                        text = it.text, value = it.value, photo = it.photo, addedBy = if (it.source == SOURCE_HEALTH_CONNECT) ADDED_BY_SYSTEM else ADDED_BY_USER,
                    )
                }
            if (sessions.isNotEmpty()) db.sessionDao().insertAll(sessions)
            if (tb.locations.isNotEmpty()) db.locationDao().upsertAll(tb.locations.map { LocationDay(trackerId = id, epochDay = it.epochDay, placesPacked = it.places.joinToString(LIST_SEPARATOR), note = it.note) })
            if (tb.moods.isNotEmpty()) db.moodDao().upsertAll(tb.moods.map { MoodEntry(trackerId = id, epochDay = it.epochDay, slot = it.slot, at = it.at, valence = it.valence, arousal = it.arousal, hue = it.hue, sat = it.sat, value = it.value, note = it.note) })
            if (tb.instants.isNotEmpty()) db.instantDao().insertAll(tb.instants.map { InstantEntry(trackerId = id, at = it.at, value = it.value, note = it.note) })
            if (tb.passives.isNotEmpty()) db.passiveDao().insertAll(tb.passives.map { PassiveSample(trackerId = id, startUtc = it.startUtc, endUtc = it.endUtc, zoneOffsetMin = it.zoneOffsetMin, value = it.value, kind = it.kind, externalId = it.externalId, lat = it.lat, lng = it.lng) })
        }
    }

    /** One line per tracker: name, type and record count. */
    fun summary(b: BackupFile): List<String> {
        b.dump?.let { d ->
            val t = d.tables
            return d.trackers.map { tr ->
                val count = when (tr.type.name) {
                    "SLEEP", "SESSION" -> "${t.sessions.count { it.trackerId == tr.id }} oturum"
                    "LOCATION" -> "${t.locationDays.count { it.trackerId == tr.id } + t.placeStays.count { it.trackerId == tr.id }} gün"
                    "MOOD" -> "${t.moodEntries.count { it.trackerId == tr.id }} ölçüm"
                    "INSTANT" -> "${t.instantEntries.count { it.trackerId == tr.id }} kayıt"
                    "PASSIVE" -> "${t.passiveSamples.count { it.trackerId == tr.id }} örnek"
                    else -> "${t.dayEntries.count { it.trackerId == tr.id }} kayıt"
                }
                "${tr.name} (${typeLabel(tr.type.name)}): $count"
            }
        }
        return b.legacy!!.trackers.map { t ->
            val n = when (t.type) {
                "SLEEP", "SESSION" -> "${t.sleeps.size + t.sessions.size} oturum"
                "LOCATION" -> "${t.locations.size} gün"
                "MOOD" -> "${t.moods.size} ölçüm"
                "INSTANT" -> "${t.instants.size} kayıt"
                "PASSIVE" -> "${t.passives.size} örnek"
                else -> "${t.entries.size} kayıt"
            }
            "${t.name} (${typeLabel(t.type)}): $n"
        }
    }

    fun typeLabel(type: String) = when (type) {
        "SLEEP" -> "uyku"; "LOCATION" -> "konum"; "NUMBER" -> "sayı"; "DURATION" -> "süre"; "BOOLEAN" -> "evet/hayır"; "RATING" -> "puan"; "CHOICE" -> "seçim"; "MOOD" -> "ruh hali"
        "SESSION" -> "oturum"; "INSTANT" -> "anlık"; "PASSIVE" -> "pasif"; else -> type.lowercase()
    }
}
