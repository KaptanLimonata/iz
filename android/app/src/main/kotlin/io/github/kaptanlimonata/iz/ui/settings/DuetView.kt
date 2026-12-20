package io.github.kaptanlimonata.iz.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.sync.Sync
import io.github.kaptanlimonata.iz.sync.SyncStore
import io.github.kaptanlimonata.iz.ui.design.D
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.SettingRow
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** The five base states of the Claude connection (claude-bridge.md section 7, "Hâl kuralı"), first match. */
enum class DuetBase { UNPAIRED, PENDING, UNKNOWN, OPEN, CLOSED }

/**
 * The Duet facts as the views take them (`SyncStore.State`, section 7 "İz'de saklanan"). [address] is the shortened
 * address ([DuetView.short]), null when İz holds none; the full address never enters a view.
 */
data class DuetFacts(
    val open: Boolean? = null,
    val funnel: String? = null,
    val address: String? = null,
    val lastAccessAt: Long? = null,
    val seenAt: Long? = null,
    val want: String? = null,
    val requestAt: Long? = null,
    val result: String? = null,
)

data class DuetInfo(val base: DuetBase, val err: String?, val stale: Boolean, val tunnel: Boolean)

data class DuetWords(val word: String, val line: String, val head: String, val text: String)

enum class DuetAct { SYNC, ON, OFF }

data class DuetButton(val act: DuetAct, val label: String, val main: Boolean = false)

/**
 * The Claude connection's rule (claude-bridge.md section 7, "Claude bağlantısı İz'de", "Hâl kuralı"; design `app.js`
 * `duetInfo`, `duetWords`, `SCREENS.duet`), as pure functions of the sync's facts, the Duet facts, the time and the
 * thresholds. It rests on the sync's level and stale rule ([SyncView]); there is no second stale rule.
 */
object DuetView {
    /** The base state, the error code beside it (not when unpaired, not `done`), the stale mark and the tunnel case. */
    fun info(s: SyncFacts, d: DuetFacts, now: Long, staleHours: Int): DuetInfo {
        val base = when {
            !s.paired -> DuetBase.UNPAIRED
            d.want != null -> DuetBase.PENDING
            d.seenAt == null -> DuetBase.UNKNOWN
            d.open == true && d.funnel == "on" && d.address != null -> DuetBase.OPEN
            else -> DuetBase.CLOSED
        }
        val err = d.result?.takeIf { base != DuetBase.UNPAIRED && it != "done" }
        val stale = base != DuetBase.UNPAIRED && d.seenAt != null && SyncView.stale(s, now, staleHours)
        return DuetInfo(base, err, stale, tunnel = base == DuetBase.CLOSED && d.open == true)
    }

    private fun relWhen(ms: Long, now: Long, zone: ZoneId) = SyncView.relWhen(ms, now, zone)

    /** The row's word and line, the page's title and sentence. */
    fun words(s: SyncFacts, d: DuetFacts, i: DuetInfo, now: Long, staleHours: Int, zone: ZoneId): DuetWords {
        val level = SyncView.level(s, now, staleHours)
        return when (i.base) {
            DuetBase.UNPAIRED -> DuetWords("eşleşmedi", "önce bilgisayarla eşitleme kurulur", "Eşleşmedi",
                "Claude bağlantısı bilgisayarın üzerinden çalışır. Bu telefon bilgisayarla eşleşince buradan açılıp kapanır.")
            DuetBase.PENDING -> {
                val on = d.want == "on"
                val reach = when {
                    level == SyncLevel.BAD -> "Bilgisayar eşleşmeyi kabul etmiyor; istek yeniden eşleştirmeden sonra gider."
                    SyncView.failing(s) -> "Bilgisayara şu an ulaşılamıyor; istek ulaşınca uygulanır."
                    else -> "İstek bir sonraki eşitleme turunda bilgisayara gider."
                }
                DuetWords(if (on) "açılıyor" else "kapanıyor", if (level == SyncLevel.BAD) "bekliyor · yeniden eşleştirmek gerekiyor" else "istek bilgisayara gidiyor",
                    if (on) "Açılıyor" else "Kapanıyor", reach)
            }
            DuetBase.UNKNOWN -> DuetWords("bilinmiyor", "bilgi bilgisayardan henüz gelmedi", "Bilgi yok",
                "Bağlantının hâli bilgisayardan henüz gelmedi. Bir eşitleme turu getirir; aç ya da kapat da bilgisayara sorar.")
            DuetBase.OPEN -> DuetWords("açık", d.lastAccessAt?.let { "son erişim " + relWhen(it, now, zone) } ?: "Claude henüz bağlanmadı", "Açık",
                "Claude internetten bilgisayarındaki köprüye bağlanabilir; adresi bilen herkes de. Kullanmadığında kapatabilirsin.")
            DuetBase.CLOSED -> if (i.tunnel) DuetWords("kapalı", "tünel kapalı", "Kapalı",
                "Köprü açık ama bilgisayardaki tünel (Tailscale Funnel) kapalı; Claude internetten ulaşamaz. Aç, tüneli yeniden kurar.")
            else DuetWords("kapalı", "Claude internetten ulaşamaz", "Kapalı", "Claude internetten bilgisayarına ulaşamaz. Açınca bağlantı adresi buraya gelir.")
        }
    }

