package io.github.kaptanlimonata.iz

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.sync.KeyCipher
import io.github.kaptanlimonata.iz.sync.KeystoreCipher
import io.github.kaptanlimonata.iz.sync.SyncConfig
import io.github.kaptanlimonata.iz.sync.SyncEngine
import io.github.kaptanlimonata.iz.sync.SyncPairing
import io.github.kaptanlimonata.iz.sync.SyncResponse
import io.github.kaptanlimonata.iz.sync.SyncState
import io.github.kaptanlimonata.iz.sync.SyncStore
import io.github.kaptanlimonata.iz.sync.SyncTransport
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.zip.GZIPInputStream

/** Identity "encryption" for tests that are not about the Keystore. */
class PlainCipher : KeyCipher {
    override fun encrypt(plain: ByteArray) = plain
    override fun decrypt(sealed: ByteArray) = sealed
}

/**
 * The PC bridge's phone entry in memory (the contract of bridge/IzBridge/Core/PhoneSync.cs): it keeps the digest of
 * the last backup it received, hands out its queue until a round brings the results, and acks every result it sees.
 */
class FakeBridge : SyncTransport {
    val rounds = ArrayList<JsonObject>()
    val urls = ArrayList<String>()
    val keys = ArrayList<String>()
    val queue = ArrayList<JsonObject>()
    var sha: String? = null
    var catalogSha: String? = null
    var down = false
    var loseNextAnswer = false
    var code = 200

    override fun post(url: String, key: String, gzipBody: ByteArray): SyncResponse {
        urls += url; keys += key
        if (down) throw IOException("unreachable")
        val round = Json.parseToJsonElement(GZIPInputStream(gzipBody.inputStream()).readBytes().toString(Charsets.UTF_8)).jsonObject
        rounds += round
        if (code != 200) return SyncResponse(code, "")
        if (round["backup"] != null) sha = round["backupSha256"]!!.jsonPrimitive.content
        if (round["catalog"] != null) catalogSha = round["catalogSha256"]!!.jsonPrimitive.content
        val acked = round["results"]!!.jsonArray.map { it.jsonObject["requestId"]!!.jsonPrimitive.content }
        queue.removeAll { it["requestId"]!!.jsonPrimitive.content in acked }
        val answer = buildJsonObject {
            put("ops", JsonArray(queue.toList()))
            put("backupSha256", sha)
            put("ackedResults", JsonArray(acked.map { JsonPrimitive(it) }))
            put("catalogSha256", catalogSha)
        }
        if (loseNextAnswer) { loseNextAnswer = false; throw IOException("answer lost") }
        return SyncResponse(200, answer.toString())
    }
}

/**
 * T1, İz's side of the tailnet sync (architecture/claude-bridge.md section 7, slice T1 in section 6): pairing, the round,
 * expectedBefore, the results until acked, losing nothing while Tailscale is off, and no connection unpaired.
 */
