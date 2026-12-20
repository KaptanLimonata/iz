package io.github.kaptanlimonata.iz.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.tracking.SessionCards
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * Hobiler, the session field that takes heart rate's place (tracking.md sections 1 and 2): a hold on its star starts it, the sky says "Hobiyle uğraşıyorsun" and its card is in the notification
 * shade; a second hold ends it; a past one is added on its page; it does not start while asleep. Neither the sky nor the
 * fields list shows heart rate, even with an earlier version's heart rate field in the database.
 * Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class HobbyScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val HOBBY = "hobby"

    private fun id(key: String) = runBlocking { repo.allTrackers().first { it.builtinKey == key }.id }
    private fun hobbySessions() = runBlocking { repo.getSleeps(id(HOBBY)).size }
    private fun running(key: String) = runBlocking { repo.runningSessions(LocalDateTime.now()).any { it.first.builtinKey == key } }
    private fun now() = LocalDateTime.now().withSecond(0).withNano(0)

    @Before fun setUp(): Unit = runBlocking {
        if (Build.VERSION.SDK_INT >= 33) instr.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        PermissionCatalog.markFirstLaunchDone(ctx)
        // an earlier version's heart rate field, visible, as a device upgraded from an earlier version has it
        val db = ctx.appContainer.database
        if (db.trackerDao().getAll().none { it.builtinKey == "heart_rate" })
            db.trackerDao().insert(Tracker(name = "Nabız", type = TrackerType.PASSIVE, color = 0xFFFFD6DCL, icon = "heart", builtinKey = "heart_rate"))
        repo.ensureBuiltins()
        if (running(BuiltinKey.SLEEP)) repo.wakeUp(id(BuiltinKey.SLEEP), now())
        for (t in repo.allTrackers().filter { it.builtinKey == HOBBY }) repo.clearRecords(t)
    }

    @After fun tearDown(): Unit = runBlocking {
        if (running(BuiltinKey.SLEEP)) repo.wakeUp(id(BuiltinKey.SLEEP), now())
        for (t in repo.allTrackers().filter { it.builtinKey == HOBBY }) repo.clearRecords(t)
        device.pressHome()
    }

    /** [sel] found within [ms], the accessibility cache cleared before each look. */
    private fun find(sel: BySelector, ms: Long = 8000): UiObject2? {
        val end = SystemClock.uptimeMillis() + ms
        while (true) {
            if (Build.VERSION.SDK_INT >= 34) instr.uiAutomation.clearCache()
            device.findObject(sel)?.let { return it }
            if (SystemClock.uptimeMillis() >= end) return null
            Thread.sleep(200)
        }
    }

    private fun screen(): List<String> {
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        return Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList()
    }

    private fun shows(text: String) { find(By.textContains(text)) ?: throw AssertionError("shows \"$text\"; screen: ${screen()}") }
    private fun starSays(desc: String) { find(By.desc(desc)) ?: throw AssertionError("no star \"$desc\"; screen: ${screen()}") }

    private fun waitFor(what: String, ms: Long = 8000, cond: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (cond()) return; Thread.sleep(200) }
        throw AssertionError("timed out: $what; screen: ${screen()}")
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    /** A 1.2 s hold on the star whose label starts with [name], injected directly. */
    private fun hold(name: String) {
        val star = find(By.descStartsWith("$name,")) ?: throw AssertionError("no star $name; screen: ${screen()}")
        val b = star.visibleBounds
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, t: Long) {
            val e = android.view.MotionEvent.obtain(down, t, action, b.exactCenterX(), b.exactCenterY(), 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            if (!instr.uiAutomation.injectInputEvent(e, true)) throw AssertionError("the $name hold was not injected")
            e.recycle()
        }
        send(android.view.MotionEvent.ACTION_DOWN, down)
        Thread.sleep(1200)
        send(android.view.MotionEvent.ACTION_UP, SystemClock.uptimeMillis())
    }

    private fun hobbyCard() = nm.activeNotifications.any { it.tag == SessionCards.TAG &&
        it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() == "Hobiler" }

    private fun openSky() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        find(By.desc("Durum"), 15_000) ?: throw AssertionError("no sky; screen: ${screen()}")
    }

    @Test fun aHoldStartsHobbyWithItsCardAndAnotherEndsIt() {
        openSky()
        assertTrue("no heart rate star on the sky", find(By.descStartsWith("Nabız,"), 1_500) == null)
        hold("Hobiler")
        shows("Hobiyle uğraşıyorsun")
        assertTrue(running(HOBBY))
        waitFor("the Hobiler card") { hobbyCard() }
        shot("hobby_running")
        hold("Hobiler")
        waitFor("Hobiler ended") { !running(HOBBY) }
        waitFor("the card gone") { !hobbyCard() }
        // started and ended in the same minute it is a mis-tap and not kept (tracking.md section 2); one started half an
        // hour ago and ended by a hold is kept
        runBlocking { repo.startSession(id(HOBBY), now().minusMinutes(30)) }
        shows("Hobiyle uğraşıyorsun")
        hold("Hobiler")
        waitFor("Hobiler ended") { !running(HOBBY) }
        assertEquals(1, hobbySessions())
    }

    @Test fun aPastHobbyIsAddedOnItsPage() {
        openSky()
        (find(By.descStartsWith("Hobiler,")) ?: throw AssertionError("no Hobiler star; screen: ${screen()}")).click()
        shows("Elle ekle")
        shot("field_hobby")
        find(By.text("Elle ekle"))!!.click()
        shows("Kaydet")
        find(By.text("Kaydet"))!!.click()
        waitFor("the past hobby saved") { hobbySessions() == 1 }
    }

    @Test fun hobbyDoesNotStartWhileAsleep() {
        runBlocking { repo.goToBed(id(BuiltinKey.SLEEP), now()) }
        openSky()
        starSays("Hobiler, uykudan sonra")
        hold("Hobiler")
        assertEquals(false, running(HOBBY))
        starSays("Hobiler, uykudan sonra")
    }

    @Test fun theFieldsListHasHobbyAndNoHeartRate() {
        openSky()
        (find(By.desc("Ayarlar")) ?: throw AssertionError("no settings button")).click()
        // "Alanlar" is near the end of the settings page: scrolled to, a swipe at a time
        var alanlar = find(By.text("Alanlar"), 1_000)
        repeat(8) { if (alanlar == null) { device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 20); alanlar = find(By.text("Alanlar"), 1_000) } }
        (alanlar ?: throw AssertionError("no Alanlar; screen: ${screen()}")).click()
        shows("Hobiler")
        assertTrue("no heart rate in the fields list", find(By.text("Nabız"), 1_500) == null)
        shot("fields_hobby")
    }
}