    /** The Settings row's second line: the error, or the state's line with the stale mark. */
    fun rowLine(w: DuetWords, i: DuetInfo): String =
        if (i.err != null) "son istek uygulanamadı · " + errLabel(i.err) else w.line + if (i.stale) " · bilgi eski" else ""

    /** The error's short name in the row (design `DUET_ERR`). */
    fun errLabel(code: String): String = when (code) {
        "tailscale" -> "Tailscale"; "ranges" -> "kurulum eksik"; "funnel" -> "Funnel"; "expired" -> "süresi doldu"; "unsupported" -> "köprü eski"
        else -> code
    }

    /** The error card's sentence; [requestHours] is `bridge.duetRequestHours`. */
    fun errText(code: String, requestHours: Int): String = when (code) {
        "tailscale" -> "Bilgisayarda Tailscale çalışmıyor ya da oturumu kapalı; köprü son isteği uygulayamadı. Tailscale bilgisayarda açılınca yeniden dene."
        "ranges" -> "Köprünün ayarında Claude'un adres aralıkları yok. Bilgisayarda kurulum komutu (setup) bir kez çalışınca buradan açılır."
        "funnel" -> "Bilgisayar Funnel komutunu çalıştıramadı; ayrıntısı köprünün kaydında. Bilgisayardaki kurulum ve kapatma komutları yine çalışır."
        "expired" -> "Açma isteği $requestHours saat içinde bilgisayara ulaşamadı ve düştü; günler sonra kendiliğinden açılmasın diye. Hâlâ istiyorsan yeniden aç."
        "unsupported" -> "Bilgisayardaki köprü bu ayarı tanımıyor. Köprü güncellenince bağlantı buradan açılıp kapanır; o zamana kadar bilgisayardaki komutlarla."
        else -> "Köprü son isteği uygulayamadı."
    }

    /** What the page's sentence gains when the information is stale; empty otherwise. */
    fun staleText(s: SyncFacts, d: DuetFacts, i: DuetInfo, now: Long, zone: ZoneId): String {
        val seen = d.seenAt
        if (!i.stale || seen == null) return ""
        return " Bu bilgi ${relWhen(seen, now, zone)} tarihli; ${SyncView.since(SyncView.staleHours(s, now))} eşitlenmedi, şimdiki hâl farklı olabilir."
    }

    /** The hero's buttons: to the sync page when unpaired (and when the key is refused), on and off as the design has them. */
    fun buttons(s: SyncFacts, d: DuetFacts, i: DuetInfo, now: Long, staleHours: Int): List<DuetButton> {
        if (i.base == DuetBase.UNPAIRED) return listOf(DuetButton(DuetAct.SYNC, "Bilgisayarla eşitleme"))
        if (i.base == DuetBase.UNKNOWN) return listOf(DuetButton(DuetAct.ON, "Bağlantıyı aç", true), DuetButton(DuetAct.OFF, "Kapat"))
        val out = mutableListOf<DuetButton>()
        if (i.base == DuetBase.PENDING && SyncView.level(s, now, staleHours) == SyncLevel.BAD) out += DuetButton(DuetAct.SYNC, "Bilgisayarla eşitleme")
        out += if ((i.base == DuetBase.OPEN || d.want == "on") && d.want != "off") DuetButton(DuetAct.OFF, if (d.want == "on") "Vazgeç, kapalı kalsın" else "Bağlantıyı kapat")
        else DuetButton(DuetAct.ON, if (d.want == "off") "Vazgeç, açık kalsın" else "Bağlantıyı aç", true)
        return out
    }

