package io.github.kaptanlimonata.iz.ui

import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Settings › Benim bilgilerim (profile): one birth date and one height, not records; saved through the
 * repository's checks. Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class ProfileScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        repo.setProfile(LocalDate.of(1990, 1, 1), 170.0, LocalDate.now())
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun shows(text: String) {
        if (device.wait(Until.findObject(By.textContains(text)), 8000) != null) return
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("shows \"$text\"; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    @Test fun birthDateAndHeightAreSaved() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        device.wait(Until.findObject(By.desc("Ayarlar")), 8000)!!.click()
        shows("Ses ve titreşim")   // the settings page is drawn before it is scrolled
        repeat(3) {
            try { device.findObjects(By.scrollable(true)).maxByOrNull { it.visibleBounds.height() }?.scrollUntil(Direction.DOWN, Until.findObject(By.text("Benim bilgilerim"))); return@repeat }
            catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        shows("1 Ocak 1990 · boy 170 cm")
        (device.wait(Until.findObject(By.text("Benim bilgilerim")), 8000) ?: throw AssertionError("not found")).click()
        shows("Doğum tarihi")
        // the date typed through the keyboard
        device.wait(Until.findObject(By.desc("Doğum tarihi")), 8000)!!.click()
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END)
        repeat(12) { device.pressKeyCode(android.view.KeyEvent.KEYCODE_DEL) }
        instr.uiAutomation.executeShellCommand("input text 15.03.2001").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        // no back press: with no keyboard up it would close the sheet; the sheet rises with the keyboard
        device.waitForIdle()
        repeat(5) { (device.wait(Until.findObject(By.desc("Boy, artır")), 8000) ?: throw AssertionError("no " + "Boy, artır")).click() }
        shows("175")
        shot("profile")
        (device.wait(Until.findObject(By.text("Kaydet")), 8000) ?: throw AssertionError("not found")).click()
        shows("15 Mart 2001 · boy 175 cm")
        val p = runBlocking { repo.profile() }!!
        assertEquals(LocalDate.of(2001, 3, 15).toEpochDay(), p.birthDate)
        assertEquals(175.0, p.heightCm!!, 0.01)
    }
}
