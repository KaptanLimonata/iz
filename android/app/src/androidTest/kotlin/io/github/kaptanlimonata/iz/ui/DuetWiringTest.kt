package io.github.kaptanlimonata.iz.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.sync.Sync
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Claude connection in the running app: Settings shows the row from the real store under the sync row,
 * the row opens the page, unpaired the page leads to the sync page; paired (the debug build's emulator target on a
 * closed port, so no round reaches anything), a tap writes the request in the store, a round goes at once and fails,
 * and the page shows the request waiting for the computer. The store is left unpaired.
 */
@RunWith(AndroidJUnit4::class)
class DuetWiringTest {
    companion object {
        @JvmStatic @BeforeClass fun unpairedAndPastFirstLaunch() {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            Sync.store(ctx).unpair()
            PermissionCatalog.markFirstLaunchDone(ctx)
        }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @After fun unpair() { Sync.store(ctx).unpair() }

    private fun waitFor(text: String, ms: Long = 20_000) =
        rule.waitUntil(ms) { rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theRowOpensThePageAndATapBecomesAPendingRequest() {
        rule.waitUntil(30_000) { rule.onAllNodesWithContentDescription("Ayarlar").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Ayarlar").performClick()
        waitFor("Claude bağlantısı: eşleşmedi")
        rule.onNodeWithText("Claude bağlantısı: eşleşmedi", useUnmergedTree = true).performScrollTo().performClick()
        waitFor("Bu telefon bilgisayarla eşleşince buradan açılıp kapanır.")
        rule.onNodeWithText("Bilgisayarla eşitleme", useUnmergedTree = true).performClick()
        waitFor("Bu telefon henüz bir bilgisayarla eşleşmedi.")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Bu telefon bilgisayarla eşleşince buradan açılıp kapanır.")
        // the computer pairs; its trial round cannot reach the closed port
        runBlocking { Sync.pairing(ctx).pair("""{"host":"10.0.2.2","port":9,"key":"${"k".repeat(43)}"}""") }
        waitFor("Bilgi yok")
        rule.onNodeWithText("Bağlantıyı aç", useUnmergedTree = true).performClick()
        waitFor("Açılıyor")
        val st = Sync.store(ctx).state()
        assertEquals("on", st.duetRequestWant)
        // the round the tap started has failed: the request waits for the computer
        // a real round has to fail first; a busy emulator can take its time, the ceiling costs nothing when it is quick
        waitFor("Bilgisayara şu an ulaşılamıyor; istek ulaşınca uygulanır.", ms = 60_000)
        assertEquals(st.duetRequestId, Sync.store(ctx).state().duetRequestId)
        waitFor("Vazgeç, kapalı kalsın")
    }
}