    /** The "Durum" rows: label, value and tone (false: the stale warning); empty when unpaired. */
    fun rows(d: DuetFacts, i: DuetInfo, now: Long, zone: ZoneId): List<Triple<String, String, Boolean?>> {
        if (i.base == DuetBase.UNPAIRED) return emptyList()
        val out = mutableListOf<Triple<String, String, Boolean?>>()
        if (i.base == DuetBase.PENDING) out += Triple(if (d.want == "on") "Açma isteği" else "Kapatma isteği", (d.requestAt?.let { relWhen(it, now, zone) } ?: "şimdi") + " · bekliyor", null)
        // the last access is known only from a round that brought the duet part
        if (d.seenAt != null && i.base != DuetBase.UNKNOWN) out += Triple("Son erişim", d.lastAccessAt?.let { relWhen(it, now, zone) } ?: "henüz yok", null)
        out += Triple("Bilgisayardan son bilgi", d.seenAt?.let { relWhen(it, now, zone) } ?: "henüz yok", if (i.stale) false else null)
        return out
    }

    /**
     * The address as the page shows it: the name's first label, `…/mcp/`, the key's first four characters, `…`.
     * The full address never enters the page; a malformed one shows no part of itself but its label.
     */
    fun short(url: String): String {
        if (!url.startsWith("https://") || "/mcp/" !in url) return "bilgisayar…/mcp/…"
        val rest = url.removePrefix("https://")
        val label = rest.substringBefore('/').substringBefore(':').substringBefore('.').takeIf { it.isNotBlank() } ?: "bilgisayar"
        return label + "…/mcp/" + rest.substringAfter("/mcp/").take(4) + "…"
    }

    /** "Nasıl çalışır". */
    fun howItWorks(requestHours: Int) =
        "İz internete çıkmaz: aç ve kapat bir istektir, bir sonraki eşitleme turunda bilgisayarına gider; köprü tüneli açar ya da kapatır, sonucu sonraki tur getirir. " +
            "Açma isteği $requestHours saat içinde ulaşmazsa düşer; kapatma isteği ulaşana kadar bekler. Son erişim yalnız Claude'un başarılı bağlantılarını sayar."

    const val ADDRESS_NOTE = "Adres anahtarı taşır; ekranda kısaltılmış görünür, Kopyala tam adresi alır. Adresi bilen İz'ine ulaşır, kimseyle paylaşma."
    const val COPIED = "Bağlantı adresi panoya alındı"
    const val WAITING = "İstek bekliyor · bilgisayara ulaşılınca gider"

    /** The whisper when the bridge applied the request while the page was open. */
    fun doneWhisper(want: String) = if (want == "on") "Claude bağlantısı açıldı" else "Claude bağlantısı kapandı"
}

/** The store's Duet facts as the views take them: the address only as its shortened form. */
fun SyncStore.State.duetFacts(address: String?) = DuetFacts(
    open = duetOpen, funnel = duetFunnel, address = address?.let { DuetView.short(it) }, lastAccessAt = duetLastAccessAt,
    seenAt = duetSeenAt, want = duetRequestWant, requestAt = duetRequestAt, result = duetResult,
)

/** What a Claude connection view is drawn from: the sync's view, the Duet facts and `bridge.duetRequestHours`. */
data class DuetShown(val sync: SyncShown, val duet: DuetFacts, val requestHours: Int)

/** "Kopyala": the full address on the clipboard, marked sensitive (section 7, "Panoya alma"; Android 13 and later hide it). */
object DuetClip {
    fun of(url: String): ClipData = ClipData.newPlainText("Claude bağlantısı", url).apply {
        description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }

    fun copy(context: Context, url: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(of(url))
    }
}

/**
 * The live view: read again whenever the store changes and every minute, off the main thread (the address file is
 * decrypted to shorten it; only the short form leaves the read). Null until the first read.
 */
@Composable
fun rememberDuetShown(): DuetShown? {
    val context = LocalContext.current.applicationContext
    val version by SyncStore.version.collectAsState()
    val minute = rememberMinuteTick()
    val cfg = context.appContainer.repository.config.sync
    val shown by produceState<DuetShown?>(null, version, minute) {
        value = withContext(Dispatchers.IO) {
            val store = Sync.store(context)
            DuetShown(SyncShown(store.status().facts(), System.currentTimeMillis(), cfg.syncStaleHours), store.state().duetFacts(store.duetUrl()), cfg.duetRequestHours)
        }
    }
    return shown
}

