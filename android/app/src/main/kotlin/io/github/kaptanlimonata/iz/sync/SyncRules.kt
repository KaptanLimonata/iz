package io.github.kaptanlimonata.iz.sync

import io.github.kaptanlimonata.iz.data.backup.BackupDump
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/**
 * The tailnet sync's numbers (architecture/claude-bridge.md section 7; tracking.json `bridge`), each with its valid
 * range in the companion: syncDebounceSeconds 10-3600, foregroundSyncSeconds 30-600, syncIntervalMinutes 15-1440,
 * syncRetryMinutes 1-60, syncMaxBytes 1-200 MB, syncDays 1-31, syncMaxRounds 1-20, connect time-out 5-120 s, read
 * time-out 5-300 s, syncStaleHours 1-720 (from then on the sync page says the phone has not synced for long, design
 * `SYNC_STALE_H`; no notification), duetRequestHours 1-168.
 */
data class SyncConfig(
    /** How many days, today included, the round carries as `day` answers. */
    val syncDays: Int = 7,
    val syncDebounceSeconds: Int = 120,
    val foregroundSyncSeconds: Int = 60,
    val syncIntervalMinutes: Int = 30,
    val syncRetryMinutes: Int = 5,
    /** Rounds in a row while each one brought writes (their results go in the next). */
    val syncMaxRounds: Int = 5,
    /** Largest gzip body of one round (bytes). */
    val syncMaxBytes: Int = 50 * 1024 * 1024,
    /** The round's connect and read time-outs (seconds). */
    val syncConnectTimeoutSeconds: Int = 30,
    val syncReadTimeoutSeconds: Int = 60,
    val syncStaleHours: Int = 24,
    /** How long a pending "on" tap may wait for a round before it is dropped as `expired` (hours). */
    val duetRequestHours: Int = 24,
) {
    companion object {
        val DAYS_RANGE = 1..31
        val DEBOUNCE_RANGE = 10..3600
        val FOREGROUND_RANGE = 30..600
        val INTERVAL_RANGE = 15..1440
        val RETRY_RANGE = 1..60
        val ROUNDS_RANGE = 1..20
        val BYTES_RANGE = 1024 * 1024..200 * 1024 * 1024
        val CONNECT_RANGE = 5..120
        val READ_RANGE = 5..300
        val STALE_RANGE = 1..720
        val REQUEST_RANGE = 1..168
    }
}

/** A paired target: the round's address, or why the pairing was refused. */
data class SyncTarget(val url: String?, val error: String?)

object SyncRules {
    /** A MagicDNS name: device and tailnet labels, lower case (section 7, "Hedef adı", h1). */
    private val TAILNET_NAME = Regex("^[a-z0-9-]+\\.[a-z0-9-]+\\.ts\\.net$")
    val PORT_RANGE = 1..65535

    /**
     * The address of the rounds from what `phone pair` wrote: https, a tailnet name, a port in range. [extra] is the
     * debug build's own widening (src/debug); release has none.
     */
    fun target(host: String, port: Int, extra: ((String, Int) -> String?)? = null): SyncTarget {
        extra?.invoke(host, port)?.let { return SyncTarget(it, null) }
        if (port !in PORT_RANGE) return SyncTarget(null, "bağlantı noktası $PORT_RANGE dışında")
        if (!TAILNET_NAME.matches(host)) return SyncTarget(null, "ad bir Tailscale MagicDNS adı değil")
        return SyncTarget("https://$host:$port/phone/sync", null)
    }

    /** A failed round waits syncRetryMinutes, doubling with each failure in a row, never past syncIntervalMinutes. */
    fun retryMinutes(failures: Int, c: SyncConfig): Int {
        var m = c.syncRetryMinutes.toLong()
        repeat((failures - 1).coerceIn(0, 30)) { m *= 2 }
        return minOf(m, c.syncIntervalMinutes.toLong()).toInt()
    }

    private val canonical = Json { encodeDefaults = true; explicitNulls = true }

    /** SHA-256 of [bytes] as 64 lower-case hex digits. */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * `backupSha256`: SHA-256 of the backup's data, lower-case hex. Left out: the export time and the `status` part
     * (computed at each export); every list is taken in id order, so the same data gives the same digest.
     */
    fun digest(d: BackupDump): String {
        val t = d.tables
        val c = d.copy(
            exportedAt = "",
            trackers = d.trackers.sortedBy { it.id },
            tables = t.copy(
                sessions = t.sessions.sortedBy { it.id }, moodEntries = t.moodEntries.sortedBy { it.id },
                instantEntries = t.instantEntries.sortedBy { it.id }, dayEntries = t.dayEntries.sortedBy { it.id },
                locationDays = t.locationDays.sortedBy { it.id }, passiveSamples = t.passiveSamples.sortedBy { it.id },
                mealItems = t.mealItems.sortedBy { it.id }, userFoods = t.userFoods.sortedBy { it.id }, profile = t.profile.sortedBy { it.id },
                placeStays = t.placeStays.sortedBy { it.id }, passiveOverrides = t.passiveOverrides.sortedBy { it.id },
            ),
        )
        return sha256Hex(canonical.encodeToString(BackupDump.serializer(), c).toByteArray(Charsets.UTF_8))
    }

    /** expectedBefore against the row now (section 7, "Telefonda denetim"): the same fields, each the same; numbers by value. */
    fun sameRow(a: JsonElement?, b: JsonElement?): Boolean = when {
        a == null || b == null -> a == b
        a is JsonNull || b is JsonNull -> a is JsonNull && b is JsonNull
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { sameRow(a[it], b[it]) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { sameRow(a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive -> when {
            a.isString || b.isString -> a.isString == b.isString && a.content == b.content
            else -> {
                val x = a.content.toBigDecimalOrNull(); val y = b.content.toBigDecimalOrNull()
                if (x != null && y != null) x.compareTo(y) == 0 else a.content == b.content
            }
        }
        else -> false
    }
}
