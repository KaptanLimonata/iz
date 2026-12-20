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
 * The relation screens reached from the sky and from a field page (screens.md: "bağ çizgisine dokunma", "'Bağlar'
 * satırı"; components.md "Bağ çizgisi"): a tap on a link line opens its screen and back returns to the sky; a field
 * page's "Bağlar" lists the links of the field and opens them, back returns to the page.
 * Every step finds its element again, with a cleared accessibility cache, and reads the screen. Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class RelationWiringTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)

    @Before fun setUp(): Unit = runBlocking {
        ctx.appContainer.repository.ensureBuiltins()
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun screen(): List<String> {
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        return Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList()
    }

    /**
     * [sel] on screen, looked up afresh: the test process's accessibility cache went stale on the emulator (a row
     * on screen was found only after `clearCache`), so every try clears it first.
     */
    private fun find(sel: androidx.test.uiautomator.BySelector, ms: Long = 15_000): androidx.test.uiautomator.UiObject2? {
        val end = android.os.SystemClock.uptimeMillis() + ms
        while (true) {
            if (android.os.Build.VERSION.SDK_INT >= 34) instr.uiAutomation.clearCache()
            device.findObject(sel)?.let { return it }
            if (android.os.SystemClock.uptimeMillis() >= end) return null
            Thread.sleep(250)
        }
    }

    /** [sel] no longer on screen within [ms]. */
    private fun gone(sel: androidx.test.uiautomator.BySelector, ms: Long): Boolean {
        val end = android.os.SystemClock.uptimeMillis() + ms
        while (find(sel, 0) != null) { if (android.os.SystemClock.uptimeMillis() >= end) return false; Thread.sleep(250) }
        return true
    }

    private fun shows(text: String) {
        if (find(By.textContains(text)) != null) return
        throw AssertionError("shows \"$text\"; screen: ${screen()}")
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    private fun clickDesc(desc: String) {
        repeat(3) {
            val o = find(By.desc(desc)) ?: throw AssertionError("no \"$desc\"; screen: ${screen()}")
            try { o.click(); device.waitForIdle(); return } catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$desc stayed stale")
    }

    private fun tapText(text: String) {
        repeat(3) {
            val o = find(By.text(text)) ?: throw AssertionError("no \"$text\"; screen: ${screen()}")
            try { o.click(); device.waitForIdle(); return } catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$text stayed stale")
    }

    /** Swipes down until [text] shows (at most 10). */
    private fun scrollTo(text: String) {
        repeat(10) {
            if (find(By.text(text), 0) != null) return
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 3, 25)
            device.waitForIdle()
        }
    }

    /** The sky is up: its "Durum" button shows and no relation screen's title is on screen. */
    private fun onTheSky(title: String) {
        if (find(By.desc("Durum")) != null && gone(By.text(title), 5_000)) return
        throw AssertionError("not back on the sky; screen: ${screen()}")
    }

    private fun start() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        if (find(By.desc("Durum")) == null) throw AssertionError("no sky; screen: ${screen()}")
    }

    @Test fun aLinkLineOnTheSkyOpensItsScreenAndBackReturns() {
        start()
        shot("sky_links")
        // a line is drawn only when both of its stars are on the sky (the watch's steps may be absent); heart rate has
        // no star and no line (tracking.md section 8: three lines)
        assertTrue("no heart rate star", find(By.descStartsWith("Nabız,"), 2_000) == null)
        assertTrue("no heart rate line", find(By.desc("Bağ: Uykuda nabız"), 0) == null)
        val stars = mapOf("Adım ve yerler" to listOf("Adım,", "Konum,"))
        for ((title, ends) in stars) if (ends.any { find(By.descStartsWith(it), 2_000) == null })
            assertTrue("a line without one of its stars: $title", find(By.desc("Bağ: $title"), 0) == null)
        val drawn = listOf("Sabah rengi ve gece", "Adım ve yerler", "Son ekran ve uykuya geçiş")
            .filter { t -> stars[t]?.all { find(By.descStartsWith(it), 2_000) != null } ?: true }
        assertTrue("the sleep and mood line and the screen and sleep line are drawn: $drawn", drawn.containsAll(listOf("Sabah rengi ve gece", "Son ekran ve uykuya geçiş")))
        for (title in drawn) {
            clickDesc("Bağ: $title")
            shows(title)
            if (title == "Sabah rengi ve gece") shot("link_from_sky")
            device.pressBack()
            onTheSky(title)
        }
    }

    @Test fun aFieldPagesLinksOpenTheirScreens() {
        start()
        // the sleep star's description starts with its name ("Uyku, ...")
        val sleep = find(By.descStartsWith("Uyku,")) ?: throw AssertionError("no sleep star; screen: ${screen()}")
        sleep.click(); device.waitForIdle()
        // the page first shows its empty state and its nights a moment later (3.6 s on the emulator), pushing "Bağlar"
        // down: with records, the test scrolls only once the nights show
        val hasNights = runBlocking {
            val repo = ctx.appContainer.repository
            repo.getSleeps(repo.allTrackers().first { it.builtinKey == io.github.kaptanlimonata.iz.domain.BuiltinKey.SLEEP }.id).isNotEmpty()
        }
        if (hasNights) shows("Geceler")
        scrollTo("Bağlar")
        shows("Bağlar")
        // sleep has three links: both of sleep and mood and the last screen; heart rate is not one (test (h))
        for (t in listOf("Sabah rengi ve gece", "Uyku ve günün ritmi", "Son ekran ve uykuya geçiş")) { scrollTo(t); shows(t) }
        assertTrue("no heart rate link under Bağlar", find(By.text("Uykuda nabız"), 1_000) == null)
        shot("field_links")
        scrollTo("Uyku ve günün ritmi")
        tapText("Uyku ve günün ritmi")
        // the relation screen: its title is the page's title and the field page's "Bağlar" is gone
        if (!gone(By.text("Bağlar"), 10_000)) throw AssertionError("the relation screen did not open; screen: ${screen()}")
        shows("Uyku ve günün ritmi")
        device.pressBack()
        shows("Bağlar")
        device.pressBack()
        onTheSky("Bağlar")
    }
}
