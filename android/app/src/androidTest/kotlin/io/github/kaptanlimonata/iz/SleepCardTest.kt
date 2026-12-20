package io.github.kaptanlimonata.iz

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.tracking.SleepCard
import io.github.kaptanlimonata.iz.tracking.SleepServiceLog
import io.github.kaptanlimonata.iz.tracking.SleepServiceReceiver
import io.github.kaptanlimonata.iz.tracking.SleepTrackingService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The sleep card (architecture/tracking.md section 3): a foreground service of type health runs only while a
 * sleep session runs; its notification carries "Kalktım", comes back when swiped away, and the service
 * writes its own start, heartbeat and stop samples. Runs against the debug app's real container.
 */
@RunWith(AndroidJUnit4::class)
class SleepCardTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private var sleepId = 0L

    @Before fun setUp(): Unit = runBlocking {
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        repo.seedIfEmpty()
        val t = repo.allTrackers().first { it.builtinKey == "sleep" }
        sleepId = t.id
        repo.clearRecords(t)
        // start from a stopped service whatever the code under test does
        ctx.stopService(Intent(ctx, SleepTrackingService::class.java))
        waitFor("service stopped before the test") { !serviceRunning() }
        nm.cancel(SleepCard.NOTIFICATION_ID)
    }

    @After fun tearDown(): Unit = runBlocking {
        repo.clearRecords(repo.getTracker(sleepId)!!)
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressHome()
    }

    private fun serviceRunning(foregroundOnly: Boolean = true): Boolean =
        @Suppress("DEPRECATION")
        ctx.getSystemService(ActivityManager::class.java).getRunningServices(50)
            .any { it.service.className == SleepTrackingService::class.java.name && (it.foreground || !foregroundOnly) }

    private fun card(): Notification? = nm.activeNotifications.firstOrNull { it.id == SleepCard.NOTIFICATION_ID }?.notification

    private fun waitFor(what: String, timeoutMs: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(100) }
        throw AssertionError("timed out: $what")
    }

    private fun now(): LocalDateTime = LocalDateTime.now().withSecond(0).withNano(0)

    private suspend fun startSleep(minutesAgo: Long) {
        repo.goToBed(sleepId, now().minusMinutes(minutesAgo))
        waitFor("service in foreground") { serviceRunning() }
        waitFor("card posted") { card() != null }
    }

    @Test fun startingSleepShowsTheCardAndRunsTheService(): Unit = runBlocking {
        startSleep(30)
        val n = card()!!
        assertEquals("Şu anda yatıyorsun", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf("Kalktım"), n.actions.map { it.title.toString() })
        assertTrue("card cannot be cleared by the app's own clear-all", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull("swiping the card is caught", n.deleteIntent)
    }

    @Test fun cardWakeButtonEndsTheSessionAndStopsTheService(): Unit = runBlocking {
        startSleep(30)
        card()!!.actions.single().actionIntent.send()
        waitFor("session closed") { runBlocking { repo.latestSleep(sleepId)?.wakeAt != null } }
        waitFor("service stopped") { !serviceRunning() }
        waitFor("card removed") { card() == null }
    }

    @Test fun misTapOnTheCardDeletesTheSession(): Unit = runBlocking {
        if (LocalDateTime.now().second >= 50) Thread.sleep(12_000)   // stay inside one minute
        startSleep(0)
        card()!!.actions.single().actionIntent.send()
        waitFor("mis-tap deleted the session") { runBlocking { repo.getSleeps(sleepId).isEmpty() } }
        waitFor("service stopped") { !serviceRunning() }
    }

    @Test fun swipedCardComesBack(): Unit = runBlocking {
        startSleep(30)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.openNotification()
        val title = device.wait(Until.findObject(By.text("Şu anda yatıyorsun")), 5000)
        assertNotNull("card visible in the shade", title)
        val b = title.visibleBounds
        device.swipe(b.left + 10, b.centerY(), device.displayWidth - 10, b.centerY(), 20)
        Thread.sleep(1500)
        waitFor("card shown again after the swipe") { card() != null }
        assertTrue(serviceRunning())
    }

    @Test fun endingSleepInTheAppStopsTheService(): Unit = runBlocking {
        startSleep(30)
        repo.wakeUp(sleepId, now())
        waitFor("service stopped") { !serviceRunning() }
        waitFor("card removed") { card() == null }
    }

    /** The system restarts a sticky service without its intent; with no running sleep it must not stay. */
    @Test fun restartedServiceWithoutARunningSleepStops(): Unit = runBlocking {
        ctx.startForegroundService(Intent(ctx, SleepTrackingService::class.java))
        Thread.sleep(3000)   // let it start: checking at once would pass before the service exists
        waitFor("service stopped by itself") { !serviceRunning(foregroundOnly = false) }
        waitFor("card removed") { card() == null }
    }

    /** Restarted without its intent while a sleep runs: it takes the session up again and keeps its heartbeat. */
    @Test fun restartedServiceWithARunningSleepResumes(): Unit = runBlocking {
        repo.goToBed(sleepId, now().minusMinutes(30))
        waitFor("service in foreground") { serviceRunning() }
        ctx.stopService(Intent(ctx, SleepTrackingService::class.java))
        waitFor("service stopped") { !serviceRunning() }
        ctx.startForegroundService(Intent(ctx, SleepTrackingService::class.java))
        waitFor("start sample after the restart") {
            runBlocking { repo.getPassiveSamples(sleepId).count { it.kind == SleepServiceLog.KIND && it.value == SleepServiceLog.START } >= 2 }
        }
        assertTrue(serviceRunning())
    }

    /** A session that ran past its open limit ends without any record change: the next heartbeat stops the service. */
    @Test fun heartbeatWithoutARunningSleepStopsTheService(): Unit = runBlocking {
        startSleep(30)
        val dao = ctx.appContainer.database.sessionDao()
        val s = dao.latest(sleepId)!!
        dao.update(s.copy(startAt = s.startAt!! - 21 * 60))   // now older than the 20 h limit, no listener runs
        ctx.sendBroadcast(Intent(ctx, SleepServiceReceiver::class.java).setAction(SleepServiceReceiver.ACTION_HEARTBEAT))
        waitFor("service stopped by the heartbeat") { !serviceRunning() }
    }

    @Test fun serviceWritesStartHeartbeatAndStopSamples(): Unit = runBlocking {
        startSleep(30)
        waitFor("start sample") { runBlocking { repo.getPassiveSamples(sleepId).any { it.kind == SleepServiceLog.KIND && it.value == SleepServiceLog.START } } }
        ctx.sendBroadcast(Intent(ctx, SleepServiceReceiver::class.java).setAction(SleepServiceReceiver.ACTION_HEARTBEAT))
        waitFor("heartbeat sample") { runBlocking { repo.getPassiveSamples(sleepId).any { it.kind == SleepServiceLog.KIND && it.value == SleepServiceLog.BEAT } } }
        repo.wakeUp(sleepId, now())
        waitFor("stop sample") { runBlocking { repo.getPassiveSamples(sleepId).any { it.kind == SleepServiceLog.KIND && it.value == SleepServiceLog.STOP } } }
        assertNull(card())
    }
}
