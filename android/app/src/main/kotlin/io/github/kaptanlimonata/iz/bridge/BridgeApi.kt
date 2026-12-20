package io.github.kaptanlimonata.iz.bridge

import android.database.sqlite.SQLiteConstraintException
import android.net.Uri
import androidx.room.withTransaction
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_USER
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_CLAUDE
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_SYSTEM
import io.github.kaptanlimonata.iz.data.db.BridgeLog
import io.github.kaptanlimonata.iz.data.db.DayEntry
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.LocationDay
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.data.db.MoodEntry
import io.github.kaptanlimonata.iz.data.db.PassiveOverride
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.db.PlaceStay
import io.github.kaptanlimonata.iz.data.db.Profile
import io.github.kaptanlimonata.iz.data.db.SOURCE_HEALTH_CONNECT
import io.github.kaptanlimonata.iz.data.db.Session
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.db.UserFood
import io.github.kaptanlimonata.iz.data.relations.RelationsData
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.data.status.StatusService
import io.github.kaptanlimonata.iz.domain.AwakeDays
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.Builtins
import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.HealthRules
import io.github.kaptanlimonata.iz.domain.LIST_SEPARATOR
import io.github.kaptanlimonata.iz.domain.MealCalc
import io.github.kaptanlimonata.iz.domain.MealLine
import io.github.kaptanlimonata.iz.domain.MoodPalette
import io.github.kaptanlimonata.iz.domain.PassiveValue
import io.github.kaptanlimonata.iz.domain.ProfileRules
import io.github.kaptanlimonata.iz.domain.StayRow
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.domain.unpackList
import io.github.kaptanlimonata.iz.sync.Pairing
import io.github.kaptanlimonata.iz.sync.SyncRules
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * İz's side of the Claude bridge (architecture/claude-bridge.md sections 1-4), behind [BridgeProvider]. The paths and
 * the request format are the contract of `bridge/IzBridge/Phone/ProviderContract.cs`:
 * reads `trackers`, `records`, `day`, `profile`, `status`, `foods`, `row`, `backup`, `result`, `pair`; writes `apply` (one
 * request), `restore` (a full backup) and `pair` (the tailnet pairing, section 7). The tailnet rounds apply their ops
 * through the same path ([applyOp]); an edit that carries `expectedBefore` applies only to that very row. Every write
 * is validated again here, applied in one transaction, and stored with its outcome in `bridge_log` so the same request id is never applied twice. Times may come as naive
 * local epoch minutes or as "yyyy-MM-ddTHH:mm".
 */
