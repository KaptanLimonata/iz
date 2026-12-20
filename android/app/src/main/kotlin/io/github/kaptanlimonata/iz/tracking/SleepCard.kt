package io.github.kaptanlimonata.iz.tracking

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.R
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.reminders.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private const val TAG = "SleepCard"

/**
 * The sleep service's own samples in `passive_samples` (`kind = KIND`, tracker = the sleep tracker), so a night
 * can be read back in the morning from the backup file: START when the service begins, BEAT on every heartbeat
 * alarm while it runs, STOP when it ends, LOST when a heartbeat finds a running sleep but no service (the process
 * was killed; the heartbeat then starts the service again).
 */
object SleepServiceLog {
    const val KIND = "sleep_service"
    const val LOST = 0.0
    const val START = 1.0
    const val BEAT = 2.0
    const val STOP = 3.0

    /** Night motion: one sample per significant-motion event. */
    const val MOTION = "motion"

    /** Night steps of the wake-up step detector: one sample per bucket, first to last step, value = step count. */
    const val STEPS = "night_steps"

    /** The motion sources listened to, written at the start and on every change: value = NightMotion bit mask. */
    const val SOURCES = "motion_sources"

    suspend fun write(repo: IzRepository, trackerId: Long, kind: String, value: Double, atMs: Long = System.currentTimeMillis(), endMs: Long = atMs) {
        val offsetMin = ZoneId.systemDefault().rules.getOffset(Instant.ofEpochMilli(atMs)).totalSeconds / 60
        repo.addPassiveSample(PassiveSample(trackerId = trackerId, startUtc = atMs, endUtc = endMs, zoneOffsetMin = offsetMin, value = value, kind = kind))
    }
}

