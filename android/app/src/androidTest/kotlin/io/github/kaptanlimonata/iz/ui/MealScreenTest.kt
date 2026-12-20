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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A meal entered afterwards (tracking.md section 1 "Yemek"): Elle ekle opens the entry, the catalog search finds
 * by synonym and without Turkish letters, a food's unit and quantity add an item with its kcal, an item is removed with
 * ×, and the saved meal counts on the meal page. Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class MealScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val mealId get() = runBlocking { repo.allTrackers().first { it.builtinKey == BuiltinKey.MEAL }.id }

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        repo.allTrackers().filter { it.builtinKey == BuiltinKey.MEAL || it.builtinKey == BuiltinKey.SLEEP }.forEach { repo.clearRecords(it) }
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

    private fun search(text: String) {
        (device.wait(Until.findObject(By.desc("Yemek ara")), 8000) ?: throw AssertionError("no " + "Yemek ara")).click()
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END)
        repeat(12) { device.pressKeyCode(android.view.KeyEvent.KEYCODE_DEL) }
        instr.uiAutomation.executeShellCommand("input text $text").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        device.pressBack()
    }

    @Test fun aMealEnteredAfterwards() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        device.wait(Until.findObject(By.descStartsWith("Yemek,")), 8000)!!.click()
        shows("Elle ekle")
        tap("Elle ekle")
        shows("Yendikten sonra da girilebilir")
        shows("Henüz kalem yok")
        shot("meal_new")

        tap("Katalogdan ekle")
        shows("Bütün yemekler")
        shot("food_pick")
        search("cay")
        shows("İçecekler · 1 çay bardağı")   // the catalog's "Çay": found without Turkish letters
        shot("food_search_fold")
        search("spagetti")
        shows("eşanlam: spagetti")
        shot("food_search")
        tap("Makarna")
        shows("Ekle")
        shot("food_item")
        // the sheet's "Ekle" (the page under it has none): looked up after the sheet has come in
        device.wait(Until.findObject(By.text("Ekle")), 8000)
        device.findObjects(By.text("Ekle")).last().click()
        shows("Makarna eklendi")
        device.pressBack()

        shows("1 kalem")
        shows("Makarna")
        shot("food_added")
        val items = runBlocking { repo.mealItems(repo.getSleeps(mealId).single().id) }
        assertEquals(1, items.size)
        tap("Kaydet")
        shows("1 öğün")
        shot("field_meal")

        // the item is removed from the stored meal
        tap("Makarna")
        shows("Ne yendi")
        val remove = device.wait(Until.findObject(By.desc("Makarna kalemini sil")), 8000)
        if (remove == null) {
            val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
            throw AssertionError("no remove button; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
        }
        remove.click()
        shows("0 kalem")
        assertEquals(0, runBlocking { repo.mealItems(repo.getSleeps(mealId).single().id) }.size)
    }
}
