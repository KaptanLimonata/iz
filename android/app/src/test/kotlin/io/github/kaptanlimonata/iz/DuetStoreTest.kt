package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.sync.KeyCipher
import io.github.kaptanlimonata.iz.sync.SyncStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * The Claude connection's facts in İz (claude-bridge.md section 7, "İz'de saklanan"): the address sealed in its own
 * file (`duet-url.bin`) and never in `sync-state.json` or the status; a file that does not open is no address; a tap
 * replaces the pending request and clears the last result; a new pairing and `unpair` forget the address and the facts.
 */
class DuetStoreTest {
    /** Not the Keystore, but not plain text either: the sealed file must not hold the address as written. */
    private class Shift : KeyCipher {
        override fun encrypt(plain: ByteArray) = ByteArray(plain.size) { (plain[it] + 1).toByte() }
        override fun decrypt(sealed: ByteArray) = ByteArray(sealed.size) { (sealed[it] - 1).toByte() }
    }

    private class Broken : KeyCipher {
        override fun encrypt(plain: ByteArray) = plain
        override fun decrypt(sealed: ByteArray): ByteArray = throw javax.crypto.AEADBadTagException("tag mismatch")
    }

    private val dir: File = Files.createTempDirectory("duet-store").toFile()
    private val store = SyncStore(dir, Shift())
    private val host = "pc-test.tailnet-test" + ".ts" + ".net"
    private val url = "https://$host/mcp/" + "Q".repeat(43)

    @After fun clean() { dir.deleteRecursively() }

    private fun pair(at: Long = 1L) = store.pair(host, 8443, "https://$host:8443/phone/sync", "k".repeat(43), at = at)
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun everywhere() = dir.listFiles()!!.joinToString("\n") { it.readBytes().toString(Charsets.ISO_8859_1) }

    @Test fun `the address is kept sealed in its own file, and its digest is the address's`() {
        pair()
        assertNull(store.duetUrl()); assertNull(store.duetUrlSha())
        store.setDuetUrl(url)
        assertEquals(url, store.duetUrl())
        assertEquals(sha(url), store.duetUrlSha())
        assertTrue(File(dir, SyncStore.DUET_URL).exists())
        assertFalse("the address is in a file as written", url in everywhere() || "Q".repeat(43) in everywhere())
        assertFalse(url in store.status().toString())
        store.setDuetUrl(null)
        assertNull(store.duetUrl()); assertFalse(File(dir, SyncStore.DUET_URL).exists())
    }

    @Test fun `an address file that does not open is no address`() {
        pair()
        store.setDuetUrl(url)
        val broken = SyncStore(dir, Broken())
        assertNull(broken.duetUrl()); assertNull(broken.duetUrlSha())
    }

    @Test fun `a tap writes the request, replaces the one before and clears the last result`() {
        pair()
        store.update { it.copy(duetResult = "funnel", duetResultAt = 40L) }
        store.requestDuet("on", at = 50L, id = "a")
        var s = store.state()
        assertEquals(listOf("a", "on", 50L), listOf(s.duetRequestId, s.duetRequestWant, s.duetRequestAt))
        assertNull(s.duetResult); assertNull(s.duetResultAt)
        store.requestDuet("off", at = 60L, id = "b")
        s = store.state()
        assertEquals(listOf("b", "off", 60L), listOf(s.duetRequestId, s.duetRequestWant, s.duetRequestAt))
    }

    @Test fun `a new pairing and unpair forget the address and every Duet fact`() {
        for (end in listOf<() -> Unit>({ pair(at = 900L) }, { store.unpair() })) {
            pair()
            store.setDuetUrl(url)
            store.update { it.copy(duetOpen = true, duetFunnel = "on", duetLastAccessAt = 5L, duetSeenAt = 6L, duetResult = "done", duetResultAt = 7L) }
            store.requestDuet("off", at = 8L, id = "c")
            end()
            val s = store.state()
            assertNull(store.duetUrl())
            assertEquals(listOf<Any?>(null, null, null, null, null, null, null, null, null),
                listOf(s.duetOpen, s.duetFunnel, s.duetLastAccessAt, s.duetSeenAt, s.duetRequestId, s.duetRequestWant, s.duetRequestAt, s.duetResult, s.duetResultAt))
        }
    }

    @Test fun `a state file from before the Duet facts still reads`() {
        dir.mkdirs()
        File(dir, SyncStore.KEY).writeBytes(Shift().encrypt("k".repeat(43).toByteArray()))
        File(dir, SyncStore.STATE).writeText(
            """{"host":"$host","port":8443,"url":"https://$host:8443/phone/sync","lastSyncAt":1700,"pairedAt":1000,"lastTryAt":1700,"lastOutcome":"ok","pending":[],"failures":0}""",
        )
        val s = store.state()
        assertEquals(1700L, s.lastSyncAt)
        assertNull(s.duetSeenAt); assertNull(s.duetRequestId); assertNull(s.duetOpen)
        assertNull(store.duetUrl())
    }
}
