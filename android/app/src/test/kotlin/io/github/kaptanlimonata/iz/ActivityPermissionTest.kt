package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.tracking.ActivityPermission
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The step detector needs "Fiziksel aktivite" from Android 10 on (architecture/tracking.md section 5). */
class ActivityPermissionTest {
    @Test fun `steps are allowed when granted or below Android 10`() {
        assertTrue(ActivityPermission.stepsAllowed(sdk = 35, granted = true))
        assertFalse(ActivityPermission.stepsAllowed(sdk = 35, granted = false))
        assertTrue(ActivityPermission.stepsAllowed(sdk = 28, granted = false))
    }
}
