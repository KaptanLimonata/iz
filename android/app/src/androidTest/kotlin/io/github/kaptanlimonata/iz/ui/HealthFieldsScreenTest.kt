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
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Adım (tracking.md section 1): the sky and the page show today's steps from Health Connect's store; a
 * day's steps are corrected from "Günlere göre" and go back to the source. Heart rate is not in İz.
 * Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class HealthFieldsScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val zone = ZoneId.systemDefault()
    private fun ms(t: LocalTime) = LocalDate.now().atTime(t).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        repo.ensureHealthTrackers()
        repo.revertPassiveOverride(IzRepository.STEPS_KIND, LocalDate.now())
        val day0 = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        repo.replaceHealthWindow(day0, day0 + 86_400_000L,
            listOf(StepRecord("iz-test-steps", ms(LocalTime.of(0, 10)), ms(LocalTime.of(0, 40)), 1200, StepDevice.PHONE)), null)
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

    private fun tap(text: String) {
        shows(text)
        // found again on every try: a list that is recomposing turns the object stale between finding and clicking
        repeat(3) {
            try {
                (device.findObject(By.text(text)) ?: device.findObject(By.textStartsWith(text)) ?: device.findObject(By.textContains(text)) ?: throw AssertionError("not found: $text")).click()
                device.waitForIdle(); return
            } catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$text stayed stale")
    }

    @Test fun steps() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        shows("1.200")

        (device.wait(Until.findObject(By.descStartsWith("Adım,")), 8000) ?: throw AssertionError("not found")).click()
        shows("Kendiliğinden")
        shows("1.200")
        shot("field_steps")
        tap("Günlere göre")
        tap(LocalDate.now().let { "${it.dayOfMonth} " })
        shows("Kaynak: 1.200")
        (device.wait(Until.findObject(By.desc("Adım")), 8000) ?: throw AssertionError("no " + "Adım")).click()
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END)
        repeat(8) { device.pressKeyCode(android.view.KeyEvent.KEYCODE_DEL) }
        instr.uiAutomation.executeShellCommand("input text 1500").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        device.pressBack()
        tap("Kaydet")
        shows("düzeltildi · kaynak 1.200")
        assertEquals(1500.0, runBlocking { repo.stepsDays(LocalDate.now(), LocalDate.now(), zone).single().value }!!, 0.01)
        tap(LocalDate.now().let { "${it.dayOfMonth} " })
        tap("Kaynağa dön")
        device.wait(Until.gone(By.textContains("düzeltildi")), 5000)
        assertEquals(1200.0, runBlocking { repo.stepsDays(LocalDate.now(), LocalDate.now(), zone).single().value }!!, 0.01)
        device.pressBack(); device.pressBack()
    }
}
