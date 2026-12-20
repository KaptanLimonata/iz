package io.github.kaptanlimonata.iz.bridge

import androidx.room.withTransaction
import io.github.kaptanlimonata.iz.data.db.BridgeLog
import io.github.kaptanlimonata.iz.data.db.DayEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.LocationDay
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * İz's half of the v0.2 cleanup (architecture/tracking.md section 1, "v0.2 temizliği"; claude-bridge.md B5). Only
 * `IzBridge.exe cleanup-v02` and `restore-trackers` call these paths; Claude's tools do not.
 *
 * The set: every field without a builtinKey of a generic type (NUMBER, DURATION, BOOLEAN, RATING, CHOICE) with its
 * day_entries; the location_days of every LOCATION field; every LOCATION field without a builtinKey. Sleep and mood
 * fields, ready fields (their rows other than location days) and every other table are never touched.
 *
 * - [list] (read `cleanup`): the candidates (id, name, type, createdAt, record count, whether the field itself goes),
 *   the counts of the set (`trackers`, `day_entries`, `location_days`, `tracker:<id>`), every record of the set (the
 *   server checks each one is in its backup), and the protected counts (for the final check).
 * - [delete] (write `cleanup`): runs only if the request's counts equal the counts now (a record added or removed
 *   since step 1 refuses it), the ids are part of the set and a SHA-256 of the backup comes with it; one transaction,
 *   logged in `bridge_log` with the digest. The counts compared are the set's only: passive samples keep arriving
 *   while the tool runs and are not part of what is deleted.
 * - [restoreTrackers] (write `restore-trackers`): fields from the backup with their day_entries and location_days; a
 *   field that exists (same name and type) is reused, a record already there (same field and day) is skipped.
 */
