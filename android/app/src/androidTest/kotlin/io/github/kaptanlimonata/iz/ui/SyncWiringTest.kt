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
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The computer sync in the running app: Settings shows the row from the real store, the row opens the page,
 * and a pairing that arrives while the page is open (the bridge's `pair` write) is followed by the trial round and its
 * whisper. The pairing goes to the debug build's own target, the emulator's host address, on a closed port: the trial
 * round cannot reach it, so the page shows the failed-trial case. The store is left unpaired.
 */
@RunWith(AndroidJUnit4::class)
class SyncWiringTest {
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

    @Test fun theRowOpensThePageAndAPairingIsFollowedThere() {
        rule.waitUntil(30_000) { rule.onAllNodesWithContentDescription("Ayarlar").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Ayarlar").performClick()
        waitFor("Bilgisayarla son eşitleme: eşleşmedi")
        rule.onNodeWithText("Bilgisayarla son eşitleme: eşleşmedi", useUnmergedTree = true).performScrollTo().performClick()
        waitFor("Bu telefon henüz bir bilgisayarla eşleşmedi.")
        // the computer pairs (as `phone pair` writes it), with the page open
        runBlocking { Sync.pairing(ctx).pair("""{"host":"10.0.2.2","port":9,"key":"${"k".repeat(43)}"}""") }
        waitFor("Eşleşti · deneme turu bilgisayara ulaşamadı")
        waitFor("Eşleşti, henüz eşitlenmedi")
        waitFor("ulaşamadı")
    }
}
