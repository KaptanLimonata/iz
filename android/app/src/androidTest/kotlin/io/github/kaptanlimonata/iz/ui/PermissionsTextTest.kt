package io.github.kaptanlimonata.iz.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kaptanlimonata.iz.ui.settings.HealthRationalePage
import io.github.kaptanlimonata.iz.ui.settings.PermissionsPage
import io.github.kaptanlimonata.iz.ui.settings.SettingsPage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The permissions page's opening sentence: İz keeps the data on the phone and only on the user's own computer. The
 * sentence is matched whole, so a page that says anything else there fails. The Health Connect row, the health
 * rationale and "Hakkında" say the same.
 */
@RunWith(AndroidJUnit4::class)
class PermissionsTextTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theOpeningSentenceNamesTheComputer() {
        rule.setContent { PermissionsPage(onBack = {}) }
        rule.onNodeWithText(
            "İz veriyi telefonda ve yalnız senin bilgisayarında tutar; başka bir yere göndermez. Aşağıdaki izinler kayıtların kendiliğinden ve zamanında olması içindir.",
        ).assertExists()
    }

    private fun has(text: String) {
        val n = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size
        assertTrue("shows \"$text\"", n > 0)
    }

    @Test fun theHealthConnectRowSaysWhereTheDataGoes() {
        rule.setContent { PermissionsPage(onBack = {}) }
        has("Saatin adım ve uyku verisini okumak için; veri yalnız senin bilgisayarına gider.")
    }

    @Test fun theHealthRationaleSaysWhereTheDataGoes() {
        rule.setContent { HealthRationalePage(onBack = {}) }
        has("İz, Health Connect'ten yalnız okur; hiçbir şey yazmaz. Okunan veri yalnız senin bilgisayarına gider; İz başka hiçbir yere bağlanmaz.")
    }

    @Test fun aboutSaysWhereTheDataIs() {
        rule.setContent { SettingsPage(onBack = {}, onImport = {}, onExport = {}, onDelete = {}, onPermissions = {}, onFields = {}) }
        has("veri bu telefonda ve yalnız senin bilgisayarında; İz başka hiçbir yere bağlanmaz.")
    }
}
