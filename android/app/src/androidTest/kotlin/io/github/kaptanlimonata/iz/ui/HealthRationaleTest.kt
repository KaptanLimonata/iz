package io.github.kaptanlimonata.iz.ui

import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Health Connect links to İz's explanation of what health data it reads and why (without the screen Health
 * Connect refuses every read): opened with `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`, İz shows it.
 */
@RunWith(AndroidJUnit4::class)
class HealthRationaleTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val device = UiDevice.getInstance(instr)

    @Before fun setUp() { PermissionCatalog.markFirstLaunchDone(ctx) }

    private fun shows(text: String) {
        if (device.wait(Until.findObject(By.textContains(text)), 8000) != null) return
        val dump = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
        throw AssertionError("shows \"$text\"; screen: " + Regex("text=\"([^\"]+)\"").findAll(dump).map { it.groupValues[1] }.toList())
    }

    @Test fun theRationaleOpensFromHealthConnect() {
        ctx.startActivity(Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE").setClassName(ctx, MainActivity::class.java.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!device.wait(Until.hasObject(By.pkg(ctx.packageName).depth(0)), 30_000)) throw AssertionError("the app's window did not appear in 30 s")
        shows("Sağlık verisi")
        shows("adım")
        shows("Okunan veri yalnız senin bilgisayarına gider")
    }
}
