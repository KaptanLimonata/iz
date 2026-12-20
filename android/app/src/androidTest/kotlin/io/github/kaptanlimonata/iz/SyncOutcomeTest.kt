package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.sync.Sync
import io.github.kaptanlimonata.iz.sync.SyncConfig
import io.github.kaptanlimonata.iz.sync.SyncEngine
import io.github.kaptanlimonata.iz.sync.SyncOutcome
import io.github.kaptanlimonata.iz.sync.SyncPairing
import io.github.kaptanlimonata.iz.sync.SyncResponse
import io.github.kaptanlimonata.iz.sync.SyncRules
import io.github.kaptanlimonata.iz.sync.SyncStore
import io.github.kaptanlimonata.iz.sync.SyncTransport
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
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
import java.time.LocalDateTime
import java.util.UUID

/**
 * How each round ends, as the computer-sync page shows it (design `app.js` `syncInfo`): the time of the try and
 * its kind (ok, no connection, key refused, another refusal with its code, not sent or not readable), the pairing's
 * time, and the next try's time that the alarm was set for.
 */
@RunWith(AndroidJUnit4::class)
class SyncOutcomeTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private lateinit var api: BridgeApi
    private lateinit var store: SyncStore
    private lateinit var dir: File
    private val bridge = FakeBridge()
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = LocalDateTime.of(2026, 12, 17, 20, 0)
    private var clock = 1_800_000_000_000L
    private val host = "pc-test.tailnet-test" + ".ts" + ".net"

    private fun engine(cfg: SyncConfig = SyncConfig(), t: SyncTransport = bridge) =
        SyncEngine(db, api, store, cfg, t, today = { now.toLocalDate() }, clock = { clock })

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(ctx.assets.open("foods.json").bufferedReader().readText()))
        repo.seedIfEmpty(); repo.ensureBuiltins()
        dir = File(ctx.cacheDir, "sync-outcome-" + UUID.randomUUID()).apply { mkdirs() }
        store = SyncStore(dir, PlainCipher())
        api = BridgeApi(db, repo, nowLocal = { now }, clock = { clock }, pairing = SyncPairing(store, clock = { clock }, extra = null) {})
        api.write("pair", """{"host":"$host","port":8443,"key":"${"k".repeat(43)}"}""")
    }

    @After fun close() {
        db.close(); dir.deleteRecursively()
        Sync.store(ctx).unpair()
    }

    @Test fun thePairingKeepsItsTime() {
        val s = store.status()
        assertEquals(clock, s.pairedAt)
        assertNull(s.lastTryAt)
    }

    @Test fun aGoodRoundIsAnOkTry(): Unit = runBlocking {
        clock += 60_000
        assertTrue(engine().sync().ok)
        val s = store.status()
        assertEquals(clock, s.lastTryAt); assertEquals(SyncOutcome.OK, s.lastOutcome); assertNull(s.lastCode); assertEquals(clock, s.lastSyncAt)
    }

    @Test fun noConnectionIsANetTry(): Unit = runBlocking {
        bridge.down = true; clock += 60_000
        assertFalse(engine().sync().ok)
        val s = store.status()
        assertEquals(clock, s.lastTryAt); assertEquals(SyncOutcome.NET, s.lastOutcome); assertNull(s.lastCode)
    }

    @Test fun aRefusedKeyIsAKeyTry(): Unit = runBlocking {
        bridge.code = 401
        assertFalse(engine().sync().ok)
        assertEquals(SyncOutcome.KEY, store.status().lastOutcome); assertEquals(401, store.status().lastCode)
    }

    @Test fun anotherRefusalKeepsItsCode(): Unit = runBlocking {
        bridge.code = 413
        assertFalse(engine().sync().ok)
        assertEquals(SyncOutcome.HTTP, store.status().lastOutcome); assertEquals(413, store.status().lastCode)
    }

    @Test fun aRoundNotSentOrNotReadIsLocal(): Unit = runBlocking {
        assertFalse(engine(SyncConfig(syncMaxBytes = 10)).sync().ok)
        assertEquals(SyncOutcome.LOCAL, store.status().lastOutcome)
        clock += 1
        assertFalse(engine(t = object : SyncTransport { override fun post(url: String, key: String, gzipBody: ByteArray) = SyncResponse(200, "not json") }).sync().ok)
        assertEquals(SyncOutcome.LOCAL, store.status().lastOutcome); assertEquals(clock, store.status().lastTryAt)
    }

    /**
     * The next try is the time the alarm was set for: the real store, paired to a closed port on the emulator's host
     * address (the debug build's own target), fails with no connection and waits [SyncRules.retryMinutes].
     */
    @Test fun aFailedRoundKeepsTheNextTryTheAlarmWasSetFor(): Unit = runBlocking {
        val real = Sync.store(ctx)
        real.unpair()
        real.pair("10.0.2.2", 9, Sync.debugTarget!!("10.0.2.2", 9)!!, "k".repeat(43), at = System.currentTimeMillis())
        Sync.runAndReschedule(ctx)
        val s = real.status()
        assertEquals(SyncOutcome.NET, s.lastOutcome)
        val tried = s.lastTryAt ?: throw AssertionError("no try time")
        val wait = SyncRules.retryMinutes(s.failures, repo.config.sync) * 60_000L
        val next = s.nextTryAt
        assertNotNull(next)
        assertTrue("next $next, tried $tried, wait $wait", next!! - tried in wait..wait + 10_000)
    }
}
