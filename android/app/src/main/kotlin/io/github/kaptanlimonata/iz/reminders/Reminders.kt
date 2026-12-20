package io.github.kaptanlimonata.iz.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.R
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.MoodRhythm
import io.github.kaptanlimonata.iz.domain.MoodSlot
import io.github.kaptanlimonata.iz.domain.RhythmConfig
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class ReminderSettings(
    val morningEnabled: Boolean = true,
    val morningOffsetMin: Int = 90,
    val eveningEnabled: Boolean = true,
    val eveningTime: LocalTime = LocalTime.of(21, 0),
) {
    /** The single "ruh hali bildirimleri" switch the two old ones become (tracking.md section 4): on if either was on. */
    val moodEnabled: Boolean get() = morningEnabled || eveningEnabled
}

/** Persisted reminder preferences. */
object ReminderPrefs {
    private val MORNING = booleanPreferencesKey("rem_morning")
    private val MORNING_OFFSET = intPreferencesKey("rem_morning_offset")
    private val EVENING = booleanPreferencesKey("rem_evening")
    private val EVENING_TIME = stringPreferencesKey("rem_evening_time")

    fun flow(context: Context): Flow<ReminderSettings> = context.settingsStore.data.map { p ->
        ReminderSettings(
            morningEnabled = p[MORNING] ?: true,
            morningOffsetMin = p[MORNING_OFFSET] ?: 90,
            eveningEnabled = p[EVENING] ?: true,
            eveningTime = runCatching { LocalTime.parse(p[EVENING_TIME] ?: "21:00") }.getOrDefault(LocalTime.of(21, 0)),
        )
    }

    suspend fun get(context: Context): ReminderSettings = flow(context).first()

    suspend fun update(context: Context, s: ReminderSettings) {
        context.settingsStore.edit { p ->
            p[MORNING] = s.morningEnabled; p[MORNING_OFFSET] = s.morningOffsetMin
            p[EVENING] = s.eveningEnabled; p[EVENING_TIME] = s.eveningTime.toString()
        }
        MoodRhythmReminder.forApp(context, context.appContainer.repository).sync()
    }
}

