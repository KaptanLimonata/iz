package io.github.kaptanlimonata.iz.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals the phone key at rest; the app uses [KeystoreCipher], tests a stand-in. */
interface KeyCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(sealed: ByteArray): ByteArray
}

/**
 * AES-GCM with a key that lives in the Android Keystore and never leaves it (platform APIs only, no extra dependency).
 * The sealed file is the 12-byte IV and the ciphertext.
 */
class KeystoreCipher(private val alias: String = "iz-sync-key") : KeyCipher {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return gen.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }

    override fun decrypt(sealed: ByteArray): ByteArray {
        require(sealed.size > 12) { "sealed key too short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

enum class SyncState { UNPAIRED, PAIRED, REJECTED }

/** How a round ended: sent and answered, no connection, the key refused (401), another refusal (its code), not sent or not readable. */
enum class SyncOutcome { OK, NET, KEY, HTTP, LOCAL }

/** What the Settings row shows: the last good round and the pairing's state. */
data class SyncStatus(
    val state: SyncState, val lastSyncAt: Long?, val lastError: String?, val failures: Int, val pending: List<String>,
    val host: String? = null, val pairedAt: Long? = null, val lastTryAt: Long? = null, val lastOutcome: SyncOutcome? = null,
    val lastCode: Int? = null, val nextTryAt: Long? = null,
)

/**
 * The sync's own state, outside Room (claude-bridge.md section 7, "Kat 2"): in the app's no-backup folder, so neither
 * the JSON full backup, the bridge's copy nor Android's own backup carries it. [STATE] holds the target and the round
 * state; [KEY] the phone key sealed by the Keystore. A key that does not open means unpaired, not a crash.
 */
class SyncStore(private val dir: File, private val cipher: KeyCipher) {
    @Serializable
    data class State(
        val host: String? = null,
        val port: Int? = null,
        val url: String? = null,
        val lastSyncAt: Long? = null,
        val lastError: String? = null,
        val keyRejected: Boolean = false,
        /** The digest the bridge answered last: equal to the data's, the round carries only the status. */
        val bridgeSha: String? = null,
        /** The catalog digest the bridge answered last: equal to the catalog's, the round leaves the catalog out. */
        val bridgeCatalogSha: String? = null,
        /** Request ids of writes a round handed out whose results the bridge has not acked. */
        val pending: List<String> = emptyList(),
        val failures: Int = 0,
        /** When the pairing now in force was made (UTC ms); null in a state file written by an older build. */
        val pairedAt: Long? = null,
        /** The last round's try: when, how it ended ([SyncOutcome] in lower case) and the HTTP code of a refusal. */
        val lastTryAt: Long? = null,
        val lastOutcome: String? = null,
        val lastCode: Int? = null,
        /** When the alarm for the next round was set (UTC ms). */
        val nextTryAt: Long? = null,
        /**
         * The Claude connection (claude-bridge.md section 7, "İz'de saklanan"), as the last round's `duet` part told it:
         * the gate open (no `duet-off` mark), the tunnel (`on`, `off`, `unknown`), the last access (UTC ms), and when a
         * round last brought the part. The address is not here: it is sealed in [DUET_URL].
         */
        val duetOpen: Boolean? = null,
        val duetFunnel: String? = null,
        val duetLastAccessAt: Long? = null,
        val duetSeenAt: Long? = null,
        /** The pending on or off tap: its id, `on` or `off`, and when it was made; it goes with every round until answered. */
        val duetRequestId: String? = null,
        val duetRequestWant: String? = null,
        val duetRequestAt: Long? = null,
        /** The last request's result code (`done`, `tailscale`, `ranges`, `funnel`, `expired`, `unsupported`) and when it came. */
        val duetResult: String? = null,
        val duetResultAt: Long? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun state(): State = synchronized(lock) {
        val f = File(dir, STATE)
        if (!f.exists()) State() else runCatching { json.decodeFromString(State.serializer(), f.readText()) }.getOrDefault(State())
    }

    fun update(change: (State) -> State): State = synchronized(lock) {
        val next = change(state())
        replace(STATE, json.encodeToString(State.serializer(), next).toByteArray(Charsets.UTF_8))
        _version.value++
        next
    }

    /** Writes [name] through a temporary file and a rename, so a reader never sees half a file. */
    private fun replace(name: String, bytes: ByteArray) {
        dir.mkdirs()
        val f = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** The decrypted text of a sealed file, or null when there is none or it does not open. */
    private fun readSealed(name: String): String? {
        val f = File(dir, name)
        return if (!f.exists()) null else runCatching { cipher.decrypt(f.readBytes()).toString(Charsets.UTF_8) }.getOrNull()
    }

    /** The key, or null when there is none or it does not open. */
    fun key(): String? = synchronized(lock) { readSealed(KEY) }

    /** A new pairing: target and key; the last round's time, error and refusal are cleared, the bridge's digest forgotten. */
    fun pair(host: String, port: Int, url: String, key: String, at: Long) = synchronized(lock) {
        dir.mkdirs()
        File(dir, KEY).writeBytes(cipher.encrypt(key.toByteArray(Charsets.UTF_8)))
        File(dir, DUET_URL).delete()
        update {
            it.copy(host = host, port = port, url = url, lastSyncAt = null, lastError = null, keyRejected = false, bridgeSha = null, bridgeCatalogSha = null, failures = 0,
                pairedAt = at, lastTryAt = null, lastOutcome = null, lastCode = null, nextTryAt = null).withoutDuet()
        }
    }

    /** No target and no key: İz sends nothing until the next pairing. */
    fun unpair() = synchronized(lock) {
        File(dir, KEY).delete()
        File(dir, DUET_URL).delete()
        update { it.copy(host = null, port = null, url = null, bridgeSha = null, bridgeCatalogSha = null).withoutDuet() }
    }

    /** A round was tried at [at] and ended so; [code] is the HTTP code of a refusal. */
    fun tried(at: Long, outcome: SyncOutcome, code: Int?) { update { it.copy(lastTryAt = at, lastOutcome = outcome.name.lowercase(), lastCode = code) } }

    /** The alarm for the next round was set for [at]. */
    fun scheduled(at: Long) { update { it.copy(nextTryAt = at) } }

    /** The Claude connection's address (with its key), or null when there is none or its file does not open. */
    fun duetUrl(): String? = synchronized(lock) { readSealed(DUET_URL) }

    /** Keeps the address sealed like the key; null removes it. */
    fun setDuetUrl(url: String?) {
        synchronized(lock) {
            if (url == null) File(dir, DUET_URL).delete() else replace(DUET_URL, cipher.encrypt(url.toByteArray(Charsets.UTF_8)))
            _version.value++
        }
    }

    /** The round's `duetUrlSha256`: the UTF-8 SHA-256 of the kept address, 64 lower-case hex digits; null without one. */
    fun duetUrlSha(): String? = duetUrl()?.let { SyncRules.sha256Hex(it.toByteArray(Charsets.UTF_8)) }

    /** A tap: the request replaces any pending one (the last tap counts) and the last result is cleared. */
    fun requestDuet(want: String, at: Long, id: String) {
        update { it.copy(duetRequestId = id, duetRequestWant = want, duetRequestAt = at, duetResult = null, duetResultAt = null) }
    }

    private fun State.withoutDuet() = copy(duetOpen = null, duetFunnel = null, duetLastAccessAt = null, duetSeenAt = null,
        duetRequestId = null, duetRequestWant = null, duetRequestAt = null, duetResult = null, duetResultAt = null)

    fun target(): SyncTarget? = state().url?.takeIf { key() != null }?.let { SyncTarget(it, null) }

    fun ack(ids: Collection<String>) { update { s -> s.copy(pending = s.pending.filterNot { it in ids }) } }

    fun status(): SyncStatus {
        val s = state()
        val state = when { s.url == null || key() == null -> SyncState.UNPAIRED; s.keyRejected -> SyncState.REJECTED; else -> SyncState.PAIRED }
        val outcome = s.lastOutcome?.let { o -> SyncOutcome.entries.firstOrNull { it.name.equals(o, ignoreCase = true) } }
        return SyncStatus(state, s.lastSyncAt, s.lastError, s.failures, s.pending, s.host, s.pairedAt, s.lastTryAt, outcome, s.lastCode, s.nextTryAt)
    }

    companion object {
        /** One lock for the process: the provider's thread, the alarm and the rounds each build their own store. */
        private val lock = Any()
        private val _version = MutableStateFlow(0L)
        /** Moves with every change of the state in this process: the sync page follows it (a pairing, a round). */
        val version: StateFlow<Long> = _version
        const val STATE = "sync-state.json"
        const val KEY = "sync-key.bin"
        const val DUET_URL = "duet-url.bin"
    }
}
