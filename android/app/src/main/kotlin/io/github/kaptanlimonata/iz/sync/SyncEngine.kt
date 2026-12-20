package io.github.kaptanlimonata.iz.sync

import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.bridge.UUID_PATTERN
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.backup.BackupDump
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

data class SyncResponse(val code: Int, val body: String)

/** One POST of a round; the app's is [HttpsTransport], tests use the PC bridge's stand-in. Throws IOException when unreachable. */
interface SyncTransport {
    fun post(url: String, key: String, gzipBody: ByteArray): SyncResponse
}

/**
 * One sync (architecture/claude-bridge.md section 7, "Eşitleme turu"), the contract of the PC bridge's `PhoneSync.cs`:
 * the round carries the backup (or only its `status` when the bridge's digest is the data's), the last [SyncConfig.syncDays]
 * days' `day` answers, the results not yet acked and the food catalog when the bridge's digest of it is not this one's
 * (`catalog`, `catalogSha256`: the provider's `foods` answer, so `find_foods` and meal items work off the cable).
 * İz applies the answer's ops with the provider's apply path ([BridgeApi.applyOp]: validation, bridge_log, updatedAt and expectedBefore) and, when there were ops, goes again
 * at once with their results, at most [SyncConfig.syncMaxRounds] rounds. Unpaired, nothing is sent.
 */
