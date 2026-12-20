package io.github.kaptanlimonata.iz.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The place screen (province and district with the time spent, no map, no coordinate shown): a
 * Timeline file chosen in the system's file picker is imported and summed up; the districts and provinces show their
 * time; a stay is added by hand from the district list and deleted from the records; "Hakkında" names the boundary
 * data's source and licence. The Timeline file is a made-up one, never the user's. Every step finds
 * its element again and waits for what the screen shows.
 */
@RunWith(AndroidJUnit4::class)
class PlaceScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    /** The name MediaStore gave the made-up file (it adds " (n)" when an older copy it cannot delete is there). */
    private var fileName = "iz_test_timeline.json"

    // Yakutiye (Erzurum), then a trip, then İpekyolu (Van), then Bucharest (abroad); recent days so they fall in the 14-day range
    private fun timeline(): String {
        val d = java.time.LocalDate.now().minusDays(3)
        val e = d.plusDays(1)
        return """{"semanticSegments":[
          {"startTime":"${d}T08:00:00.000+03:00","endTime":"${d}T12:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,
           "visit":{"hierarchyLevel":0,"topCandidate":{"placeLocation":{"latLng":"39.9050°, 41.2650°"}}}},
          {"startTime":"${d}T12:00:00.000+03:00","endTime":"${d}T17:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,
           "activity":{"start":{"latLng":"39.9050°, 41.2650°"},"end":{"latLng":"38.4950°, 43.3800°"}}},
          {"startTime":"${d}T17:00:00.000+03:00","endTime":"${e}T09:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,
           "visit":{"hierarchyLevel":0,"topCandidate":{"placeLocation":{"latLng":"38.4950°, 43.3800°"}}}},
          {"startTime":"${e}T12:00:00.000+02:00","endTime":"${e}T18:00:00.000+02:00","startTimeTimezoneUtcOffsetMinutes":120,
           "visit":{"hierarchyLevel":0,"topCandidate":{"placeLocation":{"latLng":"44.4268°, 26.1025°"}}}}],
          "rawSignals":[]}"""
    }

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        for (s in repo.observePlaceStays().first()) repo.deletePlaceStay(s.id)
        // the made-up file in Downloads, through MediaStore (no permission needed for the app's own download)
        val r = ctx.contentResolver
        removeCopies()
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName); put(MediaStore.Downloads.MIME_TYPE, "application/json")
        })!!
        r.openOutputStream(uri)!!.use { it.write(timeline().toByteArray()) }
        r.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)!!.use { c -> if (c.moveToFirst()) fileName = c.getString(0) }
        // the cleanup left no other copy: MediaStore kept the name it was asked for (with 22 copies left it gave
        // "iz_test_timeline (23).json")
        assertEquals("iz_test_timeline.json", fileName)
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    @After fun tearDown() = removeCopies()

    /**
     * Every copy of the made-up file, whoever owns it. Copies left by earlier installs are no longer the app's, so
     * MediaStore will not delete them; the shell can. executeShellCommand runs no shell: it splits on spaces and passes
     * quotes as they are, so `sh -c '…'` never ran rm. find gets the pattern as one argument and matches
     * it itself, names with " (n)" in them included; the shell's delete goes through the media provider, which drops
     * the rows too.
     */
    private fun removeCopies() {
        instr.uiAutomation.executeShellCommand("find /sdcard/Download -maxdepth 1 -name iz_test_timeline*.json -delete").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        ctx.contentResolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?", arrayOf("iz_test_timeline%"))
    }

    /** [sel] found within [ms], the test process's accessibility cache cleared before every look. */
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

    private fun shows(text: String, timeoutMs: Long = 8000) {
        if (find(By.textContains(text), timeoutMs) != null) return
        throw AssertionError("shows \"$text\"; screen: ${screen()}")
    }

    private fun tap(text: String) {
        shows(text)
        // found again on every try: a list that is recomposing turns the object stale between finding and clicking
        repeat(3) {
            try {
                (find(By.text(text), 0) ?: find(By.textStartsWith(text), 0) ?: find(By.textContains(text), 0) ?: throw AssertionError("not found: $text")).click()
                device.waitForIdle(); return
            } catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$text stayed stale")
    }

    private fun clickDesc(prefix: String) = (find(By.descStartsWith(prefix)) ?: throw AssertionError("not found: $prefix; screen: ${screen()}")).click()

    /** Types into the field; no back press after it: when no keyboard is up, back closes the sheet (the sheet rises with the keyboard). */
    private fun type(desc: String, text: String) {
        clickDesc(desc)
        instr.uiAutomation.executeShellCommand("input text ${text.replace(" ", "%s")}").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        device.waitForIdle()
    }

    @Test fun importAddAndDelete() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        clickDesc("Konum,")
        tap("Zaman Çizelgesi'ni içe aktar")
        tap("Dosya seç")
        // the system's file picker opens on "Recent", which in a full run is full of the other tests' screenshots
        // (dump: iz_mood_entry.png, iz_edit_mood.png, …): the file is looked up with the picker's own search
        (device.wait(Until.findObject(By.desc("Search")), 15_000) ?: throw AssertionError("the picker has no search")).click()
        instr.uiAutomation.executeShellCommand("input text iz_test_timeline").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_ENTER)
        // the one copy, by its pattern and not its name: setUp left no other (the search box holds "iz_test_timeline"
        // without ".json", so it does not count)
        val copy = By.text(java.util.regex.Pattern.compile("iz_test_timeline.*\\.json"))
        find(copy, 15_000) ?: throw AssertionError("the picker does not list $fileName; screen: ${screen()}")
        val copies = device.findObjects(copy)
        assertEquals("copies the picker lists: ${copies.map { it.text }}", 1, copies.size)
        copies.single().click()
        shows("İçe aktarıldı", 20_000)
        shows("İl ve ilçe kalışı")
        shows("Yurt dışı")
        device.pressBack()

        shows("Kaldığın yerler")
        shows("Yakutiye")
        shows("pekyolu")      // without the dotted capital İ: the test does not depend on that letter
        shows("İllere göre")
        shows("Erzurum")

        // a stay of the user's own, from the district list
        tap("Elle ekle")
        type("İlçe", "Talas")    // ASCII: adb types no Turkish letters; the list folds them (ü → u)
        tap("Talas, Kayseri")
        tap("Kaydet")
        // the sheet closes only after addPlaceStay has returned (AddPlaceSheet: onClose after the write), so its
        // "Ayrılış" field going is the saved state. "Talas" alone is no such state: the sheet's own chip and field
        // say it before Kaydet (without Kaydet the check fails: expected 1 but was 0)
        if (!gone(By.text("Ayrılış"))) throw AssertionError("the sheet stayed open after Kaydet; screen: ${screen()}")
        val manual = runBlocking { repo.observePlaceStays().first() }.filter { it.source == "manual" }
        assertEquals(1, manual.size)
        assertEquals("Talas", manual.single().district)

        // deleted from the records
        clickDesc("Kayıtlar")
        tap("Talas, Kayseri")
        tap("Sil")
        // the row leaves the list only when the delete has reached the stays' flow: the saved state, as above
        if (!gone(By.text("Talas, Kayseri"))) throw AssertionError("the stay stayed in the records; screen: ${screen()}")
        assertTrue(runBlocking { repo.observePlaceStays().first() }.none { it.source == "manual" })
    }
}
