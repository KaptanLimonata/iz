package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.sync.KeyCipher
import io.github.kaptanlimonata.iz.sync.SyncConfig
import io.github.kaptanlimonata.iz.sync.SyncOutcome
import io.github.kaptanlimonata.iz.sync.SyncStore
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The facts the computer-sync row and page are drawn from (design `app.js` `syncInfo`): when the phone was
 * paired, when the last round was tried and how it ended, when the next one goes; a version that moves with every
 * change; the stale threshold from tracking.json. A state file written before these fields existed still reads.
 */
class SyncStoreTest {
    private class Plain : KeyCipher {
        override fun encrypt(plain: ByteArray) = plain
        override fun decrypt(sealed: ByteArray) = sealed
    }

    private val dir: File = Files.createTempDirectory("sync-store").toFile()
    private val store = SyncStore(dir, Plain())
    private val host = "pc-test.tailnet-test" + ".ts" + ".net"

    @After fun clean() { dir.deleteRecursively() }

    @Test fun `a pairing records when it was made`() {
        store.pair(host, 8443, "https://$host:8443/phone/sync", "k".repeat(43), at = 1_800_000_000_000L)
        val s = store.status()
        assertEquals(1_800_000_000_000L, s.pairedAt)
        assertEquals(host, s.host)
        assertNull(s.lastTryAt); assertNull(s.lastOutcome); assertNull(s.nextTryAt)
    }

    @Test fun `a round's try is kept with its outcome and code, and a new pairing clears it`() {
        store.pair(host, 8443, "https://$host:8443/phone/sync", "k".repeat(43), at = 1L)
        store.tried(at = 50L, outcome = SyncOutcome.HTTP, code = 413)
        store.scheduled(at = 350L)
        var s = store.status()
        assertEquals(50L, s.lastTryAt); assertEquals(SyncOutcome.HTTP, s.lastOutcome); assertEquals(413, s.lastCode); assertEquals(350L, s.nextTryAt)
        store.pair(host, 8443, "https://$host:8443/phone/sync", "k".repeat(43), at = 900L)
        s = store.status()
        assertEquals(900L, s.pairedAt); assertNull(s.lastTryAt); assertNull(s.lastOutcome); assertNull(s.lastCode); assertNull(s.nextTryAt)
    }

    @Test fun `a state file from before these fields still reads`() {
        dir.mkdirs()
        File(dir, SyncStore.KEY).writeBytes("k".repeat(43).toByteArray())
        File(dir, SyncStore.STATE).writeText(
            """{"host":"$host","port":8443,"url":"https://$host:8443/phone/sync","lastSyncAt":1700,"lastError":null,"keyRejected":false,"bridgeSha":null,"bridgeCatalogSha":null,"pending":[],"failures":0}""",
        )
        val s = store.status()
        assertEquals(1700L, s.lastSyncAt)
        assertEquals(host, s.host)
        assertNull(s.pairedAt); assertNull(s.lastTryAt); assertNull(s.lastOutcome); assertNull(s.lastCode); assertNull(s.nextTryAt)
    }

    @Test fun `every change moves the version`() {
        val v0 = SyncStore.version.value
        store.update { it.copy(failures = 1) }
        val v1 = SyncStore.version.value
        store.tried(at = 2L, outcome = SyncOutcome.NET, code = null)
        assertTrue("$v0 < $v1 < ${SyncStore.version.value}", v0 < v1 && v1 < SyncStore.version.value)
    }

    @Test fun `the stale threshold is read from tracking json and range checked`() {
        val logs = mutableListOf<String>()
        assertEquals(36, TrackingConfig.parse("""{"bridge": {"syncStaleHours": 36}}""") { logs += it }.sync.syncStaleHours)
        assertTrue(logs.toString(), logs.isEmpty())
        assertEquals(SyncConfig().syncStaleHours, TrackingConfig.parse("""{"bridge": {"syncStaleHours": 721}}""") { logs += it }.sync.syncStaleHours)
        assertTrue(logs.toString(), logs.any { "syncStaleHours" in it })
        assertEquals(SyncConfig.STALE_RANGE, 1..720)
    }
}