class SyncEngine(
    private val db: IzDatabase,
    private val api: BridgeApi,
    private val store: SyncStore,
    private val cfg: SyncConfig,
    private val transport: SyncTransport,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    data class Outcome(val ok: Boolean, val rounds: Int, val error: String?)

    private val compact = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun sync(): Outcome = gate.withLock { syncLocked() }

    private suspend fun syncLocked(): Outcome {
        val target = store.target() ?: return Outcome(false, 0, "eşleştirilmedi")
        val key = store.key() ?: return Outcome(false, 0, "eşleştirilmedi")
        var rounds = 0
        while (true) {
            rounds++
            val r = try { round(target.url!!, key) } catch (e: IOException) { Result(false, e.message ?: e.javaClass.simpleName, false, SyncOutcome.NET) }
            val at = clock()
            if (!r.ok) {
                store.update { it.copy(lastError = r.error, failures = it.failures + 1) }
                store.tried(at, r.outcome, r.code)
                return Outcome(false, rounds, r.error)
            }
            store.update { it.copy(lastSyncAt = at, lastError = null, keyRejected = false, failures = 0) }
            store.tried(at, SyncOutcome.OK, null)
            if (!r.hadOps || rounds >= cfg.syncMaxRounds) return Outcome(true, rounds, null)
        }
    }

    /** A round's end; [outcome] and [code] are what the sync page shows of a failed one. */
    private data class Result(val ok: Boolean, val error: String?, val hadOps: Boolean, val outcome: SyncOutcome = SyncOutcome.OK, val code: Int? = null)

    private suspend fun round(url: String, key: String): Result {
        expireOldOn()
        dropMalformed()
        val dump: BackupDump = Backup.dump(db)
        val sha = SyncRules.digest(dump)
        val state = store.state()
        // the Claude connection (section 7, "Claude bağlantısı İz'de"): the pending tap and the kept address's digest
        val sentRequest = state.duetRequestId?.let { id -> state.duetRequestWant?.let { id to it } }
        val urlSha = store.duetUrlSha()
        val status = api.statusPart()
        val body = buildJsonObject {
            put("backupSha256", sha)
            if (state.bridgeSha == sha) { if (status != null) put("status", status) }
            else {
                val backup = compact.encodeToJsonElement(BackupDump.serializer(), dump).jsonObject
                put("backup", if (status == null) backup else JsonObject(backup + ("status" to status)))
            }
            val last = today().toEpochDay()
            put("days", JsonArray((last - cfg.syncDays + 1..last).map { Json.parseToJsonElement(api.dayJson(it)) }))
            put("results", JsonArray(state.pending.mapNotNull { api.resultOf(it) }))
            val foods = api.foodsJson()
            val catalogSha = SyncRules.sha256Hex(foods.toByteArray(Charsets.UTF_8))
            put("catalogSha256", catalogSha)
            if (state.bridgeCatalogSha != catalogSha) put("catalog", Json.parseToJsonElement(foods))
            sentRequest?.let { (id, want) -> put("duetRequest", buildJsonObject { put("id", id); put("want", want) }) }
            urlSha?.let { put("duetUrlSha256", it) }
        }
        val gz = gzip(body.toString().toByteArray(Charsets.UTF_8))
        if (gz.size > cfg.syncMaxBytes) return Result(false, "tur ${gz.size} bayt, sınır ${cfg.syncMaxBytes}; gönderilmedi", false, SyncOutcome.LOCAL)
        val res = transport.post(url, key, gz)
        if (res.code == 401) {
            store.update { it.copy(keyRejected = true) }
            return Result(false, "anahtar reddedildi (401); yeniden eşleştir", false, SyncOutcome.KEY, 401)
        }
        if (res.code != 200) return Result(false, "köprü ${res.code} döndü", false, SyncOutcome.HTTP, res.code)
        val answer = try { Json.parseToJsonElement(res.body).jsonObject } catch (e: Exception) { return Result(false, "köprünün cevabı okunamadı", false, SyncOutcome.LOCAL) }
        val acked = (answer["ackedResults"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val bridgeSha = (answer["backupSha256"] as? JsonPrimitive)?.contentOrNull
        val bridgeCatalogSha = (answer["catalogSha256"] as? JsonPrimitive)?.contentOrNull
        store.update { s -> s.copy(bridgeSha = bridgeSha, bridgeCatalogSha = bridgeCatalogSha, pending = s.pending.filterNot { it in acked }) }
        duetAnswer(answer["duet"], sentRequest?.first)
        val ops = (answer["ops"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        for (op in ops) {
            val result = api.applyOp(op)
            val id = result["requestId"]?.jsonPrimitive?.contentOrNull ?: continue
            store.update { s -> if (id in s.pending) s else s.copy(pending = s.pending + id) }
        }
        return Result(true, null, ops.isNotEmpty())
    }

    /**
     * Only an "on" expires: older than [SyncConfig.duetRequestHours] it is dropped before the body is built (so not
     * even a failed round sends it) and its result is `expired`; an "off" waits for as long as it takes.
     */
    private fun expireOldOn() {
        val limit = cfg.duetRequestHours * 3_600_000L
        val now = clock()
        store.update { s ->
            val at = s.duetRequestAt
            if (s.duetRequestId != null && s.duetRequestWant == "on" && at != null && now - at > limit) s.dropRequest("expired", now) else s
        }
    }

    /**
     * The bridge refuses a whole round whose `duetRequest` is not `{id: UUID, want: on|off}` (`PhoneSync.cs`), so a
     * request that could never be applied is dropped before the body is built, without a result. İz's own taps are
     * always valid ([Sync.duet] makes a UUID); this guards a state file written by hand or by an older build.
     */
    private fun dropMalformed() {
        store.update { s ->
            val id = s.duetRequestId ?: return@update s
            if (UUID_PATTERN.matches(id) && s.duetRequestWant in setOf("on", "off")) s
            else s.copy(duetRequestId = null, duetRequestWant = null, duetRequestAt = null)
        }
    }

    /**
     * The answer's `duet` part: the facts and the time it came; `url` absent keeps the address, `null` removes it, a
     * string replaces it; `request.id` equal to the pending request's drops it with its result. Without the part (a
     * bridge from before the Claude connection) the request this round carried is dropped as `unsupported`. Either
     * way only the request the round carried falls: a tap made while the round was on its way stays pending.
     */
    private fun duetAnswer(part: JsonElement?, sentId: String?) {
        val now = clock()
        val duet = part as? JsonObject
        if (duet == null) {
            if (sentId != null) store.update { s -> if (s.duetRequestId == sentId) s.dropRequest("unsupported", now) else s }
            return
        }
        when (val u = duet["url"]) {
            null -> {}
            is JsonNull -> store.setDuetUrl(null)
            is JsonPrimitive -> if (u.isString) store.setDuetUrl(u.content)
            else -> {}
        }
        val req = duet["request"] as? JsonObject
        val reqId = (req?.get("id") as? JsonPrimitive)?.contentOrNull
        val result = (req?.get("result") as? JsonPrimitive)?.contentOrNull
        store.update { s ->
            val facts = s.copy(
                duetOpen = (duet["open"] as? JsonPrimitive)?.booleanOrNull,
                duetFunnel = (duet["funnel"] as? JsonPrimitive)?.contentOrNull,
                duetLastAccessAt = (duet["lastAccessAt"] as? JsonPrimitive)?.longOrNull,
                duetSeenAt = now,
            )
            if (reqId != null && reqId == sentId && reqId == s.duetRequestId) facts.dropRequest(result ?: "done", now) else facts
        }
    }

    private fun SyncStore.State.dropRequest(result: String, at: Long) =
        copy(duetRequestId = null, duetRequestWant = null, duetRequestAt = null, duetResult = result, duetResultAt = at)

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    companion object {
        /** One sync at a time in the process: the alarm, the debounce and the foreground loop share it. */
        private val gate = Mutex()
    }
}
