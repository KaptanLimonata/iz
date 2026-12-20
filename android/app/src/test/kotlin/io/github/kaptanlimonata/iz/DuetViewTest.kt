package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.sync.SyncConfig
import io.github.kaptanlimonata.iz.sync.SyncOutcome
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import io.github.kaptanlimonata.iz.ui.settings.DuetAct
import io.github.kaptanlimonata.iz.ui.settings.DuetBase
import io.github.kaptanlimonata.iz.ui.settings.DuetButton
import io.github.kaptanlimonata.iz.ui.settings.DuetFacts
import io.github.kaptanlimonata.iz.ui.settings.DuetView
import io.github.kaptanlimonata.iz.ui.settings.SyncFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The Claude connection's state rule (claude-bridge.md section 7, "Claude bağlantısı İz'de", "Hâl kuralı"; design
 * `app.js` `duetInfo`, `duetWords`, `SCREENS.duet`): five base states in their order, the error code beside them until
 * the next tap, the pending request's reason from the sync's level, the stale mark, the shortened address.
 */
class DuetViewTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private fun at(h: Int, m: Int, day: Int = 19) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private val now = at(23, 38)
    private val stale = 24
    private val ok = SyncFacts(paired = true, host = "ev-bilgisayari", pairedAt = at(10, 0, 15), lastOk = at(23, 32), lastTry = at(23, 32), outcome = SyncOutcome.OK)
    private val unpaired = SyncFacts(paired = false)
    private val keyRefused = ok.copy(lastTry = at(23, 30), outcome = SyncOutcome.KEY, code = 401)
    private val unreachable = ok.copy(lastTry = at(23, 30), outcome = SyncOutcome.NET)
    private val old = ok.copy(lastOk = at(20, 0, 17), lastTry = at(23, 30), outcome = SyncOutcome.NET)
    private val open = DuetFacts(open = true, funnel = "on", address = "ev-bilgisayari…/mcp/Ab3x…", lastAccessAt = at(22, 3), seenAt = at(23, 32))
    private val closed = DuetFacts(open = false, funnel = "off", lastAccessAt = at(22, 28, 15), seenAt = at(23, 32))

    private fun base(s: SyncFacts, d: DuetFacts) = DuetView.info(s, d, now, stale).base

    @Test fun `the five base states come in their order`() {
        val pendingOn = closed.copy(want = "on", requestAt = at(23, 37))
        // unpaired wins over a pending request and over facts
        assertEquals(DuetBase.UNPAIRED, base(unpaired, pendingOn))
        assertEquals(DuetBase.UNPAIRED, base(unpaired, open))
        // a pending request wins over no information and over the facts
        assertEquals(DuetBase.PENDING, base(ok, DuetFacts(want = "on", requestAt = at(23, 37))))
        assertEquals(DuetBase.PENDING, base(ok, open.copy(want = "off", requestAt = at(23, 37))))
        // no duet part has ever come
        assertEquals(DuetBase.UNKNOWN, base(ok, DuetFacts()))
        assertEquals(DuetBase.UNKNOWN, base(ok, DuetFacts(open = true, funnel = "on", address = "x…/mcp/…")))
        // open needs all three: the gate, the tunnel and the address
        assertEquals(DuetBase.OPEN, base(ok, open))
        assertEquals(DuetBase.CLOSED, base(ok, open.copy(address = null)))
        assertEquals(DuetBase.CLOSED, base(ok, open.copy(funnel = "unknown")))
        assertEquals(DuetBase.CLOSED, base(ok, closed))
    }

    @Test fun `the gate open with the tunnel off or unknown is the closed state's tunnel case`() {
        val tunnelOff = DuetView.info(ok, closed.copy(open = true), now, stale)
        assertEquals(DuetBase.CLOSED, tunnelOff.base); assertTrue(tunnelOff.tunnel)
        assertTrue(DuetView.info(ok, closed.copy(open = true, funnel = "unknown"), now, stale).tunnel)
        assertFalse(DuetView.info(ok, closed, now, stale).tunnel)
        val w = DuetView.words(ok, closed.copy(open = true), tunnelOff, now, stale, zone)
        assertEquals("kapalı", w.word); assertEquals("tünel kapalı", w.line); assertEquals("Kapalı", w.head)
    }

    @Test fun `an error code stays beside the base state, not when unpaired and not for done`() {
        for (code in listOf("tailscale", "ranges", "funnel", "expired", "unsupported")) {
            val i = DuetView.info(ok, closed.copy(result = code), now, stale)
            assertEquals(code, i.err); assertEquals(DuetBase.CLOSED, i.base)
            val w = DuetView.words(ok, closed.copy(result = code), i, now, stale, zone)
            assertEquals("son istek uygulanamadı · " + DuetView.errLabel(code), DuetView.rowLine(w, i))
        }
        assertEquals("unsupported", DuetView.info(ok, DuetFacts(result = "unsupported"), now, stale).err)
        assertEquals(DuetBase.UNKNOWN, DuetView.info(ok, DuetFacts(result = "unsupported"), now, stale).base)
        assertNull(DuetView.info(ok, open.copy(result = "done"), now, stale).err)
        assertNull(DuetView.info(unpaired, closed.copy(result = "funnel"), now, stale).err)
        assertEquals(listOf("Tailscale", "kurulum eksik", "Funnel", "süresi doldu", "köprü eski"),
            listOf("tailscale", "ranges", "funnel", "expired", "unsupported").map { DuetView.errLabel(it) })
        assertEquals(
            "Açma isteği 36 saat içinde bilgisayara ulaşamadı ve düştü; günler sonra kendiliğinden açılmasın diye. Hâlâ istiyorsan yeniden aç.",
            DuetView.errText("expired", 36),
        )
    }

    @Test fun `a pending request's reason comes from the sync's level`() {
        val d = closed.copy(want = "on", requestAt = at(23, 24))
        fun words(s: SyncFacts) = DuetView.words(s, d, DuetView.info(s, d, now, stale), now, stale, zone)
        val bad = words(keyRefused)
        assertEquals("açılıyor", bad.word); assertEquals("Açılıyor", bad.head)
        assertEquals("bekliyor · yeniden eşleştirmek gerekiyor", bad.line)
        assertEquals("Bilgisayar eşleşmeyi kabul etmiyor; istek yeniden eşleştirmeden sonra gider.", bad.text)
        assertEquals("Bilgisayara şu an ulaşılamıyor; istek ulaşınca uygulanır.", words(unreachable).text)
        assertEquals("istek bilgisayara gidiyor", words(unreachable).line)
        assertEquals("İstek bir sonraki eşitleme turunda bilgisayara gider.", words(ok).text)
        val off = open.copy(want = "off", requestAt = at(23, 37))
        val w = DuetView.words(ok, off, DuetView.info(ok, off, now, stale), now, stale, zone)
        assertEquals("kapanıyor", w.word); assertEquals("Kapanıyor", w.head)
    }

    @Test fun `the buttons of each state`() {
        fun b(s: SyncFacts, d: DuetFacts) = DuetView.buttons(s, d, DuetView.info(s, d, now, stale), now, stale)
        assertEquals(listOf(DuetButton(DuetAct.SYNC, "Bilgisayarla eşitleme")), b(unpaired, DuetFacts()))
        assertEquals(listOf(DuetButton(DuetAct.ON, "Bağlantıyı aç", true), DuetButton(DuetAct.OFF, "Kapat")), b(ok, DuetFacts()))
        assertEquals(listOf(DuetButton(DuetAct.OFF, "Bağlantıyı kapat")), b(ok, open))
        assertEquals(listOf(DuetButton(DuetAct.ON, "Bağlantıyı aç", true)), b(ok, closed))
        assertEquals(listOf(DuetButton(DuetAct.ON, "Bağlantıyı aç", true)), b(ok, closed.copy(open = true)))
        assertEquals(listOf(DuetButton(DuetAct.OFF, "Vazgeç, kapalı kalsın")), b(ok, closed.copy(want = "on", requestAt = at(23, 37))))
        assertEquals(listOf(DuetButton(DuetAct.ON, "Vazgeç, açık kalsın", true)), b(ok, open.copy(want = "off", requestAt = at(23, 37))))
        assertEquals(listOf(DuetButton(DuetAct.SYNC, "Bilgisayarla eşitleme"), DuetButton(DuetAct.OFF, "Vazgeç, kapalı kalsın")),
            b(keyRefused, closed.copy(want = "on", requestAt = at(23, 24))))
    }

    @Test fun `stale information is marked only when there is information and the sync is stale`() {
        val seen = open.copy(lastAccessAt = at(19, 40, 17), seenAt = at(20, 0, 17))
        val i = DuetView.info(old, seen, now, stale)
        assertTrue(i.stale)
        val w = DuetView.words(old, seen, i, now, stale, zone)
        assertEquals("son erişim 17 Aralık 19:40 · bilgi eski", DuetView.rowLine(w, i))
        assertEquals(" Bu bilgi 17 Aralık 20:00 tarihli; 2 gündür eşitlenmedi, şimdiki hâl farklı olabilir.", DuetView.staleText(old, seen, i, now, zone))
        assertFalse(DuetView.info(old, DuetFacts(), now, stale).stale)
        assertFalse(DuetView.info(ok, open, now, stale).stale)
        assertEquals("", DuetView.staleText(ok, open, DuetView.info(ok, open, now, stale), now, zone))
        assertFalse(DuetView.info(unpaired, open, now, stale).stale)
    }

    @Test fun `the words of the open, closed, unknown and unpaired states`() {
        fun w(s: SyncFacts, d: DuetFacts) = DuetView.words(s, d, DuetView.info(s, d, now, stale), now, stale, zone)
        val o = w(ok, open)
        assertEquals(listOf("açık", "son erişim bugün 22:03", "Açık"), listOf(o.word, o.line, o.head))
        assertEquals("Claude henüz bağlanmadı", w(ok, open.copy(lastAccessAt = null)).line)
        val c = w(ok, closed)
        assertEquals(listOf("kapalı", "Claude internetten ulaşamaz", "Kapalı"), listOf(c.word, c.line, c.head))
        assertEquals("Claude internetten bilgisayarına ulaşamaz. Açınca bağlantı adresi buraya gelir.", c.text)
        val u = w(ok, DuetFacts())
        assertEquals(listOf("bilinmiyor", "bilgi bilgisayardan henüz gelmedi", "Bilgi yok"), listOf(u.word, u.line, u.head))
        val n = w(unpaired, DuetFacts())
        assertEquals(listOf("eşleşmedi", "önce bilgisayarla eşitleme kurulur", "Eşleşmedi"), listOf(n.word, n.line, n.head))
    }

    @Test fun `the page's rows`() {
        fun rows(s: SyncFacts, d: DuetFacts) = DuetView.rows(d, DuetView.info(s, d, now, stale), now, zone)
        assertEquals(emptyList<Triple<String, String, Boolean?>>(), rows(unpaired, open))
        assertEquals(listOf(Triple("Bilgisayardan son bilgi", "henüz yok", null)), rows(ok, DuetFacts()))
        assertEquals(listOf(Triple("Son erişim", "bugün 22:03", null), Triple("Bilgisayardan son bilgi", "bugün 23:32", null)), rows(ok, open))
        assertEquals(listOf(Triple("Son erişim", "henüz yok", null), Triple("Bilgisayardan son bilgi", "bugün 23:32", null)), rows(ok, open.copy(lastAccessAt = null)))
        assertEquals(
            listOf(Triple("Açma isteği", "bugün 23:24 · bekliyor", null), Triple("Son erişim", "15 Aralık 22:28", null), Triple("Bilgisayardan son bilgi", "bugün 23:32", null)),
            rows(keyRefused, closed.copy(want = "on", requestAt = at(23, 24))),
        )
        assertEquals("Kapatma isteği", rows(ok, open.copy(want = "off", requestAt = at(23, 37))).first().first)
        // a first tap before any information: no access row
        assertEquals(listOf("Açma isteği", "Bilgisayardan son bilgi"), rows(ok, DuetFacts(want = "on", requestAt = at(23, 37))).map { it.first })
        assertEquals(false, rows(old, open).last().third)
    }

    @Test fun `the shortened address is the name's first label and the key's first four characters`() {
        val name = "ev-bilgisayari.tail1234" + ".ts" + ".net"
        val key = "Ab3xQ9pLm2Zr8TvYc4Ns7Kd1Wf6Hj0Gb5Ue2Ri9Oa3S"
        assertEquals("ev-bilgisayari…/mcp/Ab3x…", DuetView.short("https://$name/mcp/$key"))
        assertEquals("ev-bilgisayari…/mcp/Ab3x…", DuetView.short("https://$name:8444/mcp/$key"))
        // a malformed address never shows itself
        for (bad in listOf("garbage-without-anything", "https://$name/other/$key", "", "https://")) {
            val s = DuetView.short(bad)
            assertFalse(s, "garbage" in s || key.take(5) in s || ".net" in s)
            assertTrue(s, s.contains("…/mcp/"))
        }
    }

    @Test fun `duetRequestHours is read from tracking json and range checked`() {
        val logs = mutableListOf<String>()
        assertEquals(24, SyncConfig().duetRequestHours)
        assertEquals(48, TrackingConfig.parse("""{"bridge": {"duetRequestHours": 48}}""") { logs += it }.sync.duetRequestHours)
        assertTrue(logs.toString(), logs.isEmpty())
        assertEquals(24, TrackingConfig.parse("""{"bridge": {"duetRequestHours": 169}}""") { logs += it }.sync.duetRequestHours)
        assertTrue(logs.toString(), logs.any { "duetRequestHours" in it })
        assertEquals(1..168, SyncConfig.REQUEST_RANGE)
    }

    @Test fun `an off the bridge marked but whose tunnel command failed shows closed with the error`() {
        // the off mark is written whatever happens, so `open` is false; the code says the tunnel did not close
        for ((code, label) in listOf("funnel" to "Funnel", "tailscale" to "Tailscale")) {
            val d = DuetFacts(open = false, funnel = "on", lastAccessAt = at(22, 3), seenAt = at(23, 32), result = code)
            val i = DuetView.info(ok, d, now, stale)
            assertEquals(DuetBase.CLOSED, i.base); assertEquals(code, i.err); assertFalse(i.tunnel)
            val w = DuetView.words(ok, d, i, now, stale, zone)
            assertEquals("kapalı", w.word); assertEquals("Kapalı", w.head)
            assertEquals("son istek uygulanamadı · $label", DuetView.rowLine(w, i))
            assertEquals(listOf(DuetButton(DuetAct.ON, "Bağlantıyı aç", true)), DuetView.buttons(ok, d, i, now, stale))
        }
    }
}
