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
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Mood screens on the rhythm (tracking.md section 4): a measurement's day and place come from its time against the
 * wake-up; the sky star shows today's rhythm, the page names each record's place, and "Ölçüm gir" saves a new
 * measurement. Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class MoodScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private var moodId = 0L

    private fun today(h: Int, m: Int): LocalDateTime = LocalDate.now().atTime(LocalTime.of(h, m))

    @Before fun setUp(): Unit = runBlocking {
        repo.seedIfEmpty()
        val sleep = repo.allTrackers().first { it.builtinKey == "sleep" }
        repo.clearRecords(sleep)
        val mood = repo.allTrackers().firstOrNull { it.builtinKey == BuiltinKey.MOOD }
            ?: repo.getTracker(repo.addTracker(Tracker(name = "Ruh hali", type = TrackerType.MOOD, color = 0xFFE6E3FFL, icon = "smile", builtinKey = BuiltinKey.MOOD)))!!
        moodId = mood.id
        repo.clearRecords(mood)
        // woke at 00:30 today: the rhythm's positions are 02:00, 06:00, 10:00, 14:00 (firstOffset 90, interval 240)
        repo.addSleep(sleep.id, LocalDate.now().minusDays(1).atTime(17, 0), today(0, 30))
        repo.addMood(moodId, MoodPoint(0.6f, 0.4f), today(2, 5), "")
        repo.addMood(moodId, MoodPoint(-0.3f, -0.5f), today(6, 10), "yorgun ama mutlu")
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun shows(text: String) {
        if (device.wait(Until.findObject(By.textContains(text)), 8000) != null) return
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        val seen = Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList()
        throw AssertionError("shows \"$text\"; screen: $seen")
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    @Test fun theRhythmPlacesMeasurementsAndANewOneIsSaved() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // the uncompiled debug build's first frame can take up to 10 s on the emulator: wait for the app's window first
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        shows("bugünün ritmi")
        shot("sky_mood")

        device.findObject(By.descStartsWith("Ruh hali,")).click()
        shows("1. ölçüm")
        shows("2. ölçüm · yorgun ama mutlu")
        shot("field_mood")
        // a rhythm record's row opens its editor (edit_mood): the note is changed, then the record is deleted
        device.findObject(By.textContains("2. ölçüm")).click()
        shows("Kaydı düzenle")
        shot("edit_mood")
        // typed through the keyboard (UiObject2's setText does not reach a Compose text field): appended to the note
        (device.wait(Until.findObject(By.desc("Not")), 8000) ?: throw AssertionError("no " + "Not")).click()
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END)
        instr.uiAutomation.executeShellCommand("input text %sdinlendim").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        shows("yorgun ama mutlu dinlendim")
        device.pressBack()
        device.findObject(By.text("Kaydet")).click()
        shows("2. ölçüm · yorgun ama mutlu dinlendim")
        assertEquals("yorgun ama mutlu dinlendim", runBlocking { repo.getMoods(moodId) }.single { it.at == today(6, 10) }.note)
        device.findObject(By.textContains("2. ölçüm")).click()
        shows("Kaydı düzenle")
        device.findObject(By.text("Sil")).click()
        shows("Kayıt silinsin mi?")
        device.findObjects(By.text("Sil")).last().click()
        device.wait(Until.gone(By.textContains("2. ölçüm")), 5000)
        assertEquals("one record left", 1, runBlocking { repo.getMoods(moodId) }.size)

        device.findObject(By.text("Ölçüm gir")).click()
        assertNotNull("entry opens", device.wait(Until.findObject(By.text("Kaydet")), 5000))
        shot("mood_entry")
        // pick a point on the field, then save
        device.click(device.displayWidth * 3 / 4, device.displayHeight * 2 / 5)
        device.findObject(By.text("Kaydet")).click()
        device.wait(Until.findObject(By.text("Ölçüm gir")), 5000)
        assertEquals("a new measurement", 2, runBlocking { repo.getMoods(moodId) }.size)
    }
}
