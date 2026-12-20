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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * A night split in two: 00:52-07:41 and 07:58-11:26 are one night. The sleep page shows it as one
 * night of 10 sa 17 dk in bed; the records keep the two parts as their own rows, each with the night's measure (the
 * second part's line is not empty). Every step finds its element again and waits for what the screen shows.
 */
@RunWith(AndroidJUnit4::class)
class SplitNightScreenTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val day = LocalDate.now().minusDays(1)

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        val t = repo.allTrackers().first { it.builtinKey == "sleep" }
        repo.clearRecords(t)
        repo.addSleep(t.id, day.atTime(0, 52), day.atTime(7, 41))
        repo.addSleep(t.id, day.atTime(7, 58), day.atTime(11, 26))
        PermissionCatalog.markFirstLaunchDone(ctx)
    }

    private fun shows(text: String) {
        if (device.wait(Until.findObject(By.textContains(text)), 8000) != null) return
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("shows \"$text\"; screen: " + Regex("(text|content-desc)=\"([^\"]+)\"").findAll(dump).map { it.groupValues[2] }.toList())
    }

    private fun clickDesc(prefix: String) = (device.wait(Until.findObject(By.descStartsWith(prefix)), 8000) ?: throw AssertionError("not found: $prefix")).click()

    @Test fun oneNightTwoParts() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        clickDesc("Uyku,")
        shows("Yatakta 10 sa 17 dk")
        shows("00:52 → 11:26")
        clickDesc("Kayıtlar")
        shows("00:52 → 07:41")
        shows("07:58 → 11:26")
        // both parts carry the night's measure: neither line is empty
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        val lines = Regex("text=\"(uyku[^\"]*)\"").findAll(dump).map { it.groupValues[1] }.toList()
        assertEquals("two parts, each with the night's line: $lines", 2, lines.size)
    }
}