private val amber = Color(0xFFFFD9A8)
private val pale = Color(0xFFECEBF5)

/** The row's star (design `DUET_DOT`): Claude's colour when open, amber with an error, pale otherwise. */
private fun duetDot(i: DuetInfo): Pair<Color, Color> = when {
    i.err != null -> amber to amber.copy(alpha = 0.5f)
    i.base == DuetBase.OPEN -> IzColor.claude to IzColor.claude.copy(alpha = 0.5f)
    i.base == DuetBase.CLOSED -> pale.copy(alpha = 0.45f) to pale.copy(alpha = 0.16f)
    i.base == DuetBase.UNPAIRED -> pale.copy(alpha = 0.35f) to pale.copy(alpha = 0.12f)
    else -> pale.copy(alpha = 0.55f) to pale.copy(alpha = 0.25f)
}

/** The Settings row under the sync row (settings_duet, settings_duet_closed). */
@Composable
fun DuetRow(v: DuetShown, onClick: () -> Unit) {
    val s = v.sync
    val i = DuetView.info(s.facts, v.duet, s.now, s.staleHours)
    val w = DuetView.words(s.facts, v.duet, i, s.now, s.staleHours, s.zone)
    val (c, g) = duetDot(i)
    StarNavCard(labelledValue("Claude bağlantısı: ", w.word), DuetView.rowLine(w, i), c, g, onClick)
}

/** The computer and Claude; the line is the tunnel: solid open, dashed on its way, dotted unknown, none closed. */
@Composable
private fun DuetPair(base: DuetBase) {
    val sy = if (base == DuetBase.OPEN) IzColor.claude else pale.copy(alpha = 0.55f)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.widthIn(max = PAIR_WIDTH.dp).fillMaxWidth().height(48.dp)) {
            val u = size.width / PAIR_WIDTH
            val y = 26.dp.toPx(); val a = Offset(46 * u, y); val b = Offset(234 * u, y)
            if (base != DuetBase.CLOSED && base != DuetBase.UNPAIRED) {
                val dash = when (base) { DuetBase.PENDING -> floatArrayOf(10f, 9f); DuetBase.UNKNOWN -> floatArrayOf(2f, 7f); else -> null }
                val alpha = if (base == DuetBase.PENDING) 0.6f else 0.75f
                pairLine(sy.copy(alpha = sy.alpha * alpha), dash)
            }
            // the computer
            if (base == DuetBase.UNPAIRED) drawCircle(pale.copy(alpha = 0.35f), 7.dp.toPx(), a, style = Stroke(1.2.dp.toPx()))
            else {
                drawCircle(Brush.radialGradient(listOf(sy.copy(alpha = 0.5f), Color.Transparent), a, 14.dp.toPx()), 14.dp.toPx(), a)
                drawCircle(sy, 7.dp.toPx(), a)
            }
            // Claude: an empty ring while closed or unpaired
            if (base == DuetBase.CLOSED || base == DuetBase.UNPAIRED) drawCircle(IzColor.claude.copy(alpha = 0.5f), 7.dp.toPx(), b, style = Stroke(1.2.dp.toPx()))
            else {
                drawCircle(Brush.radialGradient(listOf(IzColor.claude.copy(alpha = 0.55f), Color.Transparent), b, 14.dp.toPx()), 14.dp.toPx(), b)
                drawCircle(IzColor.claude, 7.dp.toPx(), b)
            }
        }
        PairLabels("bilgisayar", 18, "Claude", 30)
    }
}

/**
 * "Claude bağlantısı". [shown] is the tests' fixed view; the app reads the store. A tap is a request ([onWant],
 * default [Sync.duet]: written, then a round at once); when the round that applies it comes back while the page is
 * open, the page whispers it with the done sound. "Kopyala" reads the full address at the tap ([fullAddress]).
 */
