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
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The sleep screens keep in-bed time and the watch's sleep apart (the watch's record through Health Connect's store) and name naps, recovery sleeps
 * and half sessions: the sky star, the sleep page and the records show them on real data in the running app.
 * Screenshots go to /sdcard/Download/iz_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class SleepScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository

    private fun at(daysAgo: Long, h: Int, m: Int): LocalDateTime = LocalDate.now().minusDays(daysAgo).atTime(LocalTime.of(h, m))

    @Before fun setUp(): Unit = runBlocking {
        repo.seedIfEmpty()
        val t = repo.allTrackers().first { it.builtinKey == "sleep" }
        repo.clearRecords(t)
        // four main nights, a nap, a recovery sleep (bed more than 24 h after the previous wake), a half session
        repo.addSleep(t.id, at(6, 23, 0), null)
        repo.addSleep(t.id, at(5, 23, 30), at(4, 7, 0))
        repo.addSleep(t.id, at(4, 23, 50), at(3, 6, 40))
        repo.addSleep(t.id, at(3, 15, 10), at(3, 15, 52), note = "Öğleden sonra")
        repo.addSleep(t.id, at(2, 23, 30), at(1, 7, 30))
        repo.addSleep(t.id, at(1, 23, 20), at(0, 6, 50))
        // the watch measured the last night only: 23:45 to 06:30, 6 h 45 min of sleep (Health Connect's store)
        repo.ensureHealthTrackers()
        val zone = java.time.ZoneId.systemDefault()
        fun ms(x: LocalDateTime) = x.atZone(zone).toInstant().toEpochMilli()
        repo.replaceHealthWindow(ms(at(7, 0, 0)), ms(at(-1, 0, 0)), null,
            listOf(io.github.kaptanlimonata.iz.domain.WatchSleep("iz-test-night", ms(at(1, 23, 45)), ms(at(0, 6, 30)), emptyList())))
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun shows(text: String) {
        val found = device.wait(Until.findObject(By.textContains(text)), 8000)
        if (found == null) {
            val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
            val seen = Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList()
            throw AssertionError("shows \"$text\" at ${LocalDateTime.now()}; screen: $seen")
        }
    }

    private fun shot(name: String) {
        device.waitForIdle()
        instr.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/iz_$name.png").use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
    }

    @Test fun inBedAndWatchSleepAreShownApart() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // the uncompiled debug build's first frame can take up to 10 s on the emulator: wait for the app's window first
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        // the sky star: two value lines, the last night's in-bed time and the watch's sleep
        shows("yatakta 7 sa 30 dk")
        shows("uyku 6 sa 45 dk")
        shot("sky_sleep70")

        device.findObject(By.descStartsWith("Uyku,")).click()
        shows("Uyku 6 sa 45 dk")
        shows("Yatakta 7 sa 30 dk")
        shows("parlak ışın uyku (saat)")
        shot("field_sleep70")
        // the six boxes and the averages note fit on the page without scrolling (1080 × 2400)
        shows("telafi uykusu")
        shows("şekerleme")
        shows("Ortalamalara yalnız ana uykular girer")

        (device.wait(Until.findObject(By.desc("Kayıtlar")), 8000) ?: throw AssertionError("no " + "Kayıtlar")).click()
        shows("uyku: saat verisi yok · telafi uykusu")
        shows("uyku 6 sa 45 dk")
        shows("şekerleme · Öğleden sonra")
        shows("yarım oturum")
        shot("records_sleep70")
    }
}
