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
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.ScreenEvent
import io.github.kaptanlimonata.iz.domain.ScreenEventType
import io.github.kaptanlimonata.iz.domain.ScreenTime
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
 * Ekran süresi and Bildirim (design field_screen, field_notif): the sky and the pages show today's collected
 * screen minutes and notification count from `passive_samples`; a day is corrected from "Günlere göre" and goes back
 * to the source. Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class PassiveFieldsScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val zone = ZoneId.systemDefault()
    private val today get() = LocalDate.now()
    private fun ms(t: LocalTime) = today.atTime(t).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        repo.ensurePassiveTrackers()
        repo.revertPassiveOverride(ScreenTime.SCREEN_ON, today)
        repo.revertPassiveOverride(NotificationRule.KIND, today)
        // today: one screen interval of 37 minutes with one unlock, read from midnight to 01:00
        val from = ms(LocalTime.MIDNIGHT); val to = ms(LocalTime.of(1, 0))
        val events = listOf(ScreenEvent(ms(LocalTime.of(0, 10)), ScreenEventType.ON), ScreenEvent(ms(LocalTime.of(0, 11)), ScreenEventType.UNLOCK), ScreenEvent(ms(LocalTime.of(0, 47)), ScreenEventType.OFF))
        repo.storeScreenPoll(from, to, ScreenTime.poll(events, null, from, to, zone), zone)
        // today: seven counted notifications in one hour, the listener bound across it
        val nid = repo.allTrackers().single { it.builtinKey == io.github.kaptanlimonata.iz.domain.BuiltinKey.NOTIFICATIONS }.id
        ctx.appContainer.database.passiveDao().getAll(nid).filter { it.kind == NotificationRule.KIND && it.startUtc >= from && it.startUtc < to }
            .forEach { ctx.appContainer.database.passiveDao().update(it.copy(value = 0.0)) }
        repo.listenerBound(from + 60_000)
        repeat(7) { repo.countNotification(ms(LocalTime.of(0, 20))) }
        repo.extendListenerCoverage(to)
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun shows(text: String) {
        if (device.wait(Until.findObject(By.textContains(text)), 8000) != null) return
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("shows \"$text\"; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
    }

    private fun showsExactly(text: String) {
        if (device.wait(Until.findObject(By.text(text)), 8000) != null) return
        shows("\u0000$text")
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    private fun tap(text: String) {
        shows(text)
        repeat(3) {
            try {
                (device.findObject(By.text(text)) ?: device.findObject(By.textStartsWith(text)) ?: device.findObject(By.textContains(text)) ?: throw AssertionError("not found: $text")).click()
                device.waitForIdle(); return
            } catch (_: androidx.test.uiautomator.StaleObjectException) { device.waitForIdle() }
        }
        throw AssertionError("$text stayed stale")
    }

    private fun star(name: String) = (device.wait(Until.findObject(By.descStartsWith("$name,")), 8000) ?: throw AssertionError("no star $name")).click()

    @Test fun screenTimeAndNotifications() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        // the sky's stars carry the collected values
        shows("37 dk")
        showsExactly("7")

        star("Ekran süresi")
        shows("Kendiliğinden")
        shows("37 dk")
        shows("Bugün · 1 kez açıldı")
        shot("field_screen")
        tap("Günlere göre")
        tap(today.let { "${it.dayOfMonth} " })
        shows("Kaynak: 37 dk")
        (device.wait(Until.findObject(By.desc("Ekran süresi")), 8000) ?: throw AssertionError("no box")).click()
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_MOVE_END)
        repeat(8) { device.pressKeyCode(android.view.KeyEvent.KEYCODE_DEL) }
        instr.uiAutomation.executeShellCommand("input text 45").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        device.pressBack()
        tap("Kaydet")
        shows("düzeltildi · kaynak 37 dk")
        assertEquals(45.0, runBlocking { repo.passiveDays(ScreenTime.SCREEN_ON, today, today, zone).single().value }!!, 0.01)
        tap(today.let { "${it.dayOfMonth} " })
        tap("Kaynağa dön")
        device.wait(Until.gone(By.textContains("düzeltildi")), 5000)
        assertEquals(37.0, runBlocking { repo.passiveDays(ScreenTime.SCREEN_ON, today, today, zone).single().value }!!, 0.01)
        device.pressBack(); device.pressBack()

        star("Bildirim")
        shows("Kendiliğinden")
        showsExactly("7")
        shot("field_notif")
        // no day entry was written for either field (the generic page's path is closed)
        val ids = runBlocking { repo.allTrackers().filter { it.builtinKey in setOf(io.github.kaptanlimonata.iz.domain.BuiltinKey.SCREEN, io.github.kaptanlimonata.iz.domain.BuiltinKey.NOTIFICATIONS) }.map { it.id } }
        assertEquals(0, runBlocking { ids.sumOf { repo.getValues(it).size } })
    }
}