class V02Cleanup(private val db: IzDatabase, private val clock: () -> Long) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private class Candidate(val tracker: Tracker, val removesField: Boolean, val dayEntries: List<DayEntry>, val locationDays: List<LocationDay>) {
        val records get() = dayEntries.size + locationDays.size
    }

    private suspend fun candidates(): List<Candidate> = db.trackerDao().getAll().mapNotNull { t ->
        when {
            t.builtinKey == null && t.type.isGeneric -> Candidate(t, true, db.dayEntryDao().getAll(t.id), emptyList())
            t.type == TrackerType.LOCATION -> Candidate(t, t.builtinKey == null, emptyList(), db.locationDao().getAll(t.id))
            else -> null
        }
    }.sortedBy { it.tracker.id }

    private fun counts(c: List<Candidate>): JsonObject = buildJsonObject {
        put("trackers", c.count { it.removesField })
        put("day_entries", c.sumOf { it.dayEntries.size })
        put("location_days", c.sumOf { it.locationDays.size })
        for (x in c) put("tracker:${x.tracker.id}", x.records)
    }

    private suspend fun count(table: String): Long =
        db.query(androidx.sqlite.db.SimpleSQLiteQuery("SELECT COUNT(*) FROM $table"), null).use { it.moveToFirst(); it.getLong(0) }

    private suspend fun protectedCounts(c: List<Candidate>): JsonObject {
        val goes = c.filter { it.removesField }.map { it.tracker.id }.toSet()
        val fields = db.trackerDao().getAll()
        return buildJsonObject {
            for (t in listOf("sessions", "mood_entries", "instant_entries", "meal_items", "user_foods", "profile", "place_stays", "passive_overrides")) put(t, count(t))
            put("fields_kept", fields.count { it.id !in goes })
            put("ready_fields", fields.count { it.builtinKey != null })
            put("sleep_and_mood_fields", fields.count { it.type == TrackerType.SLEEP || it.type == TrackerType.MOOD })
        }
    }

    suspend fun list(): String {
        val c = candidates()
        return buildJsonObject {
            put("candidates", JsonArray(c.map { x ->
                buildJsonObject {
                    put("id", x.tracker.id); put("name", x.tracker.name); put("type", x.tracker.type.name); put("builtinKey", x.tracker.builtinKey)
                    put("createdAt", x.tracker.createdAt); put("records", x.records); put("removesField", x.removesField)
                }
            }))
            put("counts", counts(c))
            put("records", buildJsonObject {
                put("day_entries", JsonArray(c.flatMap { it.dayEntries }.map { json.encodeToJsonElement(DayEntry.serializer(), it) }))
                put("location_days", JsonArray(c.flatMap { it.locationDays }.map { json.encodeToJsonElement(LocationDay.serializer(), it) }))
            })
            put("protected", protectedCounts(c))
        }.toString()
    }

    private class Refused(message: String) : Exception(message)

    /** Runs [work] once per request id in one transaction with its `bridge_log` entry; a refusal is logged on its own. */
    private suspend fun once(body: String, table: String, work: suspend (JsonObject) -> String) {
        val req = json.parseToJsonElement(body).jsonObject
        val requestId = req["requestId"]?.jsonPrimitive?.content ?: throw IllegalArgumentException("no requestId")
        require(UUID_PATTERN.matches(requestId)) { "request id must be a UUID" }
        if (db.bridgeLogDao().get(requestId) != null) return
        try {
            db.withTransaction {
                val message = work(req)
                db.bridgeLogDao().insert(BridgeLog(requestId, clock(), table, null, "applied", message))
            }
        } catch (e: Refused) {
            db.bridgeLogDao().insert(BridgeLog(requestId, clock(), table, null, "rejected", e.message))
        }
    }

    suspend fun delete(body: String) = once(body, "trackers") { req ->
        val digest = req["backupSha256"]?.jsonPrimitive?.content ?: ""
        if (!SHA_RE.matches(digest)) throw Refused("yedek özeti yok ya da geçersiz")
        val ids = (req["trackerIds"] as? JsonArray)?.map { it.jsonPrimitive.long }?.toSet() ?: emptySet()
        if (ids.isEmpty()) throw Refused("silinecek alan yok")
        val c = candidates()
        val byId = c.associateBy { it.tracker.id }
        ids.firstOrNull { it !in byId }?.let { throw Refused("alan $it v0.2 kümesinde değil") }
        if (req["counts"] != counts(c)) throw Refused("sayımlar 1. adımdan beri değişti; liste yeniden alınmalı")
        var fields = 0; var days = 0; var places = 0
        for (id in ids) {
            val x = byId.getValue(id)
            days += x.dayEntries.size; places += x.locationDays.size
            if (x.removesField) { db.trackerDao().delete(x.tracker); fields++ }     // CASCADE takes its rows
            else db.locationDao().deleteAll(x.tracker.id)
        }
        "v0.2 cleanup sha256=$digest fields=$fields day_entries=$days location_days=$places ids=${ids.sorted().joinToString(",")}"
    }

    suspend fun restoreTrackers(body: String) = once(body, "trackers") { req ->
        val trackers = (req["trackers"] as? JsonArray)?.map { json.decodeFromJsonElement(Tracker.serializer(), it) } ?: throw Refused("alan yok")
        val existing = db.trackerDao().getAll()
        val newId = HashMap<Long, Long>()
        var added = 0; var reused = 0
        for (t in trackers) {
            if (t.type != TrackerType.LOCATION && !(t.builtinKey == null && t.type.isGeneric)) throw Refused("${t.name} v0.2 temizliğinin alanı değil")
            val same = existing.firstOrNull { it.name == t.name && it.type == t.type }
            newId[t.id] = same?.id ?: db.trackerDao().insert(t.copy(id = 0)).also { added++ }
            if (same != null) reused++
        }
        var days = 0; var places = 0
        for (e in (req["day_entries"] as? JsonArray).orEmpty().map { json.decodeFromJsonElement(DayEntry.serializer(), it) }) {
            val to = newId[e.trackerId] ?: continue
            if (db.dayEntryDao().get(to, e.epochDay) == null) { db.dayEntryDao().upsert(e.copy(id = 0, trackerId = to)); days++ }
        }
        for (d in (req["location_days"] as? JsonArray).orEmpty().map { json.decodeFromJsonElement(LocationDay.serializer(), it) }) {
            val to = newId[d.trackerId] ?: continue
            if (db.locationDao().getAll(to).none { it.epochDay == d.epochDay }) { db.locationDao().upsert(d.copy(id = 0, trackerId = to)); places++ }
        }
        "restore-trackers fields_added=$added fields_existing=$reused day_entries=$days location_days=$places"
    }

    private companion object {
        val SHA_RE = Regex("[0-9a-f]{64}")
    }
}
