package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.tracking.AndroidHealthSource
import io.github.kaptanlimonata.iz.ui.settings.Grant
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The single permission list: the first-launch flow and Settings › İzinler read it. Usage access and notification
 * access are special access granted on Android's settings screens; Health Connect has its own permission dialog for
 * the read permissions of its sources.
 */
class PermissionCatalogTest {
    @Test fun theListHoldsEveryPermissionInOrder() {
        assertEquals(listOf("notifications", "activity", "exactAlarm", "usage", "notificationAccess", "health"), PermissionCatalog.items.map { it.key })
    }

    @Test fun healthConnectAsksForTheReadPermissionsOfItsSources() {
        val g = PermissionCatalog.items.single { it.key == "health" }.grant
        assertTrue(g is Grant.Health)
        assertEquals(AndroidHealthSource.PERMISSIONS, (g as Grant.Health).permissions)
    }

    @Test fun specialAccessesAreGrantedOnASettingsScreen() {
        for (key in listOf("exactAlarm", "usage", "notificationAccess")) {
            assertTrue(key, PermissionCatalog.items.single { it.key == key }.grant is Grant.Special)
        }
    }
}
