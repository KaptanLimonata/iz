package io.github.kaptanlimonata.iz

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.backup.Csv
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.sync.KeyCipher
import io.github.kaptanlimonata.iz.sync.SyncConfig
import io.github.kaptanlimonata.iz.sync.SyncEngine
import io.github.kaptanlimonata.iz.sync.SyncPairing
import io.github.kaptanlimonata.iz.sync.SyncResponse
import io.github.kaptanlimonata.iz.sync.SyncStore
import io.github.kaptanlimonata.iz.sync.SyncTransport
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.UUID

/**
 * The PC bridge's phone entry with the Claude connection (claude-bridge.md section 7, "Claude bağlantısı İz'de"; D1's
 * contract): it applies a `duetRequest` once per id, answers the `duet` part (`open`, `funnel`, `url` unless the
 * round's `duetUrlSha256` is the address's, `lastAccessAt`, `request`). [known] false is a bridge from before D1.
 */
class DuetBridge(val inner: FakeBridge = FakeBridge()) : SyncTransport {
    var known = true
    var open = false
    var funnel = "off"
    var address: String? = null
    var lastAccess: Long? = null
    /** What the next applied request results in. */
    var result = "done"
    /** Overrides the answer's `url` once: "absent" leaves the field out; otherwise the element is written as it is. */
    var urlOnce: Any? = null
    /** Runs while the round is on its way (a tap in flight). */
    var duringPost: (() -> Unit)? = null
    val applied = LinkedHashMap<String, String>()
    /** Rounds refused with 400 for a malformed Duet field. */
    var malformed = 0
    val rounds get() = inner.rounds

    override fun post(url: String, key: String, gzipBody: ByteArray): SyncResponse {
        // D1 (PhoneSync.cs): a malformed duetRequest or duetUrlSha256 refuses the whole round with 400
        val body = Json.parseToJsonElement(java.util.zip.GZIPInputStream(gzipBody.inputStream()).readBytes().toString(Charsets.UTF_8)).jsonObject
        (body["duetRequest"] as? JsonObject)?.let { d ->
            val id = (d["id"] as? JsonPrimitive)?.content
            val want = (d["want"] as? JsonPrimitive)?.content
            if (id == null || runCatching { UUID.fromString(id).toString() == id.lowercase() }.getOrDefault(false).not() || want !in setOf("on", "off")) { malformed++; return SyncResponse(400, "") }
        }
        (body["duetUrlSha256"] as? JsonPrimitive)?.let { if (!Regex("^[0-9a-f]{64}$").matches(it.content)) { malformed++; return SyncResponse(400, "") } }
        val r = inner.post(url, key, gzipBody)
        duringPost?.invoke(); duringPost = null
        if (r.code != 200 || !known) return r
        val round = inner.rounds.last()
        val req = round["duetRequest"] as? JsonObject
        var reqOut: JsonElement = JsonNull
        if (req != null) {
            val id = req["id"]!!.jsonPrimitive.content
            val want = req["want"]!!.jsonPrimitive.content
            if (id !in applied) {
                applied[id] = result
                if (result == "done") { open = want == "on"; funnel = if (want == "on") "on" else "off" }
            }
            reqOut = buildJsonObject { put("id", id); put("result", applied[id]) }
        }
        val held = address.takeIf { open && funnel == "on" }
        val duet = buildJsonObject {
            put("open", open); put("funnel", funnel)
            when (val o = urlOnce) {
                "absent" -> {}
                is JsonElement -> put("url", o)
                null -> if (held == null) put("url", JsonNull) else if ((round["duetUrlSha256"] as? JsonPrimitive)?.content != sha(held)) put("url", held)
            }
            urlOnce = null
            put("lastAccessAt", lastAccess)
            put("request", reqOut)
        }
        return SyncResponse(200, JsonObject(Json.parseToJsonElement(r.body).jsonObject + ("duet" to duet)).toString())
    }

