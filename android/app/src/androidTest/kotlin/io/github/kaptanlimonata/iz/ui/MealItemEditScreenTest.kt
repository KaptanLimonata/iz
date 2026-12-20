package io.github.kaptanlimonata.iz.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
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
import java.time.LocalDateTime

/**
 * A meal item is corrected in place (tracking.md section 1 "Yemek"): the item's row opens its unit, quantity
 * and grams; Kaydet changes it through `updateMealItem`, kcal follows the calorie rule. Every step finds its element
 * again and waits for what the screen shows.
 */
@RunWith(AndroidJUnit4::class)
class MealItemEditScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private var itemId = 0L
    private var mealSession = 0L

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        val meal = repo.allTrackers().first { it.builtinKey == BuiltinKey.MEAL }
        repo.clearRecords(meal)
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        mealSession = repo.addPastSession(meal.id, now.minusMinutes(30), now.minusMinutes(10))
        val makarna = repo.foods().first { it.key == "makarna" }
        itemId = repo.addMealItem(mealSession, makarna, "tabak", 1.0)!!.id
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    /**
     * [sel] found within [ms], the test process's accessibility cache cleared before every look: in a full run the cache
     * kept an old tree (the stepper's "1,25" after the second press), so a bare findObject
     * could read a value or bounds the screen no longer has.
     */
    private fun find(sel: BySelector, ms: Long = 8000): UiObject2? {
        val end = SystemClock.uptimeMillis() + ms
        while (true) {
            if (Build.VERSION.SDK_INT >= 34) instr.uiAutomation.clearCache()
            device.findObject(sel)?.let { return it }
            if (SystemClock.uptimeMillis() >= end) return null
            Thread.sleep(250)
        }
    }

    private fun gone(sel: BySelector, ms: Long = 8000): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (true) {
            if (Build.VERSION.SDK_INT >= 34) instr.uiAutomation.clearCache()
            if (device.findObject(sel) == null) return true
            if (SystemClock.uptimeMillis() >= end) return false
            Thread.sleep(250)
        }
    }

    private fun screen(): List<String> {
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        return Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList()
    }

    private fun shows(sel: BySelector, what: String): UiObject2 = find(sel) ?: throw AssertionError("shows $what; screen: ${screen()}")
    private fun shows(text: String) { shows(By.textContains(text), "\"$text\"") }

    private fun tap(text: String) {
        shows(text)
        // found again on every try: a list that is recomposing turns the object stale between finding and clicking
        repeat(3) {
            try {
                (find(By.text(text), 0) ?: find(By.textStartsWith(text), 0) ?: find(By.textContains(text), 0) ?: throw AssertionError("not found: $text")).click()
                device.waitForIdle(); return
            } catch (_: StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$text stayed stale")
    }

    private fun clickDesc(desc: String) = shows(By.desc(desc), "desc \"$desc\"").click()

    @Test fun anItemIsCorrectedInPlace() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        clickDesc("Yemek, 1 öğün")
        tap("Makarna")                       // the meal's row on the meal page
        shows("Ne yendi")
        tap("1 tabak")                       // the item's row in the entry
        shows("Kalemi düzenle")
        // two presses, each finding the button again (it moves as the number's width changes) and each waiting for the
        // stepper to show its new value before the next one
        clickDesc("Miktar, artır")
        shows(By.text("1,25"), "the stepper at 1,25")
        clickDesc("Miktar, artır")
        shows(By.text("1,5"), "the stepper at 1,5")
        tap("Kaydet")
        // the sheet closes only after updateMealItem has returned (FoodItemSheet: onAdded after the write), so its title
        // going is the saved state. "1,5 tabak" alone is no such state: the sheet's own preview line says it before
        // Kaydet (without Kaydet the check fails: expected 1.5 but was 1.0)
        if (!gone(By.text("Kalemi düzenle"))) throw AssertionError("the sheet stayed open after Kaydet; screen: ${screen()}")
        val item = runBlocking { repo.mealItems(mealSession) }.single()
        assertEquals(1.5, item.quantity, 0.001)
        assertEquals("tabak", item.unit)
        shows("1,5 tabak")                   // the entry's row
    }
}
