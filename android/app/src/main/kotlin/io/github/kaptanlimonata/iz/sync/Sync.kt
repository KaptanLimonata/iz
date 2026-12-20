package io.github.kaptanlimonata.iz.sync

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.room.InvalidationTracker
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.relations.RelationsData
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.data.status.StatusService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * When the rounds go (architecture/claude-bridge.md section 7, "Gönderim anları"): [SyncConfig.syncDebounceSeconds]
 * after a change of the data, every [SyncConfig.foregroundSyncSeconds] while İz is in front, every
 * [SyncConfig.syncIntervalMinutes] in the background with İz's AlarmManager pattern (`setAndAllowWhileIdle`); a failed
 * round waits [SyncRules.retryMinutes]. İz does not watch the network: it tries. Unpaired,
 * no alarm is set and nothing is sent. [status] is the Settings row's data.
 */
object Sync {
    private const val TAG = "IzSync"
    const val ACTION_SYNC = "io.github.kaptanlimonata.iz.SYNC"
    private const val REQ_SYNC = 3100
    private const val REQ_DEBOUNCE = 3101
    private val TABLES = arrayOf("trackers", "sessions", "mood_entries", "instant_entries", "day_entries", "location_days",
        "passive_samples", "meal_items", "user_foods", "profile", "place_stays", "passive_overrides")

    /**
     * The debug build's emulator trial (section 7, "İz'de"): it also takes the emulator's address of the host computer,
     * in cleartext (src/debug's network security config allows only that address). In release the branch is a constant
     * false that R8 removes; the release check's criterion 5 shows the address is not in the APK.
     */
    @Volatile var debugTarget: ((String, Int) -> String?)? =
        if (io.github.kaptanlimonata.iz.BuildConfig.DEBUG) { h, p -> if (h == "10.0.2.2" && p in SyncRules.PORT_RANGE) "http://$h:$p/phone/sync" else null } else null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var debounceUntil = 0L
    private var foreground: Job? = null
    private var started = 0

    fun store(context: Context) = SyncStore(File(context.noBackupFilesDir, "sync"), KeystoreCipher())

    /** The Settings row: the pairing's state and the last good round's time. */
    fun status(context: Context): SyncStatus = store(context).status()

    fun pairing(context: Context): Pairing =
        SyncPairing(store(context), extra = { h, p -> debugTarget?.invoke(h, p) }) { now(context.applicationContext) }

    private fun api(context: Context): BridgeApi = context.appContainer.let { c ->
        BridgeApi(c.database, c.repository, status = StatusService.fromAssets(context, c.repository),
            relations = { RelationsData(c.repository) to StatusAccess.current(context) },
            pairing = pairing(context))
    }

    private fun engine(context: Context): SyncEngine = context.appContainer.let { c ->
        val cfg = c.repository.config.sync
        SyncEngine(c.database, api(context), store(context), cfg, HttpsTransport(cfg.syncConnectTimeoutSeconds * 1000, cfg.syncReadTimeoutSeconds * 1000))
    }

    /** At app start: watch the data, follow İz in front, and set the background alarm when paired. */
    fun attach(context: Context, repo: IzRepository) {
        val app = context.applicationContext as Application
        val cfg = repo.config.sync
        app.appContainer.database.invalidationTracker.addObserver(object : InvalidationTracker.Observer(TABLES) {
            override fun onInvalidated(tables: Set<String>) {
                val now = System.currentTimeMillis()
                if (now < debounceUntil || store(app).target() == null) return
                debounceUntil = now + cfg.syncDebounceSeconds * 1000L
                set(app, REQ_DEBOUNCE, debounceUntil)
            }
        })
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) foreground = scope.launch {
                    while (isActive) {
                        if (store(app).target() != null) runCatching { engine(app).sync() }
                        delay(cfg.foregroundSyncSeconds * 1000L)
                    }
                }
            }
            override fun onActivityStopped(activity: Activity) { if (--started == 0) { foreground?.cancel(); foreground = null } }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        reschedule(app, ok = true, cfg)   // the repository is still being built: its config comes as an argument
    }

    /**
     * A Claude connection tap (claude-bridge.md section 7, "Aç/kapa isteği İz'de"): the request replaces any pending
     * one and a round goes at once; the tap does not change Room, so the change watcher would not start it.
     */
    fun duet(context: Context, want: String) {
        val app = context.applicationContext
        scope.launch { store(app).requestDuet(want, System.currentTimeMillis(), java.util.UUID.randomUUID().toString()); runAndReschedule(app) }
    }

    /** The Claude connection's full address, read at the Copy tap; null when there is none. */
    fun duetUrl(context: Context): String? = store(context).duetUrl()

    /** A round now (the trial round after pairing), then the next alarm. */
    fun now(context: Context) { scope.launch { runAndReschedule(context) } }

    suspend fun runAndReschedule(context: Context) {
        if (store(context).target() == null) { cancel(context); return }
        val out = runCatching { engine(context).sync() }.getOrElse { SyncEngine.Outcome(false, 0, it.javaClass.simpleName) }
        // the error names the paired host: logcat gets the fact only
        if (!out.ok) Log.i(TAG, "round failed after ${out.rounds} round(s)")
        reschedule(context, out.ok)
    }

    private fun reschedule(context: Context, ok: Boolean, config: SyncConfig? = null) {
        val st = store(context)
        if (st.target() == null) { cancel(context); return }
        val cfg = config ?: context.appContainer.repository.config.sync
        val minutes = if (ok) cfg.syncIntervalMinutes else SyncRules.retryMinutes(st.status().failures, cfg)
        val at = System.currentTimeMillis() + minutes * 60_000L
        set(context, REQ_SYNC, at)
        st.scheduled(at)
    }

    private fun intent(context: Context, req: Int) = PendingIntent.getBroadcast(context, req,
        Intent(context, SyncReceiver::class.java).setAction(ACTION_SYNC), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun set(context: Context, req: Int, at: Long) =
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(context, req))

    private fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(intent(context, REQ_SYNC)); am.cancel(intent(context, REQ_DEBOUNCE))
    }
}

/** The sync alarm, and after a reboot or an update the alarms again (they do not survive either). */
class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Sync.ACTION_SYNC, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { Sync.runAndReschedule(context.applicationContext) } finally { pending.finish() }
        }
    }
}
