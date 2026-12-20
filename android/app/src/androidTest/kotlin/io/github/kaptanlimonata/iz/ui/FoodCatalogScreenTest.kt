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
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The user's food catalog (tracking.md section 1 "Yemek"): Settings › Yemek kataloğu lists the foods by category;
 * an edited ready food carries "düzenlendi" and goes back with "Varsayılana dön"; a food the user adds is under "Benim".
 * Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class FoodCatalogScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        // the catalog starts as foods.json: no edits, no own foods
        for (f in repo.foods(includeHidden = true)) {
            if (f.key != null && f.edited) repo.revertFood(f.key)
        }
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

    /** Scrolls the page down with plain swipes until [text] shows (at most 10; a list built lazily can miss scrollUntil). */
    private fun scrollTo(text: String) {
        device.waitForIdle()
        repeat(10) {
            if (device.findObject(By.text(text)) != null) return
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 3, 25)
            device.waitForIdle()
        }
    }

    /**
     * Scrolls the horizontal chip row until the chip [text] shows, then taps it. The row is looked up again on every
     * step: a page that recomposes turns an object found before stale (scrollUntil threw StaleObjectException).
     */
    private fun chip(text: String) {
        repeat(12) { step ->
            if (device.findObject(By.text(text)) != null) {
                // a press during the page's way back can miss the chip: press until the chip reads as selected
                repeat(3) {
                    tap(text)
                    if (device.wait(Until.hasObject(By.selected(true).hasChild(By.text(text))), 3000)) return
                }
                throw AssertionError("chip $text never became selected")
            }
            try {
                val row = device.findObjects(By.scrollable(true)).minByOrNull { it.visibleBounds.height() } ?: return@repeat
                val b = row.visibleBounds
                // first towards the start (a row left scrolled right), then towards the end
                val (from, to) = if (step < 4) b.left + 40 to b.right - 40 else b.right - 40 to b.left + 40
                device.swipe(from, b.centerY(), to, b.centerY(), 20)
            } catch (_: androidx.test.uiautomator.StaleObjectException) { }
            device.waitForIdle()
        }
        tap(text)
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

    /** Types into the field labelled [desc] through the keyboard (a Compose field does not take UiObject2's text). */
    private fun type(desc: String, text: String) {
        (device.wait(Until.findObject(By.desc(desc)), 8000) ?: throw AssertionError("no " + desc)).click()
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END)
        repeat(8) { device.pressKeyCode(android.view.KeyEvent.KEYCODE_DEL) }
        instr.uiAutomation.executeShellCommand("input text ${text.replace(" ", "%s")}").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        device.pressBack()
    }

    @Test fun editRevertAndAddAFood() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        device.wait(Until.findObject(By.desc("Ayarlar")), 8000)!!.click()
        shows("Ses ve titreşim")   // the settings page is drawn before it is scrolled
        scrollTo("Yemek kataloğu")
        tap("Yemek kataloğu")
        shows("Tümü")
        shows("Mercimek çorbası")
        shot("catalog")

        // edit a ready food: its kcal per 100 g
        chip("Pilav, makarna ve tahıllar")
        tap("Makarna")
        shows("Varsayılan")
        type("kcal / 100 g", "170")
        tap("Kaydet")
        shows("düzenlendi")
        assertEquals(170.0, runBlocking { repo.foods().single { it.name == "Makarna" }.kcalPer100g }!!, 0.01)
        shot("catalog_edited")

        // back to foods.json's values
        tap("Makarna")
        scrollTo("Varsayılana dön")
        tap("Varsayılana dön")
        device.wait(Until.gone(By.text("düzenlendi")), 5000)
        assertTrue(runBlocking { !repo.foods().single { it.name == "Makarna" }.edited })

        // a food of the user's own
        (device.wait(Until.findObject(By.desc("Yemek ekle")), 8000) ?: throw AssertionError("no " + "Yemek ekle")).click()
        shows("Yemek ekle")
        type("Ad", "Ev keki")
        tap("Tatlılar")
        type("kcal / 100 g", "380")
        tap("+ dilim")
        type("dilim gram", "60")
        shot("catalog_new")
        scrollTo("Kaydet")
        tap("Kaydet")
        chip("Benim")
        shows("Ev keki")
        assertTrue(runBlocking { repo.foods().any { it.name == "Ev keki" && it.key == null } })
    }
}