class BridgeApi(
    private val db: IzDatabase,
    private val repo: IzRepository,
    private val nowLocal: () -> LocalDateTime = { LocalDateTime.now() },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    /** The Durum computation (status.md section 7); without it `status` answers `status_unavailable`. */
    private val status: StatusService? = null,
    /** The relations of a day for get_day (tracking.md section 8); without it get_day has no `relations` part. */
    private val relations: (suspend () -> Pair<RelationsData, StatusAccess>)? = null,
    /** The tailnet pairing (claude-bridge.md section 7, "Eşleştirme"); without it `pair` answers unpaired and refuses writes. */
    private val pairing: Pairing? = null,
) {
    private val json = Json { encodeDefaults = true; explicitNulls = true; ignoreUnknownKeys = true }
    private val cfg get() = repo.config
    private val v02 = V02Cleanup(db, clock)

    // ================= reads =================

    suspend fun read(uri: Uri): String {
        // `content write` returns before İz has applied what it wrote: a read right after a write waits for it
        val deadline = clock() + RESULT_WAIT_MS
        while (pendingWrites.get() > 0 && clock() < deadline) Thread.sleep(50)
        val q = { k: String -> uri.getQueryParameter(k) ?: throw IllegalArgumentException("missing $k") }
        return when (uri.path?.trim('/')) {
            "trackers" -> trackers()
            "records" -> records(q("tracker").toLong(), q("from").toLong(), q("to").toLong())
            "day" -> day(q("day").toLong())
            "profile" -> db.profileDao().get()?.let { json.encodeToString(Profile.serializer(), it) } ?: "{}"
            "status" -> status?.json(uri.getQueryParameter("day")?.let { LocalDate.ofEpochDay(it.toLong()) } ?: nowLocal().toLocalDate(), clock())?.toString()
                ?: """{"error":"status_unavailable"}"""
            "foods" -> foods()
            "row" -> row(q("table"), q("id").toLong())
            "backup" -> withStatus(Backup.export(db, pretty = false))
            "result" -> result(q("request"))
            "cleanup" -> v02.list()
            "pair" -> pairing?.state() ?: """{"paired":false,"host":null,"port":null,"lastSyncAt":null,"lastError":null}"""
            else -> throw IllegalArgumentException("unknown path ${uri.path}")
        }
    }

    /**
     * The full backup export with the `status` part computed now (claude-bridge.md; the copy's `get_status` while the
     * phone is away). The dump is one compact JSON object, so the part goes before its closing brace; restore ignores it.
     */
    private suspend fun withStatus(dump: String): String {
        val st = statusPart()?.toString() ?: return dump
        val end = dump.lastIndexOf('}')
        return dump.substring(0, end) + ""","status":""" + st + dump.substring(end)
    }

    /**
     * The day's rows of the four relations (tracking.md section 8), computed by İz like the screen: the night that opens
     * the awake day, the morning colour and the rhythm as colours only, steps and stays, the screen before
     * falling asleep. Other numbers are free on the bridge.
     */
    private suspend fun dayRelations(date: LocalDate, make: suspend () -> Pair<RelationsData, StatusAccess>): JsonObject {
        val (data, access) = make()
        val r = data.compute(date, date, access)
        val m = r.morning.rows.single(); val rh = r.rhythm.rows.single(); val p = r.places.rows.single(); val sc = r.screen.rows.single()
        fun minute(v: Long?) = v?.toLocalDateTimeFromMinutes()?.format(timeFormat)
        return buildJsonObject {
            put("night", buildJsonObject {
                put("state", m.state.name.lowercase())
                put("bedAt", minute(m.bedMin)); put("asleepAt", minute(sc.asleepMin))
                put("sleepMinutes", m.sleepMinutes); put("latencyMinutes", m.latency); put("nightMotionPerHour", rh.nightMotion)
            })
            put("morningColor", m.firstMood?.let { MoodPalette.hex(it) })
            put("rhythmColors", JsonArray(rh.positions.map { pt -> pt?.let { JsonPrimitive(MoodPalette.hex(it)) } ?: JsonNull }))
            put("steps", p.steps)
            put("places", JsonArray(p.places.map { (place, minutes) ->
                buildJsonObject {
                    put("provinceCode", place?.provinceCode); put("province", place?.province ?: StayRow.ABROAD)
                    put("districtCode", place?.districtCode); put("district", place?.district); put("minutes", minutes)
                }
            }))
            put("travelMinutes", p.travelMinutes)
            put("screen", buildJsonObject {
                put("afterBedMinutes", sc.a); put("offToAsleepMinutes", sc.k); put("looked", sc.looked); put("why", sc.why)
            })
            put("access", buildJsonObject { put("usage", access.usage); put("health", JsonArray(access.health.map { JsonPrimitive(it.name) })) })
        }
    }

    /** Every field but the retired ones (tracking.md section 1, "Kaldırılan hazır alan"): the bridge never sees those. */
    private suspend fun visibleTrackers() = db.trackerDao().getAll().filter { it.builtinKey !in Builtins.RETIRED }

    private suspend fun trackers(): String = JsonObject(mapOf("trackers" to JsonArray(visibleTrackers().map { t ->
        buildJsonObject { put("id", t.id); put("name", t.name); put("type", t.type.name); put("builtinKey", t.builtinKey); put("unit", t.unit.ifEmpty { null }) }
    }))).toString()

    private suspend fun foods(): String = buildJsonObject {
        put("version", repo.catalog.version)
        put("foods", JsonArray(repo.foods().map { f ->
            buildJsonObject {
                put("key", f.key); put("userFoodId", f.userFoodId); put("name", f.name)
                put("aliases", JsonArray(f.aliases.map { JsonPrimitive(it) })); put("category", f.category); put("kcalPer100g", f.kcalPer100g)
                put("estimated", f.estimated); put("edited", f.edited)
                put("units", JsonArray(f.units.map { u -> buildJsonObject { put("unit", u.unit); put("grams", u.grams); put("kcalPerUnit", u.kcalPerUnit); put("default", u.default) } }))
            }
        }))
    }.toString()

    private fun <T> enc(s: KSerializer<T>, v: T, table: String? = null): JsonObject {
        val o = json.encodeToJsonElement(s, v).jsonObject
        return if (table == null) o else JsonObject(o + ("table" to JsonPrimitive(table)))
    }

    private fun dayOfMinute(m: Long) = Math.floorDiv(m, 1440L)
    private fun dayOfUtc(ms: Long, offsetMin: Int?) = Math.floorDiv(ms + (offsetMin ?: 0) * 60_000L, 86_400_000L)

    /** Every record of one tracker whose day is in [from, to] (epoch days), each with its table; meal items with their sessions. */
    private suspend fun records(trackerId: Long, from: Long, to: Long): String {
        require(to >= from && to - from + 1 <= cfg.bridgeMaxRangeDays) { "range must be 1-${cfg.bridgeMaxRangeDays} days" }
        require(visibleTrackers().any { it.id == trackerId }) { "no tracker $trackerId" }
        val inRange = { d: Long -> d in from..to }
        val out = ArrayList<JsonElement>()
        val sessions = db.sessionDao().getAll(trackerId).filter { s -> (s.startAt ?: s.endAt)?.let { inRange(dayOfMinute(it)) } == true }
        sessions.forEach { out += enc(Session.serializer(), it, "sessions") }
        sessions.forEach { s -> db.mealItemDao().forSession(s.id).forEach { out += enc(MealItem.serializer(), it, "meal_items") } }
        db.moodDao().getAll(trackerId).filter { inRange(it.epochDay.toLong()) }.forEach { out += enc(MoodEntry.serializer(), it, "mood_entries") }
        db.instantDao().getAll(trackerId).filter { inRange(dayOfMinute(it.at)) }.forEach { out += enc(InstantEntry.serializer(), it, "instant_entries") }
        db.dayEntryDao().getAll(trackerId).filter { inRange(it.epochDay.toLong()) }.forEach { out += enc(DayEntry.serializer(), it, "day_entries") }
        db.locationDao().getAll(trackerId).filter { inRange(it.epochDay.toLong()) }.forEach { out += enc(LocationDay.serializer(), it, "location_days") }
        db.passiveDao().getAll(trackerId).filter { inRange(dayOfUtc(it.startUtc, it.zoneOffsetMin)) }.forEach { out += enc(PassiveSample.serializer(), it, "passive_samples") }
        db.placeStayDao().getAll(trackerId).filter { inRange(dayOfUtc(it.startUtc, it.zoneOffsetMin)) }.forEach { out += enc(PlaceStay.serializer(), it, "place_stays") }
        db.passiveOverrideDao().getAll(trackerId).filter { o -> (o.epochDay?.toLong() ?: o.startAt?.let { dayOfMinute(it) })?.let(inRange) == true }
            .forEach { out += enc(PassiveOverride.serializer(), it, "passive_overrides") }
        return JsonObject(mapOf("records" to JsonArray(out))).toString()
    }

    /**
     * The day summary (`get_day`) from what İz stores today: sessions that overlap the day (meal items and calories),
     * mood records, instant records (water, weight), daily values, place days. Passive daily totals join with their sources.
     */
    private suspend fun day(d: Long): String {
        val start = d * 1440; val end = start + 1440
        val trackers = visibleTrackers()
        val sessions = ArrayList<JsonElement>()
        var dayKcal = 0.0
        for (t in trackers.filter { it.type == TrackerType.SESSION || it.type == TrackerType.SLEEP }) {
            for (s in db.sessionDao().getAll(t.id)) {
                val a = s.startAt ?: s.endAt ?: continue
                val b = s.endAt ?: s.startAt!!
                if (a >= end || b < start) continue
                val items = db.mealItemDao().forSession(s.id)
                val kcal = items.sumOf { it.kcal }
                if (dayOfMinute(a) == d) dayKcal += kcal
                sessions += JsonObject(enc(Session.serializer(), s) + mapOf(
                    "tracker" to JsonPrimitive(t.name), "builtinKey" to JsonPrimitive(t.builtinKey),
                    "items" to JsonArray(items.map { enc(MealItem.serializer(), it) }), "kcal" to JsonPrimitive(round1(kcal)),
                ))
            }
        }
        val ids = trackers.map { it.id }
        return buildJsonObject {
            put("day", d)
            // the awake day dated d (tracking.md section 8): its first wake-up and the next bedtime or window end; null on a day no wake-up opens
            val awakeDays = AwakeDays(repo.allSleeps(), cfg.sleepRules, cfg.rhythm.wakeWindowHours)
            val awake = awakeDays.day(LocalDate.ofEpochDay(d))
            put("awakeFrom", awake?.from?.format(timeFormat))
            put("awakeTo", awake?.to?.format(timeFormat))
            relations?.let { make -> put("relations", dayRelations(LocalDate.ofEpochDay(d), make)) }
            put("sessions", JsonArray(sessions))
            put("kcal", round1(dayKcal))
            // a mood's day (tracking.md section 4): a v0.2 record (slot < 10) keeps its stored day; the others take the awake day of their time
            put("moods", JsonArray(ids.flatMap { db.moodDao().getAll(it) }.filter { m ->
                (if (m.slot < 10) m.epochDay.toLong() else awakeDays.dayOf(m.at.toLocalDateTimeFromMinutes()).toEpochDay()) == d
            }.map { enc(MoodEntry.serializer(), it) }))
            put("instants", JsonArray(ids.flatMap { db.instantDao().getAll(it) }.filter { dayOfMinute(it.at) == d }.map { e ->
                JsonObject(enc(InstantEntry.serializer(), e) + ("builtinKey" to JsonPrimitive(trackers.first { it.id == e.trackerId }.builtinKey)))
            }))
            put("values", JsonArray(ids.flatMap { db.dayEntryDao().getAll(it) }.filter { it.epochDay.toLong() == d }.map { enc(DayEntry.serializer(), it) }))
            put("places", JsonArray(ids.flatMap { db.locationDao().getAll(it) }.filter { it.epochDay.toLong() == d }.map { enc(LocationDay.serializer(), it) }))
            // the watch's sleep of the night that ends on the day
            val watch = repo.watchSleeps().filter { Instant.ofEpochMilli(it.endMs).atZone(zone()).toLocalDate() == LocalDate.ofEpochDay(d) }
            put("watchSleep", if (watch.isEmpty()) JsonNull else buildJsonObject {
                put("sleepMinutes", HealthRules.sleepMinutes(watch))
                put("records", JsonArray(watch.map { w -> buildJsonObject { put("id", w.id); put("startUtc", w.startMs); put("endUtc", w.endMs) } }))
            })
            // the day's passive totals; null when no coverage reaches the day ("yok", not 0)
            put("passive", buildJsonObject {
                for (kind in listOf("screen_on", "unlock", "notifications", "steps")) {
                    val p = repo.passiveDays(kind, LocalDate.ofEpochDay(d), LocalDate.ofEpochDay(d), zone()).single()
                    put(kind, buildJsonObject { put("source", p.source); put("value", p.value); put("addedBy", p.addedBy) })
                }
            })
        }.toString()
    }

    private fun round1(v: Double) = Math.round(v * 10) / 10.0

    private suspend fun rowObject(table: String, id: Long): JsonObject? = when (table) {
        "sessions" -> db.sessionDao().get(id)?.let { enc(Session.serializer(), it) }
        "instant_entries" -> db.instantDao().get(id)?.let { enc(InstantEntry.serializer(), it) }
        "day_entries" -> db.dayEntryDao().byId(id)?.let { enc(DayEntry.serializer(), it) }
        "location_days" -> db.locationDao().byId(id)?.let { enc(LocationDay.serializer(), it) }
        "meal_items" -> db.mealItemDao().get(id)?.let { enc(MealItem.serializer(), it) }
        "user_foods" -> db.userFoodDao().get(id)?.let { enc(UserFood.serializer(), it) }
        "profile" -> db.profileDao().get()?.takeIf { id == Profile.ID }?.let { enc(Profile.serializer(), it) }
        // a retired field's correction is as absent: not read, edited or deleted through the bridge
        "passive_overrides" -> db.passiveOverrideDao().byId(id)?.takeIf { o -> visibleTrackers().any { it.id == o.trackerId } }?.let { enc(PassiveOverride.serializer(), it) }
        else -> throw IllegalArgumentException("table $table is not writable through the bridge")
    }

    /** The `row` answer: the row and a session's meal items in position order; null when there is no such row. */
    private suspend fun rowWithChildren(table: String, id: Long): JsonObject? {
        val r = rowObject(table, id) ?: return null
        val children = if (table == "sessions") mapOf("meal_items" to JsonArray(db.mealItemDao().forSession(id).map { enc(MealItem.serializer(), it) })) else emptyMap()
        return JsonObject(mapOf("row" to r, "children" to JsonObject(children)))
    }

    private suspend fun row(table: String, id: Long): String =
        (rowWithChildren(table, id) ?: JsonObject(mapOf("row" to JsonNull, "children" to JsonObject(emptyMap())))).toString()

    /** The stored outcome of a request ([read] has already waited for writes still being applied). */
    private suspend fun result(requestId: String): String =
        (resultOf(requestId) ?: throw IllegalArgumentException("no such request")).toString()

    // ================= writes =================

    suspend fun write(path: String, body: String) {
        when (path.trim('/')) {
            "apply" -> apply(body)
            "restore" -> {
                val file = try { Backup.parse(body) } catch (e: Exception) { throw IllegalArgumentException("not a backup: ${e.message}") }
                repo.restoreBackup(file)
            }
            // the v0.2 cleanup (tracking.md section 1): only IzBridge.exe cleanup-v02 and restore-trackers write these
            "cleanup" -> gate.withLock { v02.delete(body) }
            "restore-trackers" -> gate.withLock { v02.restoreTrackers(body) }
            // IzBridge.exe phone pair: host, port and key through stdin, never a command line
            "pair" -> (pairing ?: throw IllegalArgumentException("no tailnet pairing in this build")).pair(body)
            else -> throw IllegalArgumentException("unknown write path $path")
        }
    }

    // ================= the tailnet round (claude-bridge.md section 7) =================

    /** One op of a round, applied like `apply`; its stored outcome as the round's `results` carry it. */
    suspend fun applyOp(op: JsonObject): JsonObject {
        val id = op.str("requestId")
        try { apply(op.toString()) } catch (e: Exception) {
            return buildJsonObject { put("requestId", id); put("result", "rejected"); put("rowId", null as Long?); put("message", e.message?.take(160)) }
        }
        return id?.let { resultOf(it) } ?: buildJsonObject { put("requestId", id); put("result", "rejected"); put("rowId", null as Long?); put("message", "no outcome") }
    }

    /** The outcome of a request as `result` reads it, or null when bridge_log does not know it. */
    suspend fun resultOf(requestId: String): JsonObject? = db.bridgeLogDao().get(requestId)?.let { log ->
        buildJsonObject { put("requestId", log.requestId); put("result", log.result); put("rowId", log.rowId); put("message", log.message) }
    }

    /** The `foods` answer: the catalog merged with the user's rows (the round's `catalog`). */
    suspend fun foodsJson(): String = foods()

    /** The `day` answer of one epoch day (the round's `days`). */
    suspend fun dayJson(d: Long): String = day(d)

    /** The `status` part the backup export carries, computed now; null without the status computation. */
    suspend fun statusPart(): JsonObject? {
        val part = status ?: return null
        return try { part.json(nowLocal().toLocalDate(), clock()) }
        catch (e: Exception) { buildJsonObject { put("error", "status_failed"); put("cause", e.javaClass.simpleName) } }
    }

    private class Rejected(message: String) : Exception(message)
    private class Conflict(message: String = "çakışma: kayıt değişti") : Exception(message)

    private suspend fun apply(body: String) {
        val req = json.parseToJsonElement(body).jsonObject
        val requestId = req.str("requestId") ?: throw IllegalArgumentException("no requestId")
        require(UUID_PATTERN.matches(requestId)) { "request id must be a UUID" }
        val table = req.str("table") ?: ""
        val touched = HashSet<Long>()
        gate.withLock {
            if (db.bridgeLogDao().get(requestId) != null) return
            // the work and its "applied" entry commit together; a refusal rolls the work back and is logged on its own
            val refusal: Triple<String, Long?, String?>? = try {
                db.withTransaction {
                    // a tailnet edit: the row must still be the one its operation backup holds (section 7, "Telefonda denetim")
                    (req["expectedBefore"] as? JsonObject)?.let { expected ->
                        if (req.str("op") == "update" || req.str("op") == "delete") {
                            val now = rowWithChildren(table, req.long("rowId"))
                            if (now != null && !SyncRules.sameRow(expected, now)) throw Conflict()
                        }
                    }
                    val id = when (req.str("op")) {
                        "insert" -> insert(table, req.obj("values"), req["children"] as? JsonObject, touched)
                        "update" -> update(table, req.long("rowId"), req.long("expectedUpdatedAt"), req.obj("values"), touched)
                        "delete" -> delete(table, req.long("rowId"), req.long("expectedUpdatedAt"), touched)
                        "restore" -> restore(table, req.obj("values"), req["children"] as? JsonObject, touched)
                        else -> throw Rejected("unknown op ${req.str("op")}")
                    }
                    db.bridgeLogDao().insert(BridgeLog(requestId, clock(), table, id, "applied", null))
                }
                null
            } catch (e: Conflict) { Triple("conflict", req.longOrNull("rowId"), e.message) }
            catch (e: Rejected) { Triple("rejected", req.longOrNull("rowId"), e.message) }
            catch (e: SerializationException) { Triple("rejected", req.longOrNull("rowId"), "bad values: ${e.message?.take(160)}") }
            catch (e: IllegalArgumentException) { Triple("rejected", req.longOrNull("rowId"), e.message) }
            catch (e: SQLiteConstraintException) { Triple("rejected", req.longOrNull("rowId"), "constraint: ${e.message?.take(160)}") }
            // anything else still gets an outcome the bridge can read
            catch (e: Exception) { Triple("rejected", req.longOrNull("rowId"), "${e.javaClass.simpleName}: ${e.message?.take(160)}") }
            if (refusal != null) {
                touched.clear()
                db.bridgeLogDao().insert(BridgeLog(requestId, clock(), table, refusal.second, refusal.first, refusal.third))
            }
        }
        if (touched.isNotEmpty()) repo.changedByBridge(touched)
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.longOrNull(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.long(k: String): Long = longOrNull(k) ?: throw Rejected("$k is needed")
    private fun JsonObject.obj(k: String) = this[k] as? JsonObject ?: throw Rejected("$k is needed")

    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    /** The request's values made decodable: times as epoch minutes, choices and places packed; server-owned keys dropped. */
    private fun normalize(values: JsonObject, drop: Set<String>): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        for ((k, v) in values) {
            if (k in drop) continue
            out[k] = when {
                k in TIME_KEYS && v is JsonPrimitive && v.isString ->
                    JsonPrimitive(runCatching { LocalDateTime.parse(v.content, timeFormat).toEpochMinutes() }.getOrElse { throw Rejected("$k: time ${v.content} is not yyyy-MM-ddTHH:mm") })
                k == "places" && v is JsonArray -> JsonPrimitive(v.map { it.jsonPrimitive.content }.joinToString(LIST_SEPARATOR))
                else -> v
            }
        }
        (values["choices"] as? JsonArray)?.let { out["text"] = JsonPrimitive(it.map { c -> c.jsonPrimitive.content }.joinToString(LIST_SEPARATOR)); out.remove("choices") }
        return JsonObject(out)
    }

    private fun addedBy(values: JsonObject, insert: Boolean): String {
        val a = values.str("addedBy")
        return when {
            insert -> ADDED_BY_CLAUDE
            a == null -> throw Rejected("addedBy must be user, claude or system")
            a in setOf(ADDED_BY_USER, ADDED_BY_CLAUDE, ADDED_BY_SYSTEM) -> a
            else -> throw Rejected("addedBy $a")
        }
    }

    private fun stamp(old: Long? = null) = maxOf(clock(), (old ?: 0) + 1)

    /** A field a write may name: a retired one is as absent (no path writes its rows). */
    private suspend fun tracker(id: Long): Tracker = db.trackerDao().get(id)?.takeIf { it.builtinKey !in Builtins.RETIRED } ?: throw Rejected("no tracker $id")

    private suspend fun insert(table: String, values: JsonObject, children: JsonObject?, touched: MutableSet<Long>): Long {
        val v = normalize(values, setOf("id", "updatedAt", "addedBy"))
        val now = stamp()
        return when (table) {
            "sessions" -> {
                val s = json.decodeFromJsonElement(Session.serializer(), v).copy(source = Session.SOURCE_MANUAL, externalId = null, addedBy = ADDED_BY_CLAUDE, updatedAt = now)
                val t = checkSession(s)
                val items = (children?.get("meal_items") as? JsonArray).orEmpty()
                if (items.isNotEmpty() && t.builtinKey != BuiltinKey.MEAL) throw Rejected("meal items belong to the meal field")
                val id = db.sessionDao().insert(s)
                items.forEachIndexed { i, e -> insertMealItem(e.jsonObject, id, i, now) }
                touched += t.id; id
            }
            "meal_items" -> {
                val sessionId = v.long("sessionId")
                val s = db.sessionDao().get(sessionId) ?: throw Rejected("no session $sessionId")
                if (tracker(s.trackerId).builtinKey != BuiltinKey.MEAL) throw Rejected("session $sessionId is not a meal")
                insertMealItem(v, sessionId, db.mealItemDao().forSession(sessionId).size, now)
            }
            "instant_entries" -> {
                val e = json.decodeFromJsonElement(InstantEntry.serializer(), v).copy(addedBy = ADDED_BY_CLAUDE, updatedAt = now)
                checkInstant(e); db.instantDao().insert(e)
            }
            "day_entries" -> {
                val e = json.decodeFromJsonElement(DayEntry.serializer(), v).copy(addedBy = ADDED_BY_CLAUDE, updatedAt = now)
                checkDayEntry(e)
                if (db.dayEntryDao().get(e.trackerId, e.epochDay) != null) throw Conflict("çakışma: o günün kaydı var")
                db.dayEntryDao().upsert(e)
            }
            "location_days" -> {
                val e = json.decodeFromJsonElement(LocationDay.serializer(), v).copy(addedBy = ADDED_BY_CLAUDE, updatedAt = now)
                checkLocation(e)
                if (db.locationDao().get(e.trackerId, e.epochDay) != null) throw Conflict("çakışma: o günün kaydı var")
                db.locationDao().upsert(e)
            }
            "user_foods" -> {
                val f = json.decodeFromJsonElement(UserFood.serializer(), v).copy(addedBy = ADDED_BY_CLAUDE, updatedAt = now)
                checkUserFood(f)
                if (f.baseKey != null && db.userFoodDao().forBase(f.baseKey) != null) throw Conflict("çakışma: bu yemeğin düzenlemesi var")
                db.userFoodDao().insert(f)
            }
            "profile" -> {
                if (db.profileDao().get() != null) throw Conflict("çakışma: profil var")
                val p = json.decodeFromJsonElement(Profile.serializer(), v).copy(id = Profile.ID, updatedAt = now)
                checkProfile(p); db.profileDao().put(p); Profile.ID
            }
            "passive_overrides" -> {
                val o = json.decodeFromJsonElement(PassiveOverride.serializer(), v).copy(addedBy = ADDED_BY_CLAUDE, updatedAt = now)
                checkOverride(o)
                if (db.passiveOverrideDao().forTarget(o.trackerId, o.kind, o.epochDay, o.externalId) != null) throw Conflict("çakışma: bu değerin düzeltmesi var")
                db.passiveOverrideDao().put(o)
            }
            else -> throw Rejected("table $table is not writable through the bridge")
        }
    }

    /** A meal item from the bridge: the food, unit and quantity (and written grams) are Claude's; grams and kcal are computed here. */
    private suspend fun insertMealItem(o: JsonObject, sessionId: Long, position: Int, now: Long): Long {
        val line = mealLine(o.str("foodKey"), o.longOrNull("userFoodId"), o.str("unit"), (o["quantity"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
            (o["grams"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull())
        return db.mealItemDao().insert(MealItem(
            sessionId = sessionId, position = position, foodKey = line.first.key, userFoodId = line.first.userFoodId, name = line.first.name,
            unit = line.second.unit, quantity = line.second.quantity, grams = line.second.grams, kcal = line.second.kcal, kcalPer100g = line.second.kcalPer100g,
            gramsEdited = line.second.gramsEdited, catalogVersion = if (line.first.key != null) repo.catalog.version else null,
            note = o.str("note"), addedBy = ADDED_BY_CLAUDE, updatedAt = now,
        ))
    }

    private suspend fun mealLine(foodKey: String?, userFoodId: Long?, unit: String?, quantity: Double?, grams: Double?): Pair<Food, MealLine> {
        if ((foodKey == null) == (userFoodId == null)) throw Rejected("a meal item names exactly one of foodKey, userFoodId")
        val food = repo.foods().firstOrNull { if (foodKey != null) it.key == foodKey else it.userFoodId == userFoodId && it.key == null }
            ?: throw Rejected("food ${foodKey ?: userFoodId} is not in the catalog")
        return when (val r = MealCalc.line(food, unit ?: "", quantity ?: 0.0, grams)) {
            is MealCalc.Ok -> food to r.line
            is MealCalc.Invalid -> throw Rejected(r.reason)
        }
    }

    /** The watch's records are Health Connect's: they change through `passive_overrides` (correct_passive), never in place. */
    private suspend fun refuseSourceRows(table: String, rowId: Long) {
        if (table == "sessions" && db.sessionDao().get(rowId)?.source == SOURCE_HEALTH_CONNECT)
            throw Rejected("a Health Connect record is corrected through passive_overrides (watch_sleep), not edited")
    }

    private suspend fun update(table: String, rowId: Long, expected: Long, values: JsonObject, touched: MutableSet<Long>): Long {
        refuseSourceRows(table, rowId)
        // set_profile always updates row 1; before the first profile there is no row and the update creates it
        if (table == "profile" && rowId == Profile.ID && db.profileDao().get() == null) return insert(table, values, null, touched)
        val old = rowObject(table, rowId) ?: throw Rejected("no such row")
        if (old["updatedAt"]?.jsonPrimitive?.longOrNull != expected) throw Conflict()
        val v = normalize(values, setOf("id", "updatedAt", "trackerId", "sessionId"))
        if (v.containsKey("addedBy")) addedBy(v, insert = false)
        val merged = JsonObject(old + v + ("updatedAt" to JsonPrimitive(stamp(expected))))
        when (table) {
            "sessions" -> {
                val s = json.decodeFromJsonElement(Session.serializer(), merged)
                touched += checkSession(s, allowOpen = true).id; db.sessionDao().update(s)
            }
            "instant_entries" -> json.decodeFromJsonElement(InstantEntry.serializer(), merged).let { checkInstant(it); db.instantDao().update(it) }
            "day_entries" -> json.decodeFromJsonElement(DayEntry.serializer(), merged).let { checkDayEntry(it); db.dayEntryDao().upsert(it) }
            "location_days" -> json.decodeFromJsonElement(LocationDay.serializer(), merged).let { checkLocation(it); db.locationDao().upsert(it) }
            "meal_items" -> {
                val m = json.decodeFromJsonElement(MealItem.serializer(), merged)
                // grams and kcal are computed again from the food (claude-bridge.md section 4)
                // written grams: as the request says (an undo sends the old flag back), else when it sends grams
                val written = if (values.containsKey("gramsEdited")) m.gramsEdited else m.gramsEdited || values.containsKey("grams")
                val line = mealLine(m.foodKey, if (m.foodKey == null) m.userFoodId else null, m.unit, m.quantity, if (written) m.grams else null)
                db.mealItemDao().update(m.copy(grams = line.second.grams, kcal = line.second.kcal, kcalPer100g = line.second.kcalPer100g, gramsEdited = line.second.gramsEdited))
            }
            "user_foods" -> json.decodeFromJsonElement(UserFood.serializer(), merged).let { checkUserFood(it); db.userFoodDao().update(it) }
            "profile" -> json.decodeFromJsonElement(Profile.serializer(), merged).let { checkProfile(it); db.profileDao().put(it) }
            "passive_overrides" -> json.decodeFromJsonElement(PassiveOverride.serializer(), merged).let { checkOverride(it); db.passiveOverrideDao().update(it) }
            else -> throw Rejected("table $table is not writable through the bridge")
        }
        return rowId
    }

    private suspend fun delete(table: String, rowId: Long, expected: Long, touched: MutableSet<Long>): Long {
        refuseSourceRows(table, rowId)
        val old = rowObject(table, rowId) ?: throw Rejected("no such row")
        if (old["updatedAt"]?.jsonPrimitive?.longOrNull != expected) throw Conflict()
        when (table) {
            "sessions" -> db.sessionDao().get(rowId)!!.let { touched += it.trackerId; db.sessionDao().delete(it) }   // meal items cascade
            "instant_entries" -> db.instantDao().delete(db.instantDao().get(rowId)!!)
            "day_entries" -> db.dayEntryDao().byId(rowId)!!.let { db.dayEntryDao().delete(it.trackerId, it.epochDay) }
            "location_days" -> db.locationDao().byId(rowId)!!.let { db.locationDao().delete(it.trackerId, it.epochDay) }
            "meal_items" -> db.mealItemDao().delete(db.mealItemDao().get(rowId)!!)
            "user_foods" -> db.userFoodDao().delete(db.userFoodDao().get(rowId)!!)
            "profile" -> db.profileDao().deleteAll()
            "passive_overrides" -> db.passiveOverrideDao().delete(db.passiveOverrideDao().byId(rowId)!!)
            else -> throw Rejected("table $table is not writable through the bridge")
        }
        return rowId
    }

    /** Undo of a delete: the row with its own id (and a session's meal items) comes back as it was. */
    private suspend fun restore(table: String, values: JsonObject, children: JsonObject?, touched: MutableSet<Long>): Long {
        val id = values.long("id")
        if (rowObject(table, id) != null) throw Rejected("row exists")
        val v = normalize(values, emptySet())
        if (v.containsKey("addedBy")) addedBy(v, insert = false)
        val now = stamp()
        when (table) {
            "sessions" -> {
                val s = json.decodeFromJsonElement(Session.serializer(), v).copy(updatedAt = now)
                tracker(s.trackerId); db.sessionDao().insert(s); touched += s.trackerId
                (children?.get("meal_items") as? JsonArray).orEmpty().forEach { db.mealItemDao().insert(json.decodeFromJsonElement(MealItem.serializer(), it).copy(sessionId = s.id)) }
            }
            "instant_entries" -> db.instantDao().insert(json.decodeFromJsonElement(InstantEntry.serializer(), v).copy(updatedAt = now).also { tracker(it.trackerId) })
            "day_entries" -> db.dayEntryDao().upsert(json.decodeFromJsonElement(DayEntry.serializer(), v).copy(updatedAt = now).also { tracker(it.trackerId) })
            "location_days" -> db.locationDao().upsert(json.decodeFromJsonElement(LocationDay.serializer(), v).copy(updatedAt = now).also { tracker(it.trackerId) })
            "meal_items" -> db.mealItemDao().insert(json.decodeFromJsonElement(MealItem.serializer(), v).copy(updatedAt = now).also { db.sessionDao().get(it.sessionId) ?: throw Rejected("no session") })
            "user_foods" -> db.userFoodDao().insert(json.decodeFromJsonElement(UserFood.serializer(), v).copy(updatedAt = now))
            "profile" -> db.profileDao().put(json.decodeFromJsonElement(Profile.serializer(), v).copy(updatedAt = now))
            "passive_overrides" -> db.passiveOverrideDao().insertAll(listOf(json.decodeFromJsonElement(PassiveOverride.serializer(), v).copy(updatedAt = now).also { tracker(it.trackerId) }))
            else -> throw Rejected("table $table is not writable through the bridge")
        }
        return id
    }

    // ---------- the write rules (claude-bridge.md section 4 "Doğrulama"; ranges tracking.md section 1) ----------

    private fun checkNote(note: String?) { if (note != null && note.length > cfg.bridgeNoteMaxChars) throw Rejected("note longer than ${cfg.bridgeNoteMaxChars} characters") }

    /** A session field; start < end ≤ now; at most openLimitHours long (an edited session may stay open). */
    private suspend fun checkSession(s: Session, allowOpen: Boolean = false): Tracker {
        val t = tracker(s.trackerId)
        if (t.type != TrackerType.SESSION && t.type != TrackerType.SLEEP) throw Rejected("tracker ${t.id} is not a session field")
        checkNote(s.note)
        val a = s.startAt; val b = s.endAt
        if (!allowOpen && (a == null || b == null)) throw Rejected("start and end are needed")
        if (a != null && b != null) {
            if (a >= b) throw Rejected("start must be before end")
            if (b - a > repo.sessionLimits(t).openLimitMinutes) throw Rejected("longer than ${repo.sessionLimits(t).openLimitHours} hours")
        }
        if ((b ?: a ?: 0) > nowLocal().toEpochMinutes()) throw Rejected("end is in the future")
        return t
    }

    private suspend fun checkInstant(e: InstantEntry) {
        val t = tracker(e.trackerId)
        if (t.type != TrackerType.INSTANT) throw Rejected("tracker ${t.id} is not an instant field")
        checkNote(e.note)
        val v = e.value ?: throw Rejected("value is needed")
        when (t.builtinKey) {
            BuiltinKey.WATER -> if (v < 1 || v > 3000) throw Rejected("water must be 1-3000 ml")
            BuiltinKey.WEIGHT -> ProfileRules.weight(v)?.let { throw Rejected(it) }
        }
    }

    private suspend fun checkDayEntry(e: DayEntry) {
        val t = tracker(e.trackerId)
        checkNote(e.note)
        when (t.type) {
            TrackerType.NUMBER -> if (e.value == null) throw Rejected("value is needed")
            TrackerType.DURATION -> if (e.value == null || e.value < 0 || e.value > 1440) throw Rejected("minutes must be 0-1440")
            TrackerType.BOOLEAN -> if (e.value != 0.0 && e.value != 1.0) throw Rejected("value must be 0 or 1")
            TrackerType.RATING -> if (e.value == null || e.value < 0 || e.value > t.ratingMax) throw Rejected("rating must be 0-${t.ratingMax}")
            TrackerType.CHOICE -> {
                val picked = e.text.unpackList(); val options = t.choices.unpackList()
                if (picked.isEmpty() || !options.containsAll(picked) || (!t.multiChoice && picked.size > 1)) throw Rejected("choices must be among ${options.joinToString()}")
            }
            else -> throw Rejected("tracker ${t.id} is not a daily field")
        }
    }

    private suspend fun checkLocation(e: LocationDay) {
        val t = tracker(e.trackerId)
        if (t.type != TrackerType.LOCATION) throw Rejected("tracker ${t.id} is not a location field")
        checkNote(e.note)
        val places = e.placesPacked.unpackList()
        if (places.isEmpty() || places.any { it.isBlank() || it.length > PLACE_MAX }) throw Rejected("1 or more places, each 1-$PLACE_MAX characters")
    }

    private fun checkUserFood(f: UserFood) {
        val units = FoodCatalog.parseUnits(f.unitsJson)
        val raw = runCatching { json.parseToJsonElement(f.unitsJson).jsonArray.size }.getOrDefault(-1)
        when {
            f.name.isBlank() || f.category.isBlank() -> throw Rejected("name and category are needed")
            f.kcalPer100g != null && f.kcalPer100g !in FoodCatalog.KCAL_RANGE -> throw Rejected("kcal/100 g must be 0-900")
            units.isEmpty() || units.size != raw -> throw Rejected("units: grams 1-2000 or kcal per unit 0-5000")
            units.count { it.default } != 1 -> throw Rejected("exactly one default unit")
            units.any { (f.kcalPer100g == null || it.grams == null) && it.kcalPerUnit == null } -> throw Rejected("every unit needs grams with kcal/100 g, or kcal per unit")
        }
    }

    private fun checkProfile(p: Profile) {
        p.birthDate?.let { ProfileRules.birthDate(LocalDate.ofEpochDay(it), nowLocal().toLocalDate()) }?.let { throw Rejected(it) }
        p.heightCm?.let { ProfileRules.height(it) }?.let { throw Rejected(it) }
    }

    private suspend fun checkOverride(o: PassiveOverride) {
        tracker(o.trackerId)
        checkNote(o.note)
        val range = OVERRIDE_RANGES[o.kind]
        when {
            o.kind !in OVERRIDE_KINDS -> throw Rejected("${o.kind} cannot be corrected")
            o.kind in setOf("steps", "screen_on", "notifications") -> {
                if (o.epochDay == null || o.externalId != null) throw Rejected("a daily total names its day")
                if (o.hidden) throw Rejected("${o.kind} totals cannot be hidden")
                if (o.value == null || o.value !in range!!) throw Rejected("${o.kind} must be ${range!!.start.toLong()}-${range.endInclusive.toLong()}")
            }
            o.externalId == null -> throw Rejected("${o.kind} names its record")
            o.hidden -> {}
            else -> {
                val a = o.startAt; val b = o.endAt
                if (a == null || b == null || a >= b) throw Rejected("watch_sleep needs start before end")
                if (b - a > repo.config.sessionLimits(BuiltinKey.SLEEP).openLimitMinutes) throw Rejected("longer than the sleep limit")
            }
        }
    }

    companion object {
        /** Writes whose body is still being read or applied; a result read waits for them (see [result]). */
        val pendingWrites = AtomicInteger(0)
        /** One request at a time: the duplicate check and the work must not interleave. */
        private val gate = Mutex()
        const val RESULT_WAIT_MS = 10_000L
        const val PLACE_MAX = 100
        private val TIME_KEYS = setOf("startAt", "endAt", "at")
        /** tracking.md section 1, "Pasif verinin elle düzeltilmesi"; shared with the app ([PassiveValue]). */
        private val OVERRIDE_KINDS = PassiveValue.KINDS
        private val OVERRIDE_RANGES = PassiveValue.RANGES
    }
}

/** A request id: a UUID in its 8-4-4-4-12 form (.NET's "D" format, which the PC bridge writes and parses). */
internal val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
