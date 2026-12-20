package io.github.kaptanlimonata.iz.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The provider's `pair` path (claude-bridge.md section 7, "Eşleştirme"). */
interface Pairing {
    suspend fun pair(body: String)
    fun state(): String
}

/**
 * `IzBridge.exe phone pair` writes `{"host","port","key"}`: the target must pass [SyncRules.target] (the release rule,
 * widened only by the debug build's [extra]), the key is 256 random bits in base64url (43 characters). A refused write
 * leaves the pairing as it was and puts the reason in `lastError`. An accepted one replaces target and key, clears the
 * last round's time and error (so whatever the bridge reads next is the trial round's) and starts the trial round.
 * `{"unpair":true}` removes target and key (the release check's emulator measurement leaves İz as it found it).
 * The read: `{"paired","host","port","lastSyncAt","lastError"}`.
 */
class SyncPairing(
    private val store: SyncStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val extra: ((String, Int) -> String?)? = null,
    private val onPaired: () -> Unit,
) : Pairing {
    override suspend fun pair(body: String) {
        val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
        if ((o?.get("unpair") as? JsonPrimitive)?.contentOrNull == "true") { store.unpair(); return }
        val host = (o?.get("host") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        val port = (o?.get("port") as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        val key = (o?.get("key") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        fun refuse(why: String) { store.update { it.copy(lastError = "eşleştirme reddedildi: $why") } }
        if (host == null || port == null || key == null) return refuse("host, port ve key gerekli")
        if (!KEY.matches(key)) return refuse("anahtar 43 karakterlik base64url değil")
        val target = SyncRules.target(host, port, extra)
        if (target.url == null) return refuse(target.error!!)
        store.pair(host, port, target.url, key, at = clock())
        onPaired()
    }

    override fun state(): String {
        val st = store.state()
        val status = store.status()
        return buildJsonObject {
            put("paired", status.state != SyncState.UNPAIRED)
            put("host", st.host); put("port", st.port)
            put("lastSyncAt", st.lastSyncAt); put("lastError", st.lastError)
        }.toString()
    }

    companion object {
        private val KEY = Regex("^[A-Za-z0-9_-]{43}$")
    }
}
