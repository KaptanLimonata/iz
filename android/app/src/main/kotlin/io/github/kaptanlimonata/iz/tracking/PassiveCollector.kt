package io.github.kaptanlimonata.iz.tracking

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.ScreenEvent
import io.github.kaptanlimonata.iz.domain.ScreenEventType
import io.github.kaptanlimonata.iz.domain.ScreenTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** Usage events of a range (passive-sources.md row 4); without usage access the system returns an empty list, not an error. */
interface UsageSource { fun events(fromMs: Long, toMs: Long): List<ScreenEvent> }

/** On power or not, from the sticky ACTION_BATTERY_CHANGED; null when the system has none (row 7). */
interface BatterySource { fun plugged(): Boolean? }

/** The two special accesses of the passive sources: usage access (an appop) and notification access (an enabled listener). */
interface AccessState { fun usage(): Boolean; fun notifications(): Boolean }

/**
 * One collection round (tracking.md section 5): the passive fields exist first; usage events from the cursor (at
 * most usageLookbackHours back) become screen intervals, unlocks and a coverage row; the charging state is read; the
 * listener's coverage is extended while it is bound. Rounds never overlap, and a failing source is logged without
 * stopping the others or the caller (a session start or end).
 */
class PassiveCollector(
    private val repo: IzRepository,
    private val usage: UsageSource,
    private val battery: BatterySource,
    private val access: AccessState,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    suspend fun poll() = gate.withLock {
        val n = now(); val z = zone()
        attempt("fields") { repo.ensurePassiveTrackers() }
        if (access.usage()) attempt("usage") {
            val (cursor, onSince) = repo.usageCursor()
            val from = ScreenTime.readFrom(cursor, n, repo.config.usageLookbackHours)
            if (n > from) repo.storeScreenPoll(from, n, ScreenTime.poll(usage.events(from, n), ScreenTime.carried(onSince, cursor, from), from, n, z), z)
        }
        attempt("charging") { battery.plugged()?.let { repo.recordPlugged(n, it, z) } }
        if (NotificationCounter.connected && access.notifications()) attempt("listener") { repo.extendListenerCoverage(n) }
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit) {
        try { block() } catch (e: Exception) { Log.w(TAG, "$what: ${e.javaClass.simpleName}: ${e.message}") }
    }

    companion object {
        private const val TAG = "PassiveCollector"
        private val gate = Mutex()

        fun forApp(context: Context, repo: IzRepository = context.appContainer.repository): PassiveCollector {
            val app = context.applicationContext
            return PassiveCollector(repo, AndroidUsageSource(app), AndroidBatterySource(app), AndroidAccess(app))
        }

        /** A round followed by the next collection alarm; used by the alarm, the app start, sessions and the boot receiver. */
        suspend fun pollAndReschedule(context: Context) {
            val repo = context.appContainer.repository
            forApp(context, repo).poll()
            // Health Connect is read on the same occasions (tracking.md section 5)
            HealthCollector.forApp(context, repo).poll()
            CollectionAlarm.schedule(context, repo.config.pollIntervalHours)
        }

        /** Every session start and end also reads the screen events (tracking.md section 5, "Ne zaman"). */
        fun attach(context: Context, repo: IzRepository) {
            val app = context.applicationContext
            repo.addSessionChangeListener { forApp(app, repo).poll() }
        }
    }
}

class AndroidUsageSource(private val context: Context) : UsageSource {
    override fun events(fromMs: Long, toMs: Long): List<ScreenEvent> {
        val it = context.getSystemService(UsageStatsManager::class.java).queryEvents(fromMs, toMs)
        val out = ArrayList<ScreenEvent>()
        val e = UsageEvents.Event()
        while (it.hasNextEvent()) {
            it.getNextEvent(e)
            // only the device-wide events; the package of an app event is never read
            val type = when (e.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> ScreenEventType.ON
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> ScreenEventType.OFF
                UsageEvents.Event.KEYGUARD_HIDDEN -> ScreenEventType.UNLOCK
                UsageEvents.Event.DEVICE_SHUTDOWN -> ScreenEventType.SHUTDOWN
                UsageEvents.Event.DEVICE_STARTUP -> ScreenEventType.STARTUP
                else -> null
            } ?: continue
            out += ScreenEvent(e.timeStamp, type)
        }
        return out
    }
}

class AndroidBatterySource(private val context: Context) : BatterySource {
    override fun plugged(): Boolean? {
        // the sticky broadcast: no receiver is registered (passive-sources.md row 7)
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        return i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }
}

/** Access state and the Settings screens that grant it (the start-up permission flow's two rows). */
class AndroidAccess(private val context: Context) : AccessState {
    override fun usage(): Boolean = PassiveAccess.usageGranted(context)
    override fun notifications(): Boolean = PassiveAccess.notificationsGranted(context)
}

object PassiveAccess {
    /** Usage access is an appop; `queryEvents` without it returns an empty list, not an error, so the state is read here. */
    fun usageGranted(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun notificationsGranted(context: Context): Boolean = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** Opens Settings' usage access screen (İz's own page where the system offers one). */
    fun usageSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens Settings' notification access screen, on İz's listener where the system offers it (Android 11+). */
    fun notificationSettingsIntent(context: Context): Intent =
        (if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, NotificationCounter::class.java).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** The collection alarm (tracking.md section 5): inexact, every pollIntervalHours; each round sets the next. */
object CollectionAlarm {
    private const val REQ = 1300
    const val ACTION = "io.github.kaptanlimonata.iz.COLLECT"

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, REQ, Intent(context, CollectionReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(context: Context, hours: Int) {
        context.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + hours * 3_600_000L, pending(context))
    }
}

class CollectionReceiver : BroadcastReceiver() {
    private companion object { const val TAG = "PassiveCollector" }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CollectionAlarm.ACTION) return
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { PassiveCollector.pollAndReschedule(context) }
            catch (e: Exception) { Log.w(TAG, "alarm round: ${e.message}") }
            finally { result.finish() }
        }
    }
}

/**
 * The notification listener (passive-sources.md row 6): only the number of counted notifications is stored, per hour;
 * no text, title or package name is kept or logged. Rule: [NotificationRule.counts]; notifications
 * already showing when it binds are not counted. Its bound time is the coverage that tells 0 from "yok".
 */
class NotificationCounter : NotificationListenerService() {
    private val scope = CoroutineScope(Dispatchers.IO)

    override fun onListenerConnected() {
        connected = true
        seen.clear()
        try { activeNotifications?.forEach { seen[it.key] = true } } catch (_: Exception) {}
        record { it.listenerBound(System.currentTimeMillis()) }
    }

    override fun onListenerDisconnected() {
        connected = false
        record { it.listenerUnbound(System.currentTimeMillis()) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            val n = sbn.notification
            val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
            val summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
            val wasSeen = seen.put(sbn.key, true) != null
            if (NotificationRule.counts(sbn.packageName, packageName, ongoing, summary, wasSeen)) record { it.countNotification(System.currentTimeMillis()) }
        } catch (e: Exception) {
            Log.w("NotificationCounter", "posted: ${e.javaClass.simpleName}")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        try { seen.remove(sbn.key) } catch (_: Exception) {}
    }

    private fun record(block: suspend (IzRepository) -> Unit) {
        scope.launch {
            try { block(applicationContext.appContainer.repository) } catch (e: Exception) { Log.w("NotificationCounter", "store: ${e.javaClass.simpleName}") }
        }
    }

    companion object {
        @Volatile var connected = false
        /** Keys already seen while the process lives: an update of one is not counted again. */
        private val seen = ConcurrentHashMap<String, Boolean>()
    }
}
