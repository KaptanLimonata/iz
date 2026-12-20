package io.github.kaptanlimonata.iz.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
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
import io.github.kaptanlimonata.iz.ui.settings.SettingsPage
import io.github.kaptanlimonata.iz.sync.SyncOutcome
import io.github.kaptanlimonata.iz.ui.settings.SyncFacts
import io.github.kaptanlimonata.iz.ui.settings.SyncPage
import io.github.kaptanlimonata.iz.ui.settings.SyncShown
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The computer-sync row and page in the design's thirteen cases (design `app.js` `syncInfo`, shots
 * `settings_sync*`, `sync_*`). Each case is the design's own facts (minutes before a fixed clock, 18 Aralık 23:38,
 * Istanbul) given to the real Settings page and the real sync page; the store is not touched (a paired store would start
 * rounds). The paired name is the design's example, never a real one. Each case saves a screenshot `iz_sync_<case>.png`.
 */
@RunWith(AndroidJUnit4::class)
class SyncScreensTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = LocalDateTime.of(2026, 12, 18, 23, 38).atZone(zone).toInstant().toEpochMilli()
    private fun ago(m: Int) = now - m * 60_000L
    private val host = "ev-bilgisayari.tailnet-ornek" + ".ts" + ".net"   // split so no source holds a whole tailnet name
    private val stale = 24

    /** The design's cases, as `syncInfo` gives them (pairedAt, lastOk, lastTry, outcome; nextTry for a failing round). */
    private val cases = mapOf(
        "unpaired" to SyncFacts(paired = false),
        "never" to SyncFacts(true, host, pairedAt = ago(1)),
        "never_fail" to SyncFacts(true, host, pairedAt = ago(38), lastTry = ago(4), outcome = SyncOutcome.NET, nextTry = ago(4) + 5 * 60_000L),
        "ok" to SyncFacts(true, host, pairedAt = ago(1590), lastOk = ago(6), lastTry = ago(6), outcome = SyncOutcome.OK),
        "ok_fail" to SyncFacts(true, host, pairedAt = ago(1590), lastOk = ago(52), lastTry = ago(3), outcome = SyncOutcome.NET, nextTry = ago(3) + 5 * 60_000L),
        "stale" to SyncFacts(true, host, pairedAt = ago(4400), lastOk = ago(2974), lastTry = ago(12), outcome = SyncOutcome.NET, nextTry = ago(12) + 30 * 60_000L),
        "rejected" to SyncFacts(true, host, pairedAt = ago(1590), lastOk = ago(95), lastTry = ago(2), outcome = SyncOutcome.KEY),
        "error" to SyncFacts(true, host, pairedAt = ago(1590), lastOk = ago(40), lastTry = ago(1), outcome = SyncOutcome.HTTP, code = 413, nextTry = ago(1) + 5 * 60_000L),
    )

    private fun shown(case: String) = SyncShown(cases.getValue(case), now, stale, zone)

    private fun has(text: String) {
        val n = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("shows \"$text\"; tree: ${rule.onRoot(useUnmergedTree = true).printToString()}", n > 0)
    }

    private fun hasNot(text: String) {
        val n = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("does not show \"$text\"", n == 0)
    }

    /** The screen as a PNG in Downloads (iz_ prefix: run_class pulls and strips it). */
    private fun shot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val r = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        r.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf("iz_sync_$name.png"))
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "iz_sync_$name.png"); put(MediaStore.Downloads.MIME_TYPE, "image/png")
        }) ?: return
        r.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun settings(case: String, opened: () -> Unit = {}) =
        rule.setContent { SettingsPage(onBack = {}, onImport = {}, onExport = {}, onDelete = {}, onPermissions = {}, onFields = {}, onSync = opened, sync = shown(case)) }

    private fun page(case: String) = rule.setContent { SyncPage(onBack = {}, shown = shown(case)) }

    // ---------------------------------------------------------------- the Settings row

    @Test fun settingsSync() {
        var opened = false
        settings("ok") { opened = true }
        rule.onNodeWithText("Bilgisayarla son eşitleme: bugün 23:32", useUnmergedTree = true).performScrollTo()
        has("Tailscale üzerinden")
        shot("settings_sync")
        rule.onNodeWithText("Bilgisayarla son eşitleme: bugün 23:32", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assertTrue("the row opens the sync page", opened)
    }

    @Test fun settingsSyncStale() {
        settings("stale")
        rule.onNodeWithText("Bilgisayarla son eşitleme: 16 Aralık 22:04", useUnmergedTree = true).performScrollTo()
        has("2 gündür eşitlenmedi · son deneme ulaşamadı")
        shot("settings_sync_stale")
    }

    @Test fun settingsSyncUnpaired() {
        settings("unpaired")
        rule.onNodeWithText("Bilgisayarla son eşitleme: eşleşmedi", useUnmergedTree = true).performScrollTo()
        has("USB ile bir kez eşleştirilir")
        shot("settings_sync_unpaired")
    }

    // ---------------------------------------------------------------- the sync page

    @Test fun syncOk() {
        page("ok")
        has("Eşitlendi"); has("Veri bilgisayarında güncel.")
        has("bugün 23:32 · tamam"); has("ev-bilgisayari · 17 Aralık")
        hasNot("Sonraki deneme")
        has("ev-bilgisayari ile eşleşti (17 Aralık 21:08)")
        shot("ok")
    }

    @Test fun syncOkFail() {
        page("ok_fail")
        has("Son deneme ulaşamadı"); has("İz birkaç dakika sonra yeniden dener.")
        has("bugün 22:46"); has("bugün 23:35 · ulaşamadı"); has("Sonraki deneme"); has("23:40")
        shot("ok_fail")
    }

    @Test fun syncNever() {
        page("never")
        has("Eşleşti, ilk tur bekleniyor"); has("İlk eşitleme birkaç dakika içinde olur.")
        has("henüz yok"); hasNot("Sonraki deneme")
        shot("never")
    }

    @Test fun syncNeverFail() {
        page("never_fail")
        has("Eşleşti, henüz eşitlenmedi"); has("Veri İz'de bekliyor; ulaşınca hepsi gider.")
        has("bugün 23:34 · ulaşamadı"); has("23:39")
        shot("never_fail")
    }

    @Test fun syncError() {
        page("error")
        has("Son tur tamamlanmadı"); has("Bilgisayardaki köprü turu reddetti (hata 413)")
        has("bugün 23:37 · hata 413"); has("23:42")
        shot("error")
    }

    @Test fun syncRejected() {
        page("rejected")
        has("Bilgisayar eşleşmeyi kabul etmiyor"); has("bu telefonun anahtarı geçmiyor")
        has("bugün 23:36 · anahtar geçmedi"); hasNot("Sonraki deneme")
        shot("rejected")
    }

    @Test fun syncStale() {
        page("stale")
        has("2 gündür eşitlenmedi"); has("arada kalan bir şey kaybolmaz")
        has("16 Aralık 22:04"); has("bugün 23:26 · ulaşamadı"); has("23:56")
        shot("stale")
    }

    @Test fun syncUnpaired() {
        page("unpaired")
        has("Eşleşmedi"); has("Veri yalnız bu telefonda duruyor.")
        has("bir kez, USB ile"); has("Bilgisayarda köprünün eşleştirme komutu çalışır (phone pair)")
        hasNot("Son eşitleme"); hasNot("Durum")
        shot("unpaired")
    }

    // ---------------------------------------------------------------- the pairing moment (İz open while the computer pairs)

    private fun pairingMoment(ok: Boolean, name: String) {
        var shown by mutableStateOf(shown("unpaired"))
        rule.mainClock.autoAdvance = false
        rule.setContent { SyncPage(onBack = {}, shown = shown) }
        rule.mainClock.advanceTimeByFrame()
        has("Eşleşmedi")
        // the pairing arrives, then the trial round's result
        shown = SyncShown(SyncFacts(true, host, pairedAt = now), now, stale, zone)
        rule.mainClock.advanceTimeBy(500)
        shown = SyncShown(
            if (ok) SyncFacts(true, host, pairedAt = now, lastOk = now, lastTry = now, outcome = SyncOutcome.OK)
            else SyncFacts(true, host, pairedAt = now, lastTry = now, outcome = SyncOutcome.NET, nextTry = now + 5 * 60_000L),
            now, stale, zone,
        )
        rule.mainClock.advanceTimeBy(600)
        has(if (ok) "Bilgisayarla eşleşti · deneme turu tamam" else "Eşleşti · deneme turu bilgisayara ulaşamadı")
        has(if (ok) "Eşitlendi" else "Eşleşti, henüz eşitlenmedi")
        shot(name)
        rule.mainClock.autoAdvance = true
    }

    @Test fun syncPairedNow() = pairingMoment(true, "paired_now")

    @Test fun syncPairFail() = pairingMoment(false, "pair_fail")
}
