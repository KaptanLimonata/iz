package io.github.kaptanlimonata.iz.ui

import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The ready session fields on the sky (tracking.md section 2): a 0.7 s hold starts and ends a session, the star
 * says what runs; a start the exclusivity rule refuses (a meal while asleep) says why and changes nothing; an end in the
 * same minute is a mis-tap and is not kept; the field's page opens with start, manual entry and records.
 * Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class SessionScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository

    private fun id(key: String) = runBlocking { repo.allTrackers().first { it.builtinKey == key }.id }

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        for (t in repo.allTrackers().filter { it.builtinKey in setOf(BuiltinKey.SLEEP, BuiltinKey.READING, BuiltinKey.MEAL) }) repo.clearRecords(t)
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    /** [text] on screen, looked up afresh each try: the test process's accessibility cache can go stale. */
    private fun shows(text: String) {
        val end = android.os.SystemClock.uptimeMillis() + 8000
        while (true) {
            if (android.os.Build.VERSION.SDK_INT >= 34) instr.uiAutomation.clearCache()
            if (device.findObject(By.textContains(text)) != null) return
            if (android.os.SystemClock.uptimeMillis() >= end) break
            Thread.sleep(200)
        }
        shot("fail_shows")
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("shows \"$text\"; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
    }

    /** A star's label (its accessibility description) is [desc], looked up afresh each try. */
    private fun starSays(desc: String) {
        val end = android.os.SystemClock.uptimeMillis() + 8000
        while (true) {
            if (android.os.Build.VERSION.SDK_INT >= 34) instr.uiAutomation.clearCache()
            if (device.findObject(By.desc(desc)) != null) return
            if (android.os.SystemClock.uptimeMillis() >= end) break
            Thread.sleep(200)
        }
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("no star \"$desc\"; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    /**
     * A 1.2 s hold on the star whose accessibility label starts with [name]: a down, 1.2 s, then the up, injected directly.
     * A UiAutomator swipe of 240 steps took 9.6 to 14.4 s on the emulator, longer than the 3.2 s
     * whisper the hold shows, so what the test saw depended on when in that swipe the hold acted.
     */
    private fun hold(name: String) {
        val star = device.wait(Until.findObject(By.descStartsWith("$name,")), 8000) ?: throw AssertionError("no star $name")
        val b = star.visibleBounds
        val x = b.exactCenterX(); val y = b.exactCenterY()
        val down = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, t: Long) {
            val e = android.view.MotionEvent.obtain(down, t, action, x, y, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            if (!instr.uiAutomation.injectInputEvent(e, true)) throw AssertionError("the $name hold was not injected")
            e.recycle()
        }
        send(android.view.MotionEvent.ACTION_DOWN, down)
        Thread.sleep(1200)
        send(android.view.MotionEvent.ACTION_UP, android.os.SystemClock.uptimeMillis())
    }

    private fun running(key: String) = runBlocking { repo.runningSessions(LocalDateTime.now()).any { it.first.builtinKey == key } }

    private fun openSky() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
    }

    @Test fun holdStartsAndEndsAndTheRulesSpeak() {
        openSky()
        shows("Kitap")
        shot("sky_ready_fields")

        // a mis-tap: started and ended in the same minute, not kept. The two holds start early in a minute so a slow
        // emulator does not carry the end into the next one (then the session is kept, which is the rule too)
        while (java.time.LocalTime.now().second > 15) Thread.sleep(500)
        hold("Kitap")
        shows("Okuyorsun")
        hold("Kitap")
        device.wait(Until.gone(By.textContains("Okuyorsun")), 8000)
        assertEquals("a mis-tap is not kept", 0, runBlocking { repo.getSleeps(id(BuiltinKey.READING)) }.size)

        // a started session runs and says so; ended a few minutes later, it is kept
        runBlocking { repo.startSession(id(BuiltinKey.READING), LocalDateTime.now().minusMinutes(36).withSecond(0).withNano(0)) }
        shows("Okuyorsun")
        shot("sky_reading")
        hold("Kitap")
        device.wait(Until.gone(By.textContains("Okuyorsun")), 8000)
        assertEquals(false, running(BuiltinKey.READING))
        assertEquals(1, runBlocking { repo.getSleeps(id(BuiltinKey.READING)) }.size)

        // asleep: a meal is refused and the sky says why
        runBlocking { repo.goToBed(id(BuiltinKey.SLEEP), LocalDateTime.now().withSecond(0).withNano(0)) }
        shows("Yatıyorsun")
        // what lasts is checked, not the 3.2 s whisper the test process's accessibility tree can miss: the meal did not
        // start and its star says until when; the whisper's text is in the screenshot
        starSays("Yemek, uykudan sonra")
        hold("Yemek")
        shot("locked")
        assertEquals(false, running(BuiltinKey.MEAL))
        starSays("Yemek, uykudan sonra")
        runBlocking { repo.wakeUp(id(BuiltinKey.SLEEP), LocalDateTime.now().withSecond(0).withNano(0)) }

        // the field's page
        (device.wait(Until.findObject(By.descStartsWith("Kitap,")), 8000) ?: throw AssertionError("not found")).click()
        shows("Başla")
        shows("Elle ekle")
        shows("Kayıtlar")
        shot("field_reading")
        // the page fills from the store after it is drawn: wait for the value rather than reading at once
        shows("36 dk")
    }
}
