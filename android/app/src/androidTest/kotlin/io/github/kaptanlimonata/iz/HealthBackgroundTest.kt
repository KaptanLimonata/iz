package io.github.kaptanlimonata.iz

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.tracking.AndroidHealthSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Health Connect is read while İz is not in front too. The app declares the background read permission
 * and the Health Connect row of the permissions flow asks for it in the same request as the read permissions of steps
 * and sleep. Heart rate is neither asked nor declared (tracking.md section 1, "Nabız İz'de yoktur").
 */
@RunWith(AndroidJUnit4::class)
class HealthBackgroundTest {
    private val background = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    @Test fun theBackgroundReadIsDeclaredAndAskedWithTheReadPermissions() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val requested = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        assertTrue("declared in the manifest", background in requested)
        assertEquals(
            setOf("android.permission.health.READ_STEPS", "android.permission.health.READ_SLEEP", background),
            AndroidHealthSource.PERMISSIONS,
        )
        assertTrue("every asked permission is declared", AndroidHealthSource.PERMISSIONS.all { it in requested })
        assertEquals("READ_HEART_RATE in the merged manifest", 0, requested.count { it == "android.permission.health.READ_HEART_RATE" })
    }
}
