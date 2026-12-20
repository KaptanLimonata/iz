package io.github.kaptanlimonata.iz.ui

import android.content.ClipDescription
import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.sync.SyncOutcome
import io.github.kaptanlimonata.iz.ui.settings.DuetClip
import io.github.kaptanlimonata.iz.ui.settings.DuetFacts
import io.github.kaptanlimonata.iz.ui.settings.DuetPage
import io.github.kaptanlimonata.iz.ui.settings.DuetShown
import io.github.kaptanlimonata.iz.ui.settings.SettingsPage
import io.github.kaptanlimonata.iz.ui.settings.SyncFacts
import io.github.kaptanlimonata.iz.ui.settings.SyncShown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The Claude connection's row and page in the design's cases (design `app.js` `duetFacts`, `duetInfo`,
 * `SCREENS.duet`, shots `settings_duet*`, `duet_*`). Each case is the design's own facts, minutes before its clock
 * (17 Aralık 23:38, Istanbul), given to the real Settings page and the real page; the store is not touched. The address
 * is the design's example; the page shows only its short form and the tree never holds the name's tail. Each case saves
 * `iz_duet_<case>.png`.
 */
@RunWith(AndroidJUnit4::class)
class DuetScreensTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = LocalDateTime.of(2026, 12, 17, 23, 38).atZone(zone).toInstant().toEpochMilli()
    private fun ago(m: Int) = now - m * 60_000L
    private val host = "ev-bilgisayari"
    private val tail = ".tail" + "net-ornek.ts" + ".net"
    private val address = "https://$host$tail/mcp/Ab3xQ9pLm2Zr8TvYc4Ns7Kd1Wf6Hj0Gb5Ue2Ri9Oa3S"
    private val stale = 24

    private val ok = SyncFacts(true, host + tail, pairedAt = ago(4400), lastOk = ago(6), lastTry = ago(6), outcome = SyncOutcome.OK)
    private val rejected = SyncFacts(true, host + tail, pairedAt = ago(4400), lastOk = ago(95), lastTry = ago(2), outcome = SyncOutcome.KEY)
    private val old = SyncFacts(true, host + tail, pairedAt = ago(4400), lastOk = ago(2974), lastTry = ago(12), outcome = SyncOutcome.NET)
    private val open = DuetFacts(open = true, funnel = "on", address = io.github.kaptanlimonata.iz.ui.settings.DuetView.short(address), lastAccessAt = ago(95), seenAt = ago(6))
    private val closed = DuetFacts(open = false, funnel = "off", lastAccessAt = ago(2950), seenAt = ago(6))

    /** The design's cases: the sync's facts and the Duet facts (`duetFacts`; seenAt is the sync's last good round). */
    private val cases: Map<String, Pair<SyncFacts, DuetFacts>> = mapOf(
        "open" to (ok to open),
        "closed" to (ok to closed),
        "tunnel" to (ok to closed.copy(open = true)),
        "unknown" to (ok to DuetFacts()),
        "unpaired" to (SyncFacts(paired = false) to DuetFacts()),
        "pending_on" to (ok to closed.copy(want = "on", requestAt = ago(1))),
        "pending_off" to (ok to open.copy(want = "off", requestAt = ago(1))),
        "pending_key" to (rejected to closed.copy(want = "on", requestAt = ago(14), seenAt = ago(95))),
        "err_tailscale" to (ok to closed.copy(result = "tailscale")),
        "err_ranges" to (ok to closed.copy(result = "ranges")),
        "err_funnel" to (ok to closed.copy(result = "funnel")),
        "err_expired" to (ok to closed.copy(result = "expired")),
        "err_unsupported" to (ok to DuetFacts(result = "unsupported")),
        "stale" to (old to open.copy(seenAt = ago(2974))),
    )

    private fun shown(case: String) = cases.getValue(case).let { (s, d) -> DuetShown(SyncShown(s, now, stale, zone), d, 24) }

    private fun texts(): String = rule.onRoot(useUnmergedTree = true).printToString()

    private fun has(text: String) {
        val n = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("shows \"$text\"; tree: ${texts()}", n > 0)
    }

    private fun hasNot(text: String) {
        val n = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("does not show \"$text\"", n == 0)
    }

    /** No node's text holds the name's tail or the key beyond its first four characters. */
    private fun noFullAddress() {
        val all = rule.onAllNodesWithText("", substring = true, useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
        assertTrue("texts were read", all.isNotEmpty())
        for (t in all) assertTrue("the full address is on the page: $t", "ts.net" !in t && "Ab3xQ" !in t)
        assertTrue("ts.net" !in texts())
    }

    /** The screen as a PNG in Downloads; the capture is evidence, not an assertion, so a busy emulator's PixelCopy is tried again. */
    private fun shot(name: String) {
        val bmp = (1..3).firstNotNullOfOrNull { runCatching { rule.onRoot().captureToImage().asAndroidBitmap() }.getOrNull() }
            ?: rule.onRoot().captureToImage().asAndroidBitmap()
        val r = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        r.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf("iz_duet_$name.png"))
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "iz_duet_$name.png"); put(MediaStore.Downloads.MIME_TYPE, "image/png")
        }) ?: return
        r.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun page(case: String, wants: MutableList<String> = mutableListOf()) =
        rule.setContent { DuetPage(onBack = {}, onSync = {}, shown = shown(case), onWant = { wants += it }, fullAddress = { address }) }

    // ---------------------------------------------------------------- the Settings row

    private fun settings(case: String, opened: () -> Unit = {}) = rule.setContent {
        SettingsPage(onBack = {}, onImport = {}, onExport = {}, onDelete = {}, onPermissions = {}, onFields = {},
            sync = shown(case).sync, onDuet = opened, duet = shown(case))
    }

    @Test fun settingsDuet() {
        var opened = false
        settings("open") { opened = true }
        // the Bilgisayar section in view, as the design shows it
        rule.onNodeWithText("Hakkında", useUnmergedTree = true).performScrollTo()
        has("son erişim bugün 22:03")
        shot("settings_duet")
        rule.onNodeWithText("Claude bağlantısı: açık", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assertTrue("the row opens the page", opened)
    }

    @Test fun settingsDuetClosed() {
        settings("closed")
        // the Bilgisayar section in view, as the design shows it
        rule.onNodeWithText("Hakkında", useUnmergedTree = true).performScrollTo()
        has("Claude internetten ulaşamaz")
        shot("settings_duet_closed")
    }

    @Test fun theRowOfEachCase() {
        val expect = mapOf(
            "unpaired" to ("eşleşmedi" to "önce bilgisayarla eşitleme kurulur"),
            "pending_on" to ("açılıyor" to "istek bilgisayara gidiyor"),
            "pending_off" to ("kapanıyor" to "istek bilgisayara gidiyor"),
            "pending_key" to ("açılıyor" to "bekliyor · yeniden eşleştirmek gerekiyor"),
            "unknown" to ("bilinmiyor" to "bilgi bilgisayardan henüz gelmedi"),
            "tunnel" to ("kapalı" to "tünel kapalı"),
            "err_funnel" to ("kapalı" to "son istek uygulanamadı · Funnel"),
            "stale" to ("açık" to "son erişim bugün 22:03 · bilgi eski"),
        )
        var case by mutableStateOf("unpaired")
        rule.setContent { val v = shown(case); SettingsPage(onBack = {}, onImport = {}, onExport = {}, onDelete = {}, onPermissions = {}, onFields = {}, sync = v.sync, duet = v) }
        for ((c, wl) in expect) {
            case = c
            rule.waitForIdle()
            has("Claude bağlantısı: ${wl.first}"); has(wl.second)
        }
    }

    // ---------------------------------------------------------------- the page

    @Test fun duetOpen() {
        val wants = mutableListOf<String>()
        page("open", wants)
        has("Açık"); has("Claude internetten bilgisayarındaki köprüye bağlanabilir; adresi bilen herkes de.")
        has("Bağlantı adresi"); has("ev-bilgisayari…/mcp/Ab3x…"); has("Son erişim"); has("bugün 22:03"); has("Bilgisayardan son bilgi"); has("bugün 23:32")
        noFullAddress()
        shot("open")
        rule.onNodeWithText("Bağlantıyı kapat", useUnmergedTree = true).performClick()
        assertEquals(listOf("off"), wants)
    }

    @Test fun duetCopy() {
        page("open")
        rule.onNodeWithText("Kopyala", useUnmergedTree = true).performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Bağlantı adresi panoya alındı", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        noFullAddress()
        shot("copy")
    }

    @Test fun theClipIsTheFullAddressMarkedSensitive() {
        val clip = DuetClip.of(address)
        assertEquals(address, clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    @Test fun duetPendingOn() {
        val wants = mutableListOf<String>()
        page("pending_on", wants)
        has("Açılıyor"); has("İstek bir sonraki eşitleme turunda bilgisayara gider."); has("Açma isteği"); has("bugün 23:37 · bekliyor")
        hasNot("Bağlantı adresi")
        shot("pending_on")
        rule.onNodeWithText("Vazgeç, kapalı kalsın", useUnmergedTree = true).performClick()
        assertEquals(listOf("off"), wants)
    }

    @Test fun duetPendingOff() {
        val wants = mutableListOf<String>()
        page("pending_off", wants)
        has("Kapanıyor"); has("Kapatma isteği")
        shot("pending_off")
        rule.onNodeWithText("Vazgeç, açık kalsın", useUnmergedTree = true).performClick()
        assertEquals(listOf("on"), wants)
    }

    @Test fun duetPendingKey() {
        page("pending_key")
        has("Açılıyor"); has("Bilgisayar eşleşmeyi kabul etmiyor; istek yeniden eşleştirmeden sonra gider.")
        has("Bilgisayarla eşitleme"); has("Vazgeç, kapalı kalsın"); has("bugün 23:24 · bekliyor"); has("15 Aralık 22:28"); has("bugün 22:03")
        shot("pending_key")
    }

    @Test fun duetTurnOff() {
        var v by mutableStateOf(shown("open"))
        rule.setContent { DuetPage(onBack = {}, onSync = {}, shown = v, onWant = { w -> v = v.copy(duet = v.duet.copy(want = w, requestAt = now)) }) }
        rule.onNodeWithText("Bağlantıyı kapat", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        has("Kapanıyor")
        // the round brings the bridge's answer: closed, the request done
        v = v.copy(duet = closed.copy(lastAccessAt = ago(95), result = "done"))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Claude bağlantısı kapandı", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        has("Kapalı"); hasNot("Son istek uygulanamadı")
        shot("turn_off")
    }

    @Test fun duetClosed() {
        page("closed")
        has("Kapalı"); has("Claude internetten bilgisayarına ulaşamaz. Açınca bağlantı adresi buraya gelir."); has("Bağlantıyı aç")
        hasNot("Bağlantı adresi"); hasNot("Kopyala")
        has("15 Aralık 22:28")
        shot("closed")
    }

    @Test fun duetTunnel() {
        page("tunnel")
        has("Köprü açık ama bilgisayardaki tünel (Tailscale Funnel) kapalı; Claude internetten ulaşamaz. Aç, tüneli yeniden kurar.")
        has("Bağlantıyı aç")
        shot("tunnel")
    }

    @Test fun duetUnknown() {
        val wants = mutableListOf<String>()
        page("unknown", wants)
        has("Bilgi yok"); has("Bağlantıyı aç"); has("Kapat"); has("henüz yok")
        // the row's label, not the "Nasıl çalışır" note that names the last access too
        assertEquals(0, rule.onAllNodesWithText("Son erişim", useUnmergedTree = true).fetchSemanticsNodes().size)
        shot("unknown")
        rule.onNodeWithText("Bağlantıyı aç", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Kapat", useUnmergedTree = true).performClick()
        assertEquals(listOf("on", "off"), wants)
    }

    @Test fun duetUnpaired() {
        var toSync = false
        rule.setContent { DuetPage(onBack = {}, onSync = { toSync = true }, shown = shown("unpaired"), onWant = {}) }
        has("Eşleşmedi"); has("Bu telefon bilgisayarla eşleşince buradan açılıp kapanır.")
        hasNot("Durum"); hasNot("Bağlantıyı aç"); hasNot("Kapat")
        shot("unpaired")
        rule.onNodeWithText("Bilgisayarla eşitleme", useUnmergedTree = true).performClick()
        assertTrue(toSync)
    }

    @Test fun duetStale() {
        page("stale")
        has("Açık"); has("Bu bilgi 15 Aralık 22:04 tarihli; 2 gündür eşitlenmedi, şimdiki hâl farklı olabilir.")
        shot("stale")
    }

    @Test fun duetErrors() {
        val cards = mapOf(
            "tailscale" to "Bilgisayarda Tailscale çalışmıyor ya da oturumu kapalı; köprü son isteği uygulayamadı.",
            "ranges" to "Köprünün ayarında Claude'un adres aralıkları yok.",
            "funnel" to "Bilgisayar Funnel komutunu çalıştıramadı; ayrıntısı köprünün kaydında.",
            "expired" to "Açma isteği 24 saat içinde bilgisayara ulaşamadı ve düştü;",
            "unsupported" to "Bilgisayardaki köprü bu ayarı tanımıyor.",
        )
        var case by mutableStateOf("err_tailscale")
        rule.setContent { DuetPage(onBack = {}, onSync = {}, shown = shown(case), onWant = {}) }
        for ((code, text) in cards) {
            case = "err_$code"
            rule.waitForIdle()
            has("Son istek uygulanamadı"); has(text)
            shot("err_$code")
        }
        has("Bilgi yok")
    }
}
