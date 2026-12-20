package io.github.kaptanlimonata.iz.tracking

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.R
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.reminders.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The cards of the running sessions other than sleep (architecture/tracking.md section 3; sleep's card is the sleep
 * service's notification, [SleepCard]). One card per running session, tagged [TAG] with the tracker id; an
 * ordinary ongoing notification without a service. Swiped away, its delete intent shows it again; "Bitir" ends the
 * session through the same path as the app. Every session change re-syncs the cards.
 */
object SessionCards {
    const val TAG = "iz_session"
    const val CHANNEL = "session_card"
    const val END_LABEL = "Bitir"

    /** PendingIntent request codes: a base per kind plus the tracker id. */
    private const val OPEN_REQUEST_BASE = 5000
    private const val END_REQUEST_BASE = 6000
    private const val REDISPLAY_REQUEST_BASE = 7000

    fun attach(context: Context, repo: IzRepository) {
        val app = context.applicationContext
        repo.addSessionChangeListener { sync(app, repo) }
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Oturum kartları", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Bir oturum sürerken görünen kart ve Bitir düğmesi"
                setShowBadge(false)
            })
        }
    }

    /** Posts a card for every running session other than sleep and removes the cards of sessions no longer running. */
    suspend fun sync(context: Context, repo: IzRepository) {
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val running = repo.runningSessions(LocalDateTime.now()).filter { it.first.type == TrackerType.SESSION }
        val ids = running.map { it.first.id.toInt() }.toSet()
        for (n in nm.activeNotifications) if (n.tag == TAG && n.id !in ids) nm.cancel(TAG, n.id)
        for ((t, s) in running) {
            val id = t.id.toInt()
            val open = PendingIntent.getActivity(
                context, OPEN_REQUEST_BASE + id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val card = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_footprint)
                .setContentTitle(t.name)
                .setContentText(s.startAt?.let { Tr.sinceTime(it.toLocalDateTimeFromMinutes().toLocalTime()) })
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(open)
                // Android 14+ lets the user swipe an ongoing card away: the delete intent shows it again
                .setDeleteIntent(broadcast(context, SessionCardReceiver.ACTION_REDISPLAY, t.id))
                .addAction(0, END_LABEL, broadcast(context, SessionCardReceiver.ACTION_END, t.id))
                .build()
            nm.notify(TAG, id, card)
        }
        // nothing changes a record when a session passes its open limit: an alarm at the first such moment re-syncs
        val expiry = running.mapNotNull { (t, s) -> s.startAt?.let { it + repo.sessionLimits(t).openLimitMinutes } }.minOrNull()
        scheduleExpiry(context, expiry?.toLocalDateTimeFromMinutes()?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli())
    }

    private fun scheduleExpiry(context: Context, atMs: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = broadcast(context, SessionCardReceiver.ACTION_REDISPLAY, 0)
        if (atMs == null) { am.cancel(pi); return }
        // a minute late is fine: the card only has to go once the session is no longer running
        val at = atMs + 1_000
        if (ReminderScheduler.canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun broadcast(context: Context, action: String, trackerId: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, (if (action == SessionCardReceiver.ACTION_END) END_REQUEST_BASE else REDISPLAY_REQUEST_BASE) + trackerId.toInt(),
            Intent(context, SessionCardReceiver::class.java).setAction(action).putExtra(SessionCardReceiver.EXTRA_TRACKER, trackerId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/** A session card's "Bitir" button and its swipe-away. */
class SessionCardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = context.appContainer.repository
                val trackerId = intent.getLongExtra(EXTRA_TRACKER, -1)
                when (intent.action) {
                    ACTION_END -> if (trackerId > 0) repo.endSession(trackerId, LocalDateTime.now().withSecond(0).withNano(0))
                    ACTION_REDISPLAY -> SessionCards.sync(context, repo)
                }
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        const val ACTION_END = "io.github.kaptanlimonata.iz.SESSION_END"
        const val ACTION_REDISPLAY = "io.github.kaptanlimonata.iz.SESSION_REDISPLAY"
        const val EXTRA_TRACKER = "tracker"
    }
}