@RunWith(AndroidJUnit4::class)
class SyncTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private lateinit var api: BridgeApi
    private lateinit var store: SyncStore
    private lateinit var dir: File
    private val bridge = FakeBridge()
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = LocalDateTime.of(2026, 12, 17, 20, 0)
    private var clock = 1_800_000_000_000L
    private var trialRounds = 0
    private val host = "pc-test.tailnet-test" + ".ts" + ".net"
    private val key = "k".repeat(43)

    private fun engine(cfg: SyncConfig = SyncConfig()) = SyncEngine(db, api, store, cfg, bridge, today = { now.toLocalDate() }, clock = { clock })

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(ctx.assets.open("foods.json").bufferedReader().readText()))
        repo.seedIfEmpty(); repo.ensureBuiltins()
        dir = File(ctx.cacheDir, "sync-test-" + UUID.randomUUID()).apply { mkdirs() }
        store = SyncStore(dir, PlainCipher())
        api = BridgeApi(db, repo, nowLocal = { now }, clock = { clock }, pairing = SyncPairing(store, clock = { clock }, extra = null) { trialRounds++ })
    }

    @After fun close() { db.close(); dir.deleteRecursively() }

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private suspend fun pair(h: String = host, port: Int = 8443, k: String = key) =
        api.write("pair", buildJsonObject { put("host", h); put("port", port); put("key", k) }.toString())
    private suspend fun pairState() = json(api.read(Uri.parse("content://x/pair")))
    private suspend fun waterId() = repo.allTrackers().single { it.builtinKey == "water" }.id
    private suspend fun addWater(ml: Double) = db.instantDao().insert(InstantEntry(trackerId = waterId(), at = 1000, value = ml, updatedAt = clock))
    private fun rid() = UUID.randomUUID().toString()

    @Test fun anUnpairedIzOpensNoConnection(): Unit = runBlocking {
        assertEquals(SyncState.UNPAIRED, store.status().state)
        assertFalse(engine().sync().ok)
        assertTrue(bridge.urls.isEmpty())
        assertFalse(json(api.read(Uri.parse("content://x/pair")))["paired"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test fun pairingTakesOnlyHttpsToATailnetNameAndAPortInRange(): Unit = runBlocking {
        for ((h, p) in listOf("10.0.2.2" to 47803, "pc.example.com" to 443, "http://$host" to 8443, host to 0, host to 70000)) {
            pair(h, p)
            assertFalse("$h:$p", pairState()["paired"]!!.jsonPrimitive.content.toBoolean())
            assertNotNull(pairState()["lastError"]!!.jsonPrimitive.contentOrNull)
        }
        pair(k = "short")
        assertFalse(pairState()["paired"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(0, trialRounds)
        pair()
        val s = pairState()
        assertTrue(s["paired"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(host, s["host"]!!.jsonPrimitive.content)
        assertEquals(8443L, s["port"]!!.jsonPrimitive.longOrNull)
        // the write clears the earlier round's state: whatever the bridge reads next is the trial round's
        assertNull(s["lastSyncAt"]!!.jsonPrimitive.contentOrNull)
        assertNull(s["lastError"]!!.jsonPrimitive.contentOrNull)
        assertEquals(1, trialRounds)
        assertEquals("https://$host:8443/phone/sync", store.target()!!.url)
        api.write("pair", """{"unpair":true}""")
        assertEquals(SyncState.UNPAIRED, store.status().state)
        assertFalse(File(dir, SyncStore.KEY).exists())
        assertFalse(engine().sync().ok)
        assertTrue(bridge.urls.isEmpty())
    }

    @Test fun theKeyIsNeitherInTheBackupNorInTheRound(): Unit = runBlocking {
        pair()
        addWater(250.0)
        assertTrue(engine().sync().ok)
        assertEquals(key, bridge.keys.single())
        assertFalse(Backup.export(db).contains(key))
        assertFalse(bridge.rounds.single().toString().contains(key))
        assertFalse(api.read(Uri.parse("content://x/backup")).contains(key))
        assertFalse(File(dir, SyncStore.STATE).readText().contains(key))
    }

    @Test fun theFirstRoundCarriesTheBackupAndTheNextOnlyTheStatusUntilTheDataChanges(): Unit = runBlocking {
        pair()
        assertTrue(engine().sync().ok)
        val first = bridge.rounds.last()
        assertNotNull(first["backup"])
        assertEquals(7, first["days"]!!.jsonArray.size)
        assertEquals((now.toLocalDate().toEpochDay() - 6..now.toLocalDate().toEpochDay()).toList(), first["days"]!!.jsonArray.map { it.jsonObject["day"]!!.jsonPrimitive.longOrNull })
        clock += 60_000
        assertTrue(engine().sync().ok)
        val second = bridge.rounds.last()
        assertNull(second["backup"])
        assertEquals(first["backupSha256"], second["backupSha256"])     // the same data gives the same digest
        assertEquals(clock, store.status().lastSyncAt)
        addWater(300.0)
        assertTrue(engine().sync().ok)
        assertNotNull(bridge.rounds.last()["backup"])
        assertTrue(bridge.rounds.last()["backupSha256"] != first["backupSha256"])
    }

    @Test fun theCatalogGoesWhenTheBridgeHasNotGotThisOne(): Unit = runBlocking {
        pair()
        assertTrue(engine().sync().ok)
        val first = bridge.rounds.last()
        val foods = first["catalog"]!!.jsonObject["foods"]!!.jsonArray
        assertTrue(foods.any { it.jsonObject["key"]?.jsonPrimitive?.contentOrNull == "makarna" })
        assertEquals(64, first["catalogSha256"]!!.jsonPrimitive.content.length)
        assertTrue(engine().sync().ok)
        assertNull(bridge.rounds.last()["catalog"])                          // the bridge has this one
        assertEquals(first["catalogSha256"], bridge.rounds.last()["catalogSha256"])
        // the user's own food changes the catalog: it goes again
        db.userFoodDao().insert(io.github.kaptanlimonata.iz.data.db.UserFood(name = "Ev böreği", category = "hamur_isi", kcalPer100g = 300.0,
            unitsJson = "[{\"unit\":\"dilim\",\"grams\":120,\"default\":true}]", updatedAt = clock))
        assertTrue(engine().sync().ok)
        val third = bridge.rounds.last()
        assertNotNull(third["catalog"])
        assertTrue(third["catalogSha256"] != first["catalogSha256"])
        assertTrue(third["catalog"].toString().contains("Ev böreği"))
    }

    @Test fun anEditAppliesOnlyWhenTheRowIsStillTheExpectedOne(): Unit = runBlocking {
        val id = addWater(250.0)
        val row = json(api.read(Uri.parse("content://x/row?table=instant_entries&id=$id")))
        val updatedAt = row["row"]!!.jsonObject["updatedAt"]!!.jsonPrimitive.longOrNull!!
        fun op(before: JsonObject) = buildJsonObject {
            put("requestId", rid()); put("op", "update"); put("table", "instant_entries"); put("rowId", id); put("expectedUpdatedAt", updatedAt)
            put("values", buildJsonObject { put("value", 400.0) }); put("expectedBefore", before)
        }
        val stale = JsonObject(row + ("row" to JsonObject(row["row"]!!.jsonObject + ("note" to JsonPrimitive("başka")))))
        val refused = api.applyOp(op(stale))
        assertEquals("conflict", refused["result"]!!.jsonPrimitive.content)
        assertEquals(250.0, db.instantDao().get(id)!!.value!!, 0.0)
        // the PC writes 250.0 back as 250: numbers compare by value
        val same = Json.parseToJsonElement(row.toString().replace("250.0", "250")).jsonObject
        assertEquals("applied", api.applyOp(op(same))["result"]!!.jsonPrimitive.content)
        assertEquals(400.0, db.instantDao().get(id)!!.value!!, 0.0)
    }

    private suspend fun queueWater(ml: Double): String {
        val requestId = rid()
        bridge.queue += buildJsonObject {
            put("requestId", requestId); put("op", "insert"); put("table", "instant_entries"); put("rowId", null as Long?); put("expectedUpdatedAt", null as Long?)
            put("values", buildJsonObject { put("trackerId", waterId()); put("at", "2026-12-17T08:00"); put("value", ml); put("note", ""); put("addedBy", "claude") })
        }
        return requestId
    }

    @Test fun anAppliedOpGoesAgainAtOnceWithItsResult(): Unit = runBlocking {
        pair()
        val requestId = queueWater(330.0)
        assertTrue(engine().sync().ok)
        assertEquals(1, db.instantDao().getAll(waterId()).count { it.value == 330.0 })
        assertTrue(bridge.queue.isEmpty())                                    // the result reached the bridge in the next round
        assertEquals(2, bridge.rounds.size)
        assertEquals(requestId, bridge.rounds[1]["results"]!!.jsonArray.single().jsonObject["requestId"]!!.jsonPrimitive.content)
        assertEquals("applied", bridge.rounds[1]["results"]!!.jsonArray.single().jsonObject["result"]!!.jsonPrimitive.content)
        assertTrue(store.status().pending.isEmpty())
    }

    @Test fun aLostAnswerSendsTheResultsAgainUntilTheyAreAcked(): Unit = runBlocking {
        pair()
        val requestId = queueWater(330.0)
        assertTrue(engine(SyncConfig(syncMaxRounds = 1)).sync().ok)          // the op is applied; its result waits
        assertEquals(listOf(requestId), store.status().pending)
        bridge.loseNextAnswer = true                                          // the bridge takes the result, its answer is lost
        assertFalse(engine(SyncConfig(syncMaxRounds = 1)).sync().ok)
        assertEquals(listOf(requestId), store.status().pending)              // not seen acked: still pending
        assertTrue(engine().sync().ok)
        assertTrue(store.status().pending.isEmpty())
        // the result went in the lost round and again in the next one
        assertEquals(listOf(0, 1, 1), bridge.rounds.map { it["results"]!!.jsonArray.size })
    }

    @Test fun theSameRequestIdInTwoRoundsIsAppliedOnce(): Unit = runBlocking {
        pair()
        val requestId = queueWater(330.0)
        assertTrue(engine(SyncConfig(syncMaxRounds = 1)).sync().ok)
        store.ack(listOf(requestId))                                          // İz lost its note of the result (killed in between)
        assertTrue(engine().sync().ok)                                        // the bridge hands the op out again
        assertEquals(listOf(0, 0, 1), bridge.rounds.map { it["results"]!!.jsonArray.size })
        assertEquals(1, db.instantDao().getAll(waterId()).count { it.value == 330.0 })
        assertEquals("applied", bridge.rounds.last()["results"]!!.jsonArray.single().jsonObject["result"]!!.jsonPrimitive.content)
        assertTrue(bridge.queue.isEmpty())
    }

    @Test fun whileTailscaleIsOffNothingIsLostAndTheFirstRoundAfterCarriesTheBackup(): Unit = runBlocking {
        pair()
        assertTrue(engine().sync().ok)
        val okAt = store.status().lastSyncAt
        bridge.down = true
        addWater(500.0)
        clock += 60_000
        val failed = engine().sync()
        assertFalse(failed.ok)
        assertEquals(okAt, store.status().lastSyncAt)
        assertNotNull(store.status().lastError)
        assertEquals(1, store.status().failures)
        assertEquals(1, db.instantDao().getAll(waterId()).count { it.value == 500.0 })
        bridge.down = false
        assertTrue(engine().sync().ok)
        val back = bridge.rounds.last()
        assertNotNull(back["backup"])
        assertTrue(back["backup"].toString().contains("500.0"))
        assertNull(store.status().lastError)
        assertEquals(0, store.status().failures)
    }

    @Test fun aRefusedKeyShowsAsRejectedAndTooBigARoundIsNotSent(): Unit = runBlocking {
        pair()
        bridge.code = 401
        assertFalse(engine().sync().ok)
        assertEquals(SyncState.REJECTED, store.status().state)
        bridge.code = 200
        val before = bridge.urls.size
        val big = engine(SyncConfig(syncMaxBytes = 10)).sync()
        assertFalse(big.ok)
        assertEquals(before, bridge.urls.size)
        assertTrue(store.status().lastError!!.isNotBlank())
        // a new pairing clears the refusal
        pair()
        assertEquals(SyncState.PAIRED, store.status().state)
    }

    @Test fun theKeystoreKeepsTheKeyAndABrokenFileMeansUnpaired(): Unit = runBlocking {
        val ks = SyncStore(dir, KeystoreCipher("iz-sync-test"))
        ks.pair(host, 8443, "https://$host:8443/phone/sync", key, at = clock)
        assertEquals(key, ks.key())
        assertFalse(File(dir, SyncStore.KEY).readBytes().toString(Charsets.ISO_8859_1).contains(key))
        File(dir, SyncStore.KEY).writeBytes(byteArrayOf(1, 2, 3))
        assertNull(ks.key())
        assertEquals(SyncState.UNPAIRED, ks.status().state)
    }
}