@Composable
fun DuetPage(
    onBack: () -> Unit,
    onSync: () -> Unit,
    shown: DuetShown? = null,
    onWant: ((String) -> Unit)? = null,
    fullAddress: (suspend () -> String?)? = null,
) {
    val context = LocalContext.current.applicationContext
    val live = if (shown == null) rememberDuetShown() else null
    val v = shown ?: live ?: return
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    var whisper by remember { mutableStateOf<String?>(null) }
    // the want seen pending on this page; when it falls with "done", the page says so
    var waiting by remember { mutableStateOf(v.duet.want) }
    LaunchedEffect(v.duet.want, v.duet.result) {
        val want = v.duet.want
        if (want != null) waiting = want
        else {
            val w = waiting
            if (w != null && v.duet.result != null) {
                waiting = null
                if (v.duet.result == "done") { feedback.moment("done"); whisper = DuetView.doneWhisper(w) }
            }
        }
    }
    val s = v.sync
    val want: (String) -> Unit = { w ->
        waiting = w
        (onWant ?: { x -> Sync.duet(context, x) })(w)
        val level = SyncView.level(s.facts, s.now, s.staleHours)
        if (level == SyncLevel.BAD || SyncView.failing(s.facts)) whisper = DuetView.WAITING
    }
    val copy: () -> Unit = {
        scope.launch {
            val url = withContext(Dispatchers.IO) { (fullAddress ?: { Sync.duetUrl(context) })() }
            if (url != null) { DuetClip.copy(context, url); whisper = DuetView.COPIED }
        }
    }
    DuetPageContent(v, onBack, onSync, want, copy, overlay = { Whisper(whisper, onDismiss = { whisper = null }) })
}

/** The page's body for a fixed view (duet_* cases). */
@Composable
fun DuetPageContent(
    v: DuetShown,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onWant: (String) -> Unit,
    onCopy: () -> Unit,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val s = v.sync; val d = v.duet
    val i = DuetView.info(s.facts, d, s.now, s.staleHours)
    val w = DuetView.words(s.facts, d, i, s.now, s.staleHours, s.zone)
    val feedback = LocalFeedback.current
    Page(title = "Claude bağlantısı", subtitle = "Claude internetten bilgisayarındaki köprüye bağlanır", onBack = onBack, overlay = overlay) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            IzCard {
                DuetPair(i.base)
                Text(w.head, style = style("sectionTitle", IzColor.text).copy(fontSize = 18.sp, lineHeight = 22.5.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                Text(w.text + DuetView.staleText(s.facts, d, i, s.now, s.zone), style = style("note", IzColor.textDim), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                    for (b in DuetView.buttons(s.facts, d, i, s.now, s.staleHours)) {
                        when (b.act) {
                            DuetAct.SYNC -> Pill(b.label, { feedback.moment("open"); onSync() })
                            DuetAct.ON -> Pill(b.label, { onWant("on") }, main = b.main, color = IzColor.claude)
                            DuetAct.OFF -> Pill(b.label, { onWant("off") }, main = b.main, color = IzColor.claude)
                        }
                    }
                }
            }
            i.err?.let { code ->
                IzCard(Modifier.padding(top = 12.dp).border(1.dp, amber.copy(alpha = 0.35f), D.shape("card"))) {
                    Text("Son istek uygulanamadı", style = style("rowTitle", amber).copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold))
                    Text(DuetView.errText(code, v.requestHours), style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (i.base == DuetBase.OPEN && d.address != null) {
                Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.Bottom) {
                    SectionTitle("Bağlantı adresi", Modifier.weight(1f))
                    Text("claude.ai'de bağlayıcıya", style = style("rowMeta", IzColor.textFaint), modifier = Modifier.padding(bottom = 10.dp))
                }
                IzCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.address, style = style("note", IzColor.text.copy(alpha = 0.86f)).copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Light, fontSize = 13.5.sp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Pill("Kopyala", onCopy)
                    }
                }
                Text(DuetView.ADDRESS_NOTE, style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 8.dp))
            }
            val rows = DuetView.rows(d, i, s.now, s.zone)
            if (rows.isNotEmpty()) {
                SectionTitle("Durum", Modifier.padding(top = 20.dp))
                IzCard {
                    for ((k, value, tone) in rows) SettingRow(k) {
                        Text(value, style = style("rowMeta", if (tone == false) syncColor(SyncLevel.WARN) else IzColor.textDim))
                    }
                }
            }
            SectionTitle("Nasıl çalışır", Modifier.padding(top = 20.dp))
            Text(DuetView.howItWorks(v.requestHours), style = style("note", IzColor.textDim))
        }
    }
}