/** The mood rhythm's alarms and its notification (tracking.md section 4). */
object ReminderScheduler {
    const val CHANNEL = "reminders"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_TRACKER = "tracker"
    const val EXTRA_DAY = "day"
    const val EXTRA_INDEX = "index"
    const val ACTION_RHYTHM = "io.github.kaptanlimonata.iz.RHYTHM"
    const val ACTION_RESYNC = "io.github.kaptanlimonata.iz.RHYTHM_RESYNC"
    /** Morning and evening alarms of older versions (request codes 1001, 1002); cancelled, and a late one only re-syncs. */
    private val LEGACY = listOf(1001 to "io.github.kaptanlimonata.iz.REMIND_1001", 1002 to "io.github.kaptanlimonata.iz.REMIND_1002")
    private const val REQ_RHYTHM = 1100
    private const val REQ_RESYNC = 1190

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ruh hali hatırlatmaları", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Kalkıştan sonra günde dört ölçüm hatırlatması"
            })
        }
    }

    private fun broadcast(context: Context, req: Int, action: String, index: Int? = null): PendingIntent {
        val i = Intent(context, ReminderReceiver::class.java).setAction(action)
        if (index != null) i.putExtra(EXTRA_INDEX, index)
        return PendingIntent.getBroadcast(context, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun millis(t: LocalDateTime): Long = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** True when the user granted "Alarms & reminders" (exact timing); otherwise alarms may drift by minutes. */
    fun canExact(context: Context): Boolean = Build.VERSION.SDK_INT < 31 || am(context).canScheduleExactAlarms()

    private fun schedule(context: Context, at: LocalDateTime, pi: PendingIntent) {
        val ms = millis(at)
        if (canExact(context)) am(context).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        else am(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    private fun am(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun setRhythm(context: Context, index: Int, at: LocalDateTime) = schedule(context, at, broadcast(context, REQ_RHYTHM + index, ACTION_RHYTHM, index))
    fun cancelRhythm(context: Context, index: Int) = am(context).cancel(broadcast(context, REQ_RHYTHM + index, ACTION_RHYTHM, index))
    fun setResync(context: Context, at: LocalDateTime) = am(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis(at), broadcast(context, REQ_RESYNC, ACTION_RESYNC))
    fun cancelResync(context: Context) = am(context).cancel(broadcast(context, REQ_RESYNC, ACTION_RESYNC))
    fun cancelLegacy(context: Context) { for ((req, action) in LEGACY) am(context).cancel(broadcast(context, req, action)) }
    fun isLegacy(action: String?) = LEGACY.any { it.second == action }

    fun notify(context: Context, slot: MoodSlot, trackerId: Long, day: LocalDate) {
        ensureChannel(context)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_SLOT, slot.id); putExtra(EXTRA_TRACKER, trackerId); putExtra(EXTRA_DAY, day.toEpochDay().toInt())
        }
        val pi = PendingIntent.getActivity(context, 2000, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_footprint)
            .setContentTitle("Ruh hali")
            .setContentText("Şu an nasılsın? Rengini seç.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            nm.notify(3000, n)
        }
    }
}

/** Sets and cancels the rhythm's alarms; the app uses AlarmManager, tests use a fake. */
interface RhythmAlarms {
    fun set(index: Int, at: LocalDateTime)
    fun cancel(index: Int)
    fun setResync(at: LocalDateTime)
    fun cancelResync()
    /** Cancels older versions' morning and evening alarms: an app update keeps alarms, and the rhythm replaces them. */
    fun cancelLegacy() {}
}

class AndroidRhythmAlarms(private val context: Context) : RhythmAlarms {
    override fun set(index: Int, at: LocalDateTime) = ReminderScheduler.setRhythm(context, index, at)
    override fun cancel(index: Int) = ReminderScheduler.cancelRhythm(context, index)
    override fun setResync(at: LocalDateTime) = ReminderScheduler.setResync(context, at)
    override fun cancelResync() = ReminderScheduler.cancelResync(context)
    override fun cancelLegacy() = ReminderScheduler.cancelLegacy(context)
}

/**
 * The mood rhythm's alarms (tracking.md section 4, "Ritim kuralı"): every sleep change cancels every index (up to
 * the largest N, 8) and sets the times still ahead from the current wake-up or the fallback day; none while a sleep
 * runs; a resync alarm recomputes when the awake period ends or the fallback day turns, so a day without a record
 * change still gets its alarms. The two old switches are one ([ReminderSettings.moodEnabled]).
 */
class MoodRhythmReminder(
    private val repo: IzRepository,
    private val settings: suspend () -> ReminderSettings,
    private val alarms: RhythmAlarms,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) {
    fun attach() { repo.addSleepChangeListener { sync() } }

    suspend fun sync() {
        val n = now()
        alarms.cancelLegacy()
        for (i in 0 until RhythmConfig.COUNT_RANGE.last) alarms.cancel(i)
        if (!settings().moodEnabled) { alarms.cancelResync(); return }
        val plan = MoodRhythm.plan(repo.allSleeps(), n, repo.runningSleep(n) != null, repo.config.sleepRules, repo.config.rhythm)
        val all = MoodRhythm.times(plan.wake ?: n.toLocalDate().atTime(repo.config.rhythm.fallbackWakeTime), repo.config.rhythm)
        all.forEachIndexed { i, t -> if (t in plan.times) alarms.set(i, t) }
        alarms.setResync(plan.resyncAt)
    }

    companion object {
        fun forApp(context: Context, repo: IzRepository) =
            MoodRhythmReminder(repo, { ReminderPrefs.get(context) }, AndroidRhythmAlarms(context.applicationContext))
    }
}

/** A rhythm alarm: notifies unless a sleep runs or a mood was just recorded; the resync alarm (and a late legacy alarm) re-syncs. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = context.appContainer.repository
                val reminder = MoodRhythmReminder.forApp(context, repo)
                when {
                    intent.action == ReminderScheduler.ACTION_RHYTHM -> {
                        val now = LocalDateTime.now()
                        val tracker = repo.allTrackers().firstOrNull { it.type == TrackerType.MOOD && !it.archived }
                        val moods = repo.allTrackers().filter { it.type == TrackerType.MOOD }.flatMap { repo.getMoods(it.id) }.map { it.at }
                        val notify = ReminderPrefs.get(context).moodEnabled &&
                            MoodRhythm.shouldNotify(now, repo.runningSleep(now) != null, moods, repo.config.rhythm)
                        android.util.Log.i("Reminders", "rhythm alarm ${intent.getIntExtra(ReminderScheduler.EXTRA_INDEX, -1)} tracker=${tracker?.id} notify=$notify")
                        if (tracker != null && notify) {
                            val day = MoodRhythm.dayOf(now, repo.allSleeps(), repo.config.sleepRules, repo.config.rhythm)
                            ReminderScheduler.notify(context, MoodSlot.forTime(now), tracker.id, day)
                        }
                    }
                    intent.action == ReminderScheduler.ACTION_RESYNC || ReminderScheduler.isLegacy(intent.action) -> {
                        ReminderScheduler.cancelLegacy(context)
                        reminder.sync()
                    }
                }
            } finally { result.finish() }
        }
    }
}

/** Re-arms the rhythm alarms after a reboot (alarms do not survive one) and the sleep card service. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderScheduler.cancelLegacy(context)
                MoodRhythmReminder.forApp(context, context.appContainer.repository).sync()
                // a sleep session still running after the reboot gets its card and service back
                io.github.kaptanlimonata.iz.tracking.SleepService.sync(context, context.appContainer.repository)
                // the collection alarm does not survive a reboot either
                io.github.kaptanlimonata.iz.tracking.PassiveCollector.pollAndReschedule(context)
            } finally { result.finish() }
        }
    }
}
