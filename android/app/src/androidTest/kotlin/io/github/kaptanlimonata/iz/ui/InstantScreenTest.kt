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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Su and Kilo (tracking.md section 1 "İçilen su", "Profil ve kilo"): a hold on the water star adds 200 ml and the sky
 * shows today's sum; the water page's quick amounts add to it; "Tartıldım" saves a weight that the sky and the page show;
 * a record is changed from the records. Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class InstantScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private fun id(key: String) = runBlocking { repo.allTrackers().first { it.builtinKey == key }.id }

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        repo.allTrackers().filter { it.builtinKey == BuiltinKey.WATER || it.builtinKey == BuiltinKey.WEIGHT || it.builtinKey == BuiltinKey.SLEEP }.forEach { repo.clearRecords(it) }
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
                (device.findObject(By.text(text)) ?: device.findObject(By.textStartsWith(text)) ?: throw AssertionError("not found: $text")).click()
                device.waitForIdle(); return
            } catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$text stayed stale")
    }

    private fun hold(name: String) {
        val star = device.wait(Until.findObject(By.descStartsWith("$name,")), 8000) ?: throw AssertionError("no star $name")
        val b = star.visibleBounds
        device.swipe(b.centerX(), b.centerY(), b.centerX(), b.centerY(), 240)
        device.waitForIdle()
    }

    @Test fun waterAndWeight() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")

        hold("Su")
        // the sky's value, not the whisper: a busy emulator can show the whisper for less time than the check takes
        if (device.wait(Until.findObject(By.desc("Su, 200 ml")), 8000) == null) throw AssertionError("the water star does not say 200 ml")
        (device.wait(Until.findObject(By.descStartsWith("Su,")), 8000) ?: throw AssertionError("not found")).click()
        shows("Bugün · 1 kez")
        tap("330 ml")
        shows("530 ml")
        shows("Bugün · 2 kez")
        shot("field_water")
        assertEquals(530.0, runBlocking { repo.waterByDay(java.time.LocalDate.now(), java.time.LocalDate.now()).values.sum() }, 0.01)
        device.pressBack()

        device.wait(Until.findObject(By.descStartsWith("Kilo,")), 8000)!!.click()
        shows("henüz yok")
        tap("Tartıldım")
        shows("Kilo (kg)")
        repeat(2) { (device.wait(Until.findObject(By.desc("Kilo, bir artır")), 8000) ?: throw AssertionError("no " + "Kilo, bir artır")).click() }
        repeat(3) { (device.wait(Until.findObject(By.desc("Kilo, artır")), 8000) ?: throw AssertionError("no " + "Kilo, artır")).click() }
        shows("72,3")
        shot("add_weight")
        tap("Kaydet")
        shows("72,3 kg")
        shows("Son ölçüm")
        shot("field_weight")

        // the record is changed from the records page
        (device.wait(Until.findObject(By.desc("Kayıtlar")), 8000) ?: throw AssertionError("no " + "Kayıtlar")).click()
        shows("Kilo kayıtları")
        tap("72,3 kg")
        shows("Kaydı düzenle")
        (device.wait(Until.findObject(By.desc("Kilo, azalt")), 8000) ?: throw AssertionError("no " + "Kilo, azalt")).click()
        tap("Kaydet")
        shows("72,2 kg")
        assertEquals(72.2, runBlocking { repo.observeInstants(id(BuiltinKey.WEIGHT)).first() }.single().value!!, 0.001)
    }
}
