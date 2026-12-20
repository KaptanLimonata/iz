package io.github.kaptanlimonata.iz.tracking

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.SleepStage
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.WatchSleep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.reflect.KClass

/** What changed since a token: records written or updated, ids deleted, the next token. */
class HealthChanges(
    val steps: List<StepRecord> = emptyList(),
    val sleeps: List<WatchSleep> = emptyList(),
    val deleted: List<String> = emptyList(),
    val next: String,
    val hasMore: Boolean = false,
)

/** A change token Health Connect no longer accepts: the window is read again. */
class TokenExpiredException : Exception("changes token expired")

/** Health Connect as İz reads it (passive-sources.md row 8); tests use a fake. */
interface HealthSource {
    fun available(): Boolean
    suspend fun granted(): Set<HealthType>
    suspend fun changesToken(types: Set<HealthType>): String
    /** @throws TokenExpiredException */
    suspend fun changes(token: String): HealthChanges
    suspend fun readSteps(fromMs: Long, toMs: Long): List<StepRecord>
    suspend fun readSleeps(fromMs: Long, toMs: Long): List<WatchSleep>
}

/**
 * One Health Connect round (tracking.md section 5): for the granted types only, the first round (or one after the
 * granted types changed or the token expired) takes the token **first**, then reads the last healthHistoryDays; later
 * rounds read the changes since the token, page by page. Records are written by their Health Connect id (an update
 * replaces, a deletion removes); every successful round leaves a coverage row. A failing round is logged, never thrown.
 */
class HealthCollector(
    private val repo: IzRepository,
    private val source: HealthSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun poll() = gate.withLock {
        try { round() } catch (e: Exception) { Log.w(TAG, "round: ${e.javaClass.simpleName}: ${e.message}") }
    }

    private suspend fun round() {
        if (!source.available()) { Log.i(TAG, "Health Connect not available"); return }
        val types = source.granted()
        if (types.isEmpty()) { Log.i(TAG, "no read permission granted"); return }
        repo.ensureHealthTrackers()
        val n = now()
        val (storedTypes, token, lastRead) = repo.healthCursor()
        if (token == null || storedTypes != types) return readWindow(types, n)
        var t: String = token
        try {
            while (true) {
                val c = source.changes(t)
                repo.storeHealth(c.steps, c.sleeps, c.deleted)
                t = c.next
                if (!c.hasMore) break
            }
        } catch (_: TokenExpiredException) {
            return readWindow(types, n)
        }
        repo.storeHealthCursor(types, t, n, coverFrom = lastRead ?: n)
        Log.i(TAG, "changes read for $types")
    }

    private suspend fun readWindow(types: Set<HealthType>, n: Long) {
        val token = source.changesToken(types)   // before the read: nothing written in between is lost
        val from = n - repo.config.healthHistoryDays * 86_400_000L
        repo.replaceHealthWindow(
            from, n,
            if (HealthType.STEPS in types) source.readSteps(from, n) else null,
            if (HealthType.SLEEP in types) source.readSleeps(from, n) else null,
        )
        repo.storeHealthCursor(types, token, n, coverFrom = from)
        Log.i(TAG, "window read for $types")
    }

    companion object {
        private const val TAG = "HealthCollector"
        private val gate = Mutex()

        fun forApp(context: Context, repo: IzRepository = context.appContainer.repository) =
            HealthCollector(repo, AndroidHealthSource(context.applicationContext))

        /** Session changes start a round without making the session wait on Health Connect. */
        fun attach(context: Context, repo: IzRepository) {
            val app = context.applicationContext
            repo.addSessionChangeListener { CoroutineScope(Dispatchers.IO).launch { forApp(app, repo).poll() } }
        }
    }
}

/** Health Connect through `connect-client` (Android 14+: part of the framework). Read permissions only. */
class AndroidHealthSource(private val context: Context) : HealthSource {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    override suspend fun granted(): Set<HealthType> {
        val g = client.permissionController.getGrantedPermissions()
        return HealthType.entries.filter { permission(it) in g }.toSet()
    }

    override suspend fun changesToken(types: Set<HealthType>): String = client.getChangesToken(ChangesTokenRequest(types.map { kind(it) }.toSet()))

    override suspend fun changes(token: String): HealthChanges {
        val r = client.getChanges(token)
        if (r.changesTokenExpired) throw TokenExpiredException()
        val up = r.changes.filterIsInstance<UpsertionChange>().map { it.record }
        return HealthChanges(
            steps = up.filterIsInstance<StepsRecord>().map { it.toStep() },
            sleeps = up.filterIsInstance<SleepSessionRecord>().map { it.toSleep() },
            deleted = r.changes.filterIsInstance<DeletionChange>().map { it.recordId },
            next = r.nextChangesToken, hasMore = r.hasMore,
        )
    }

    private suspend fun <T : Record> readAll(type: KClass<T>, fromMs: Long, toMs: Long): List<T> {
        val out = ArrayList<T>()
        var page: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.between(Instant.ofEpochMilli(fromMs), Instant.ofEpochMilli(toMs)), pageToken = page))
            out += r.records; page = r.pageToken
        } while (page != null)
        return out
    }

    override suspend fun readSteps(fromMs: Long, toMs: Long) = readAll(StepsRecord::class, fromMs, toMs).map { it.toStep() }
    override suspend fun readSleeps(fromMs: Long, toMs: Long) = readAll(SleepSessionRecord::class, fromMs, toMs).map { it.toSleep() }

    private fun StepsRecord.toStep() = StepRecord(metadata.id, startTime.toEpochMilli(), endTime.toEpochMilli(), count, when (metadata.device?.type) {
        Device.TYPE_WATCH -> StepDevice.WATCH; Device.TYPE_PHONE -> StepDevice.PHONE; null, Device.TYPE_UNKNOWN -> null; else -> StepDevice.OTHER
    })
    private fun SleepSessionRecord.toSleep() = WatchSleep(metadata.id, startTime.toEpochMilli(), endTime.toEpochMilli(),
        stages.map { SleepStage(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.stage) }, startZoneOffset?.totalSeconds)

    companion object {
        fun kind(t: HealthType): KClass<out Record> = when (t) {
            HealthType.STEPS -> StepsRecord::class; HealthType.SLEEP -> SleepSessionRecord::class
        }
        /** The read permission of a type (`android.permission.health.READ_*`). */
        fun permission(t: HealthType): String = HealthPermission.getReadPermission(kind(t))

        /**
         * Reading while İz is not in front: the collection alarm and the bridge's process read too. Without
         * it Health Connect refuses those rounds with a SecurityException, which [HealthCollector.poll] logs.
         */
        const val BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

        /** What the permissions flow asks for, in one request: the read permissions of steps and sleep and the background read. İz asks for nothing else (no heart rate). */
        val PERMISSIONS: Set<String> get() = HealthType.entries.map { permission(it) }.toSet() + BACKGROUND
    }
}