    companion object {
        fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

/**
 * D2, İz's side of the Claude connection (claude-bridge.md section 6, D2): the tap rides the round and falls with the
 * answer's `request.id`, waits through failed rounds, an old "on" expires and an old "off" still goes, a bridge without
 * the `duet` part drops the request as `unsupported`, the last tap counts, the address is kept, removed or left as the
 * answer says and its digest goes back, and the address is in none of the places that must not hold it.
 */
@RunWith(AndroidJUnit4::class)
class DuetSyncTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private lateinit var api: BridgeApi
    private lateinit var store: SyncStore
    private lateinit var dir: File
    private val bridge = DuetBridge()
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = LocalDateTime.of(2026, 12, 19, 20, 0)
    private var clock = 1_800_000_000_000L
    private val host = "pc-test.tailnet-test" + ".ts" + ".net"
    private val duetKey = UUID.randomUUID().toString().replace("-", "") + "AbCdEfGhIjK"
    private val address = "https://$host/mcp/$duetKey"
    private val hour = 3_600_000L

    private fun engine(cfg: SyncConfig = SyncConfig()) = SyncEngine(db, api, store, cfg, bridge, today = { now.toLocalDate() }, clock = { clock })

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(ctx.assets.open("foods.json").bufferedReader().readText()))
        repo.seedIfEmpty(); repo.ensureBuiltins()
        dir = File(ctx.cacheDir, "duet-test-" + UUID.randomUUID()).apply { mkdirs() }
        store = SyncStore(dir, PlainCipher())
        api = BridgeApi(db, repo, nowLocal = { now }, clock = { clock }, pairing = SyncPairing(store, clock = { clock }, extra = null) {})
        pair()
        bridge.address = address
    }

    @After fun close() { db.close(); dir.deleteRecursively() }

    private suspend fun pair() = api.write("pair", buildJsonObject { put("host", host); put("port", 8443); put("key", "k".repeat(43)) }.toString())
    /** A request id as İz makes it (a UUID; D1 refuses any other), named for the test. */
    private fun u(name: String) = UUID.nameUUIDFromBytes(name.toByteArray()).toString()
    private fun lastRound() = bridge.rounds.last()
    private fun sent(round: JsonObject) = (round["duetRequest"] as? JsonObject)?.let { it["id"]!!.jsonPrimitive.content to it["want"]!!.jsonPrimitive.content }

    @Test fun aTapRidesTheRoundAndFallsWithTheAnswersRequestId(): Unit = runBlocking {
        store.requestDuet("on", at = clock, id = u("r1"))
        assertTrue(engine().sync().ok)
        assertEquals(u("r1") to "on", sent(lastRound()))
        val s = store.state()
        assertNull(s.duetRequestId); assertNull(s.duetRequestWant); assertNull(s.duetRequestAt)
        assertEquals("done", s.duetResult); assertEquals(clock, s.duetResultAt)
        assertEquals(true, s.duetOpen); assertEquals("on", s.duetFunnel); assertEquals(clock, s.duetSeenAt)
        assertEquals(address, store.duetUrl())
        // the next round carries no request and the bridge applies nothing again
        clock += 60_000
        engine().sync()
        assertNull(sent(lastRound()))
        assertEquals(1, bridge.applied.size)
    }

    @Test fun aRequestWaitsThroughFailedRoundsWithTheSameId(): Unit = runBlocking {
        store.requestDuet("off", at = clock, id = u("r2"))
        bridge.inner.down = true
        assertFalse(engine().sync().ok)
        assertEquals(u("r2"), store.state().duetRequestId)
        bridge.inner.down = false; bridge.inner.code = 413
        assertFalse(engine().sync().ok)
        assertEquals(u("r2"), store.state().duetRequestId)
        assertEquals(u("r2") to "off", sent(lastRound()))
        bridge.inner.code = 200
        clock += 5 * 60_000
        assertTrue(engine().sync().ok)
        assertEquals(u("r2") to "off", sent(lastRound()))
        assertNull(store.state().duetRequestId); assertEquals("done", store.state().duetResult)
    }

    @Test fun anOldOnIsNotSentAndExpiresAnOldOffStillGoes(): Unit = runBlocking {
        val cfg = SyncConfig(duetRequestHours = 24)
        store.requestDuet("on", at = clock - 25 * hour, id = u("old-on"))
        assertTrue(engine(cfg).sync().ok)
        assertNull(sent(lastRound()))
        assertTrue(bridge.applied.isEmpty())
        assertEquals("expired", store.state().duetResult); assertNull(store.state().duetRequestId)
        // an "on" inside the window still goes
        store.requestDuet("on", at = clock - 23 * hour, id = u("young-on"))
        engine(cfg).sync()
        assertEquals(u("young-on") to "on", sent(lastRound()))
        // "off" never expires: closing late only closes
        store.requestDuet("off", at = clock - 200 * hour, id = u("old-off"))
        engine(cfg).sync()
        assertEquals(u("old-off") to "off", sent(lastRound()))
        assertEquals("done", store.state().duetResult)
    }

    @Test fun anOnExpiresEvenWhenTheRoundThenFails(): Unit = runBlocking {
        store.requestDuet("on", at = clock - 25 * hour, id = u("old-on"))
        bridge.inner.down = true
        engine(SyncConfig(duetRequestHours = 24)).sync()
        assertEquals("expired", store.state().duetResult); assertNull(store.state().duetRequestId)
    }

    @Test fun aBridgeWithoutTheDuetPartDropsTheRequestAsUnsupported(): Unit = runBlocking {
        bridge.known = false
        engine().sync()
        // no request, no part: nothing is marked
        assertNull(store.state().duetResult); assertNull(store.state().duetSeenAt)
        store.requestDuet("on", at = clock, id = u("r3"))
        assertTrue(engine().sync().ok)
        assertEquals(u("r3") to "on", sent(lastRound()))
        assertEquals("unsupported", store.state().duetResult); assertNull(store.state().duetRequestId); assertNull(store.state().duetSeenAt)
    }

    @Test fun theLastTapCountsAndATapInFlightIsNotDroppedByTheAnswerToTheOneBefore(): Unit = runBlocking {
        store.requestDuet("on", at = clock, id = u("first"))
        store.requestDuet("off", at = clock + 1000, id = u("second"))
        bridge.open = true; bridge.funnel = "on"
        engine().sync()
        assertEquals(u("second") to "off", sent(lastRound()))
        assertEquals(listOf(u("second")), bridge.applied.keys.toList())
        // a tap lands while the round with u("third") is on its way: the answer to u("third") leaves u("fourth") pending
        store.requestDuet("on", at = clock, id = u("third"))
        bridge.duringPost = { store.requestDuet("off", at = clock + 2000, id = u("fourth")) }
        engine().sync()
        assertEquals(u("fourth"), store.state().duetRequestId)
        assertNull(store.state().duetResult)
        // the same holds against a bridge without the duet part
        bridge.known = false
        store.requestDuet("on", at = clock, id = u("fifth"))
        bridge.duringPost = { store.requestDuet("off", at = clock + 3000, id = u("sixth")) }
        engine().sync()
        assertEquals(u("sixth"), store.state().duetRequestId)
    }

    @Test fun theAddressIsKeptRemovedOrLeftAsTheAnswerSays(): Unit = runBlocking {
        bridge.open = true; bridge.funnel = "on"
        engine().sync()
        assertEquals(address, store.duetUrl())
        assertNull(lastRound()["duetUrlSha256"])
        // the round sends the kept address's digest; the bridge then leaves the field out and İz keeps the address
        clock += 60_000
        engine().sync()
        assertEquals(DuetBridge.sha(address), lastRound()["duetUrlSha256"]!!.jsonPrimitive.content)
        assertEquals(store.duetUrlSha(), lastRound()["duetUrlSha256"]!!.jsonPrimitive.content)
        assertEquals(address, store.duetUrl())
        bridge.urlOnce = "absent"
        engine().sync()
        assertEquals(address, store.duetUrl())
        // a new key on the computer: the digest no longer matches and the new address comes
        val rotated = "https://$host/mcp/" + "Z".repeat(43)
        bridge.address = rotated
        engine().sync()
        assertEquals(rotated, store.duetUrl())
        // null removes it
        bridge.urlOnce = JsonNull
        engine().sync()
        assertNull(store.duetUrl())
        clock += 60_000
        engine().sync()
        assertNull(lastRound()["duetUrlSha256"])
    }

    @Test fun theDuetFactsComeWithEveryPartAndThePairingForgetsThem(): Unit = runBlocking {
        bridge.open = true; bridge.funnel = "unknown"; bridge.lastAccess = clock - hour
        engine().sync()
        var s = store.state()
        assertEquals(true, s.duetOpen); assertEquals("unknown", s.duetFunnel); assertEquals(clock - hour, s.duetLastAccessAt); assertEquals(clock, s.duetSeenAt)
        assertNull(store.duetUrl())
        bridge.funnel = "on"
        engine().sync()
        assertEquals(address, store.duetUrl())
        store.requestDuet("off", at = clock, id = u("kept"))
        pair()
        s = store.state()
        assertNull(store.duetUrl()); assertNull(s.duetOpen); assertNull(s.duetSeenAt); assertNull(s.duetRequestId); assertNull(s.duetLastAccessAt)
        engine().sync()
        api.write("pair", """{"unpair":true}""")
        assertNull(store.duetUrl()); assertNull(store.state().duetSeenAt)
    }

    @Test fun anAddressFileThatDoesNotOpenIsNoAddress(): Unit = runBlocking {
        bridge.open = true; bridge.funnel = "on"
        engine().sync()
        assertNotNull(store.duetUrl())
        val broken = object : KeyCipher {
            override fun encrypt(plain: ByteArray) = plain
            override fun decrypt(sealed: ByteArray): ByteArray = if (String(sealed).contains("/mcp/")) throw javax.crypto.AEADBadTagException("tag") else sealed
        }
        store = SyncStore(dir, broken)
        assertNull(store.duetUrl())
        clock += 60_000
        engine().sync()
        assertNull(lastRound()["duetUrlSha256"])
    }

    @Test fun theAddressIsNowhereItMustNotBe(): Unit = runBlocking {
        bridge.open = true; bridge.funnel = "on"
        engine().sync(); clock += 60_000; engine().sync()
        assertEquals(address, store.duetUrl())
        fun none(where: String, text: String) = assertFalse("the address is in $where", duetKey in text || "/mcp/" in text)
        none("sync-state.json", File(dir, SyncStore.STATE).readText())
        none("the pair read", api.read(Uri.parse("content://x/pair")))
        none("the status", store.status().toString())
        none("the JSON full backup", Backup.export(db))
        none("the provider's backup", api.read(Uri.parse("content://x/backup")))
        for (t in repo.allTrackers()) none("the CSV of ${t.name}", Csv.export(db, t))
        // what the bridge gets (its copy and so its MCP answers) is the round: the address is not in it
        for (r in bridge.rounds) none("a round", r.toString())
        val log = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("logcat -d")
            .let { pfd -> android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText() }
        assertFalse("the key is in logcat", duetKey in log)
    }

    @Test fun onlyValidDuetFieldsAreSent(): Unit = runBlocking {
        // a request that D1 would refuse (not a UUID, or a want other than on and off) never goes: the round still passes
        for ((id, want) in listOf("not-a-uuid" to "on", u("odd-want") to "maybe")) {
            store.requestDuet(want, at = clock, id = id)
            assertTrue(engine().sync().ok)
            assertNull(sent(lastRound()))
            assertNull(store.state().duetRequestId)
        }
        assertEquals(0, bridge.malformed)
        // the digest that goes is 64 lower-case hex digits
        bridge.open = true; bridge.funnel = "on"
        engine().sync(); clock += 60_000; engine().sync()
        assertTrue(Regex("^[0-9a-f]{64}$").matches(lastRound()["duetUrlSha256"]!!.jsonPrimitive.content))
        // a valid tap goes
        store.requestDuet("off", at = clock, id = u("valid"))
        assertTrue(engine().sync().ok)
        assertEquals(u("valid") to "off", sent(lastRound()))
        assertEquals(0, bridge.malformed)
    }
}