/** The card shown while a sleep session runs (architecture/tracking.md section 3); it is the service's notification. */
object SleepCard {
    const val CHANNEL = "sleep_card"
    const val NOTIFICATION_ID = 4000
    private const val REQUEST_OPEN = 4001
    private const val REQUEST_WAKE = 4002
    private const val REQUEST_REDISPLAY = 4003

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Uyku kartı", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Uyku sürerken görünen kart ve Kalktım düğmesi"
                setShowBadge(false)
            })
        }
    }

    private fun broadcast(context: Context, code: Int, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, code, Intent(context, SleepServiceReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun build(context: Context, bedAt: LocalDateTime?): Notification {
        val open = PendingIntent.getActivity(
            context, REQUEST_OPEN,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_footprint)
            .setContentTitle("Şu anda yatıyorsun")
            .setContentText(bedAt?.let { Tr.sinceTime(it) })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            // Android 14+ lets the user swipe a service's card away: the delete intent shows it again.
            .setDeleteIntent(broadcast(context, REQUEST_REDISPLAY, SleepServiceReceiver.ACTION_REDISPLAY))
            .addAction(0, "Kalktım", broadcast(context, REQUEST_WAKE, SleepServiceReceiver.ACTION_WAKE))
            .build()
    }
}

/** Significant motion through the framework (one-shot, wake-up, no permission; passive-sources.md row 1). */
class AndroidSignificantMotion(context: Context) : TriggerSensor {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    private var listener: TriggerEventListener? = null

    override val available: Boolean get() = sensor != null

    override fun request(onTrigger: (elapsedNanos: Long) -> Unit): Boolean {
        val s = sensor ?: return false
        val l = object : TriggerEventListener() {
            override fun onTrigger(event: TriggerEvent) = onTrigger(event.timestamp)
        }
        listener = l
        return manager.requestTriggerSensor(l, s)
    }

    override fun cancel() {
        val s = sensor ?: return
        listener?.let { manager.cancelTriggerSensor(it, s) }
        listener = null
    }
}

/**
 * Foreground service of type health that runs only while a sleep session runs. It shows the card, listens to
 * significant motion and keeps a heartbeat. Started and stopped by [SleepService.sync] only.
 */
class SleepTrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recorder: NightMotion? = null
    private var trackerId = -1L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SleepCard.ensureChannel(this)
        val bedAt = intent?.getLongExtra(EXTRA_BED_AT, Long.MIN_VALUE)?.takeIf { it != Long.MIN_VALUE }
            ?.toLocalDateTimeFromMinutes()
        ServiceCompat.startForeground(this, SleepCard.NOTIFICATION_ID, SleepCard.build(this, bedAt), ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
        running = true
        val tracker = intent?.getLongExtra(EXTRA_TRACKER, -1L) ?: -1L
        val attach = intent?.action == ACTION_ATTACH_STEPS
        if (tracker < 0) {
            // started without a session (the system restarting a sticky service, or the step permission granted
            // during the night): the records decide
            scope.launch {
                val run = appContainer.repository.runningSleep(LocalDateTime.now())
                withContext(Dispatchers.Main) {
                    if (run == null) stopSelf()
                    else {
                        val night = recorder
                        if (night == null) begin(run.first.id) else if (attach) night.attachSteps()
                        getSystemService(NotificationManager::class.java)
                            .notify(SleepCard.NOTIFICATION_ID, SleepCard.build(this@SleepTrackingService, run.second.bedAt))
                    }
                }
            }
        } else if (recorder == null) {
            begin(tracker)
        }
        return START_STICKY
    }

    private fun begin(tracker: Long) {
        trackerId = tracker
        val repo = appContainer.repository
        scope.launch { SleepServiceLog.write(repo, tracker, SleepServiceLog.KIND, SleepServiceLog.START) }
        val app = applicationContext
        val r = NightMotion(
            significant = AndroidSignificantMotion(this),
            steps = AndroidWakeUpStepDetector(this),
            stepsAllowed = { ActivityPermission.stepsAllowed(app) },
            bucketMs = repo.config.stepBucketSeconds * 1000L,
            latencyUs = repo.config.stepReportLatencySeconds * 1_000_000,
            toWallMs = { MotionRecorder.toWallMs(it, System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos()) },
            sink = object : NightMotion.Sink {
                override fun motion(atMs: Long) { scope.launch { SleepServiceLog.write(repo, tracker, SleepServiceLog.MOTION, 1.0, atMs) } }
                override fun steps(bucket: StepBucket) {
                    // the last bucket is written from onDestroy, after the service scope is cancelled
                    CoroutineScope(Dispatchers.IO).launch { SleepServiceLog.write(repo, tracker, SleepServiceLog.STEPS, bucket.count.toDouble(), bucket.startMs, bucket.endMs) }
                }
                override fun sources(mask: Int) { scope.launch { SleepServiceLog.write(repo, tracker, SleepServiceLog.SOURCES, mask.toDouble()) } }
            },
        )
        val mask = r.start()
        if (mask and NightMotion.SIGNIFICANT == 0) Log.w(TAG, "no significant motion sensor")
        if (mask and NightMotion.STEPS == 0) Log.i(TAG, "wake-up step detector not listened to (permission or sensor)")
        recorder = r
        current = r
        SleepHeartbeat.schedule(this, repo.config.sleepHeartbeatMinutes)
    }

    override fun onDestroy() {
        running = false
        recorder?.stop()
        recorder = null
        current = null
        SleepHeartbeat.cancel(this)
        val tracker = trackerId
        val repo = appContainer.repository
        if (tracker >= 0) CoroutineScope(Dispatchers.IO).launch { SleepServiceLog.write(repo, tracker, SleepServiceLog.KIND, SleepServiceLog.STOP) }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TRACKER = "tracker"
        const val EXTRA_BED_AT = "bedAt"
        /** Sent after ACTIVITY_RECOGNITION is granted during a running night: adds the step detector. */
        const val ACTION_ATTACH_STEPS = "io.github.kaptanlimonata.iz.SLEEP_ATTACH_STEPS"

        /** True from the service's first start command until it is destroyed (read by sync and the heartbeat). */
        @Volatile var running = false
            private set

        /** The running night, for the heartbeat: a step bucket is not kept in memory past its window. */
        @Volatile private var current: NightMotion? = null

        fun flushDueSteps(nowWallMs: Long) { current?.flushDue(nowWallMs) }
    }
}

