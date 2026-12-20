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
import io.github.kaptanlimonata.iz.tracking.ActivityPermission
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import io.github.kaptanlimonata.iz.tracking.NightMotion
import io.github.kaptanlimonata.iz.tracking.SleepCard
import io.github.kaptanlimonata.iz.tracking.SleepServiceLog
import io.github.kaptanlimonata.iz.tracking.SleepTrackingService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The first-launch permissions flow for "Fiziksel aktivite": the permissions
 * page opens at the first launch; a refusal there leaves the night on significant motion only and the page is not
 * shown again; a grant during a running night from Settings › İzinler reaches the service (its sources sample gains
 * the permitted bit) and keeps the card (architecture/tracking.md section 5).
 *
 * Revoking a runtime permission kills the app process, so the test cannot revoke it itself: when the permission is
 * granted the test is skipped; run it after `adb shell pm revoke io.github.kaptanlimonata.iz.debug android.permission.ACTIVITY_RECOGNITION`.
 * The test clears the "don't ask again" flags itself.
 */
@RunWith(AndroidJUnit4::class)
class ActivityPermissionFlowTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private var sleepId = 0L

    @Before fun setUp(): Unit = runBlocking {
        assumeTrue("needs Android 10+", Build.VERSION.SDK_INT >= 29)
        assumeTrue("run after pm revoke (see the class comment)", !ActivityPermission.granted(ctx))
        // a refusal from an earlier run leaves "don't ask again" (USER_FIXED) and the system dialog never opens;
        // clearing flags of a permission that is not granted leaves the process alive
        instr.uiAutomation.executeShellCommand(
            "pm clear-permission-flags ${ctx.packageName} ${Manifest.permission.ACTIVITY_RECOGNITION} user-set user-fixed"
        ).close()
        if (Build.VERSION.SDK_INT >= 33) instr.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        repo.seedIfEmpty()
        val t = repo.allTrackers().first { it.builtinKey == "sleep" }
        sleepId = t.id
        repo.clearRecords(t)
        PermissionCatalog.forgetFirstLaunch(ctx)
        ctx.stopService(Intent(ctx, SleepTrackingService::class.java))
        waitFor("service stopped before the test") { !serviceRunning() }
    }

    @After fun tearDown(): Unit = runBlocking {
        // a skipped test (permission already granted) never set the tracker up
        if (sleepId != 0L) repo.getTracker(sleepId)?.let { repo.clearRecords(it) }
        device.pressHome()
    }

    private fun serviceRunning(): Boolean =
        @Suppress("DEPRECATION")
        ctx.getSystemService(ActivityManager::class.java).getRunningServices(50)
            .any { it.service.className == SleepTrackingService::class.java.name && it.foreground }

    private fun card(): Notification? = nm.activeNotifications.firstOrNull { it.id == SleepCard.NOTIFICATION_ID }?.notification

    private fun waitFor(what: String, timeoutMs: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(100) }
        throw AssertionError("timed out: $what; screen: " + screenTexts())
    }

    private fun running(): Boolean = runBlocking { repo.runningSleep(LocalDateTime.now()) != null }

    private fun openHome() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // the debug build runs uncompiled from the APK: its first frame after a fresh install took 5.5-10 s on the
        // emulator (release 1.7 s); the test checks the flow, not the start-up time, so it waits for the app's window
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        device.waitForIdle()
    }

    /** Fails with what the screen showed, taken when the wait is over (not before it). */
    private fun <T> required(what: String, found: T?): T = found ?: throw AssertionError("$what; screen: ${screenTexts()}")

    /** Taps the first node showing [text] (a relaunch can leave a stale one for a moment). */
    private fun tapText(text: String) {
        repeat(5) {
            val n = device.wait(Until.findObject(By.text(text)), 8000)
            if (n == null) throw AssertionError("shows $text; screen: " + screenTexts())
            try { n.click(); return } catch (_: androidx.test.uiautomator.StaleObjectException) { Thread.sleep(500) }
        }
        throw AssertionError("$text stayed stale")
    }

    /** The texts on screen, for a failure report. */
    private fun screenTexts(): List<String> {
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        return Regex("(text|resource-id)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList()
    }

    private fun onSky() = device.wait(Until.findObject(By.desc("Ayarlar")), 8000) != null

    private fun dialogButton(id: String) = device.wait(Until.findObject(By.res("com.android.permissioncontroller", id)), 5000)

    /** True when İz's activity is resumed again, i.e. the system dialog over it has closed (read from the app's own lifecycle). */
    private fun appResumed(): Boolean {
        var resumed = false
        instr.runOnMainSync {
            resumed = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).any { it is MainActivity }
        }
        return resumed
    }

    private fun waitUntil(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(200) }
        return cond()
    }

    /*
     * Answering the system dialog: on the emulator a click on the dialog is often lost on a fresh install whatever the
     * timing, and a repeated click could land on İz's page below (the deny button's
     * centre (540, 1471) is inside "Şimdi değil"). So refusing uses the back key, which does not depend on a position and
     * counts as a refusal; granting clicks "Allow" and reads the result from the permission state, clicking again only
     * while the dialog is still shown and the permission is still not granted.
     */

    /** Refuses the system dialog with the back key and waits for İz to come back. */
    private fun refuseDialog() {
        required("system dialog for Fiziksel aktivite", dialogButton("permission_deny_button"))
        waitUntil(10_000) { !appResumed() }
        device.pressBack()
        if (!waitUntil(10_000) { appResumed() }) throw AssertionError("İz did not come back after the refusal; screen: ${screenTexts()}")
    }

    /** The dialog's allow button as an accessibility node, in whichever window shows it. */
    private fun allowNode(): android.view.accessibility.AccessibilityNodeInfo? =
        listOf("permission_allow_button", "permission_allow_foreground_only_button").firstNotNullOfOrNull { id ->
            instr.uiAutomation.windows.firstNotNullOfOrNull { w -> w.root?.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/$id")?.firstOrNull() }
        }

    /**
     * Grants through the system dialog; the result is read from the permission state. The click is the button's own
     * accessibility action, not a touch at its position: the dialog is drawn before it takes touches, and a touch 1 s
     * after it was displayed, and one after it had the input focus, went to İz's page below and opened the exact-alarm
     * screen.
     */
    private fun grantDialog() {
        repeat(3) {
            required("system dialog to grant", dialogButton("permission_allow_button") ?: dialogButton("permission_allow_foreground_only_button"))
            // the window list can lag behind the tree UiDevice reads: wait for the node
            val end = System.currentTimeMillis() + 5_000
            var found = allowNode()
            while (found == null && System.currentTimeMillis() < end) { Thread.sleep(200); found = allowNode() }
            val node: android.view.accessibility.AccessibilityNodeInfo = required("allow button node", found)
            node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
            if (waitUntil(10_000) { ActivityPermission.granted(ctx) }) return
        }
        throw AssertionError("permission not granted after three clicks; screen: ${screenTexts()}")
    }

    private fun endSleep() {
        runBlocking { repo.wakeUp(sleepId, LocalDateTime.now().withSecond(0).withNano(0)) }
        waitFor("no running sleep") { !running() }
        waitFor("service stopped") { !serviceRunning() }
    }

    private fun sources(): List<Int> = runBlocking { repo.getPassiveSamples(sleepId) }
        .filter { it.kind == SleepServiceLog.SOURCES }.sortedBy { it.id }.map { it.value!!.toInt() }

    @Test fun firstLaunchAsksOnceAndAGrantReachesTheRunningNight() {
        // the first launch opens the permissions page; refused there, the page is not shown again
        openHome()
        required("permissions page at the first launch", device.wait(Until.findObject(By.text("İzinler")), 8000))
        tapText("Fiziksel aktivite")
        refuseDialog()
        assertFalse(ActivityPermission.granted(ctx))
        tapText("Şimdi değil")
        if (!onSky()) throw AssertionError("the sky after the flow; screen: ${screenTexts()}")
        assertTrue(PermissionCatalog.firstLaunchDone(ctx))

        openHome()
        if (!onSky()) throw AssertionError("the sky, not the permissions page, at the second launch; screen: ${screenTexts()}")
        assertNull("no permissions page again", device.findObject(By.text("İz'in çalışması için")))

        // the night runs without the step detector
        runBlocking { repo.goToBed(sleepId, LocalDateTime.now().withSecond(0).withNano(0)) }
        waitFor("session runs") { running() }
        waitFor("service in foreground") { serviceRunning() }
        waitFor("sources written") { sources().isNotEmpty() }
        assertEquals("refused: neither the permitted bit nor the step detector", 0, sources().last() and (NightMotion.PERMITTED or NightMotion.STEPS))

        // granted from Settings › İzinler while the night runs: the service re-reads the permission, the card keeps its text
        waitFor("card posted") { card() != null }
        val text = card()!!.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        device.findObject(By.desc("Ayarlar")).click()
        device.wait(Until.findObject(By.text("Ayarlar")), 5000)
        device.findObject(By.scrollable(true))?.scrollUntil(androidx.test.uiautomator.Direction.DOWN, Until.findObject(By.text("İzinler")))
        tapText("İzinler")
        tapText("Fiziksel aktivite")
        grantDialog()
        waitFor("permission granted") { ActivityPermission.granted(ctx) }
        waitFor("the running night saw the grant") { sources().last() and NightMotion.PERMITTED != 0 }
        assertTrue("service still in foreground", serviceRunning())
        // the service re-posts the card when it adds the step detector: read it once it is posted again (a read during
        // the re-post finds no card)
        waitFor("card keeps the bed time ($text)") { card()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() == text }
        endSleep()
    }
}
