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
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The status screen (architecture/status.md): the sky's "Durum" opens it; it shows the overall state and
 * the four dimensions with their state and sentence (no Toparlanma: heart rate is not in İz), the days' overall states and the key of the states, no numbers
 * of the computation; a dimension whose data waits for a permission leads to the permissions page.
 * Every step finds its element again and reads the screen's state from what it shows.
 * Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class StatusScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)

    @Before fun setUp(): Unit = runBlocking {
        ctx.appContainer.repository.ensureBuiltins()
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun shows(text: String) {
        if (device.wait(Until.findObject(By.textContains(text)), 15_000) != null) return
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("shows \"$text\"; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    /** Swipes down until [text] shows (at most 8). */
    private fun scrollTo(text: String) {
        repeat(8) {
            if (device.findObject(By.textContains(text)) != null) return
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 3, 25)
            device.waitForIdle()
        }
    }

    private fun screenTexts(): List<String> {
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        return Regex("text=\"([^\"]+)\"").findAll(dump).map { it.groupValues[1] }.toList()
    }

    @Test fun theStatusOpensFromTheSkyAndShowsStatesNotNumbers() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        (device.wait(Until.findObject(By.desc("Durum")), 15_000) ?: throw AssertionError("no Durum button")).click()

        // filled once the computation is done: the overall line carries a state's name
        shows("Genel durum:")
        for (d in listOf("Dinlenme", "Ritim", "Hareket", "Denge")) shows(d)
        assertTrue("no Toparlanma dimension: ${screenTexts()}", screenTexts().none { "Toparlanma" in it })
        shot("status")
        // the computation's numbers (s, r, M, S) never show; the status sentences may name amounts, the title rows do not
        val titles = screenTexts().filter { it.startsWith("Genel durum:") }
        assertTrue("no number in the overall state: $titles", titles.none { t -> t.any { it.isDigit() } })

        scrollTo("Hâller")
        shows("Günlere göre genel durum")
        for (l in listOf("belirgin iyi", "olağan", "belirgin düşük", "öğreniyor", "veri yok")) shows(l)

        // a dimension waiting for a permission leads to the permissions page
        val toPermission = device.findObject(By.textContains("İzni aç"))
        if (toPermission != null) {
            toPermission.click()
            shows("İzinler")
        }
    }
}