/** Starts the service while a sleep session runs and stops it otherwise. */
object SleepService {
    /** Every sleep change (app, card button, import, restore) re-checks the service. */
    fun attach(context: Context, repo: IzRepository) {
        val app = context.applicationContext
        repo.addSleepChangeListener { sync(app, repo) }
    }

    suspend fun sync(context: Context, repo: IzRepository) {
        val run = repo.runningSleep(LocalDateTime.now())
        val intent = Intent(context, SleepTrackingService::class.java)
        if (run == null) {
            if (SleepTrackingService.running) context.stopService(intent)
            return
        }
        val (tracker, sleep) = run
        intent.putExtra(SleepTrackingService.EXTRA_TRACKER, tracker.id)
        sleep.bedAt?.let { intent.putExtra(SleepTrackingService.EXTRA_BED_AT, it.toEpochMinutes()) }
        if (SleepTrackingService.running) {
            // already in the foreground: only the card's text may change (restart moves the bedtime)
            context.getSystemService(NotificationManager::class.java).notify(SleepCard.NOTIFICATION_ID, SleepCard.build(context, sleep.bedAt))
            return
        }
        try {
            context.startForegroundService(intent)
        } catch (e: IllegalStateException) {
            // Android refuses a foreground service started from the background; the next foreground sync starts it.
            Log.w(TAG, "sleep service not started: ${e.message}")
        }
    }
}

/** The heartbeat alarm of the running sleep service (exact while idle when the app may use exact alarms). */
object SleepHeartbeat {
    private const val REQUEST = 4004

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, SleepServiceReceiver::class.java).setAction(SleepServiceReceiver.ACTION_HEARTBEAT),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(context: Context, minutes: Int) {
        val am = context.getSystemService(AlarmManager::class.java)
        val at = System.currentTimeMillis() + minutes * 60_000L
        if (ReminderScheduler.canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context))
    }

    fun cancel(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(pending(context))
}

/** The card's "Kalktım" button, the card's swipe-away, and the heartbeat. */
class SleepServiceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = context.appContainer.repository
                val now = LocalDateTime.now().withSecond(0).withNano(0)
                when (intent.action) {
                    // the same path as "Kalktım" in the app: mis-tap rule, morning alarm and service stop follow the change
                    ACTION_WAKE -> repo.runningSleep(now)?.let { repo.wakeUp(it.first.id, now) } ?: SleepService.sync(context, repo)
                    ACTION_REDISPLAY -> if (SleepTrackingService.running) {
                        val run = repo.runningSleep(now)
                        if (run != null) context.getSystemService(NotificationManager::class.java)
                            .notify(SleepCard.NOTIFICATION_ID, SleepCard.build(context, run.second.bedAt))
                    }
                    ACTION_HEARTBEAT -> {
                        val run = repo.runningSleep(now)
                        if (run == null) {
                            // the session ended without a record change (it passed its open limit): stop the service
                            SleepService.sync(context, repo)
                            return@launch
                        }
                        if (SleepTrackingService.running) {
                            SleepServiceLog.write(repo, run.first.id, SleepServiceLog.KIND, SleepServiceLog.BEAT)
                            SleepTrackingService.flushDueSteps(System.currentTimeMillis())
                            SleepHeartbeat.schedule(context, repo.config.sleepHeartbeatMinutes)
                        } else {
                            SleepServiceLog.write(repo, run.first.id, SleepServiceLog.KIND, SleepServiceLog.LOST)
                            SleepService.sync(context, repo)
                        }
                    }
                }
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        const val ACTION_WAKE = "io.github.kaptanlimonata.iz.SLEEP_WAKE"
        const val ACTION_REDISPLAY = "io.github.kaptanlimonata.iz.SLEEP_REDISPLAY"
        const val ACTION_HEARTBEAT = "io.github.kaptanlimonata.iz.SLEEP_HEARTBEAT"
    }
}
