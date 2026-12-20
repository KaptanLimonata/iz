package io.github.kaptanlimonata.iz.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.sync.Sync
import io.github.kaptanlimonata.iz.sync.SyncState
import io.github.kaptanlimonata.iz.sync.SyncStatus
import io.github.kaptanlimonata.iz.sync.SyncStore
import io.github.kaptanlimonata.iz.ui.design.Whisper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import io.github.kaptanlimonata.iz.sync.SyncOutcome
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.SettingRow
import io.github.kaptanlimonata.iz.ui.design.style
import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale
import java.time.ZoneId

/**
 * What the computer-sync row and page show, and nothing else (design `app.js` `syncInfo`). İz never probes
 * the network: it knows its pairing and the outcome of its own rounds. Times are UTC milliseconds. [host] is the paired
 * MagicDNS name; only its first label is shown. The round's error text is never shown (it can carry the paired name).
 */
data class SyncFacts(
    val paired: Boolean,
    val host: String? = null,
    val pairedAt: Long? = null,
    val lastOk: Long? = null,
    val lastTry: Long? = null,
    val outcome: SyncOutcome? = null,
    val code: Int? = null,
    val nextTry: Long? = null,
)

enum class SyncLevel { OFF, WAIT, OK, WARN, BAD }

/** The case's title (the page), short line (the row) and sentence (the page). */
data class SyncWords(val head: String, val line: String, val text: String)

/**
 * The rules of the design's sync cases, as pure functions of the facts, the time and the stale threshold (hours; the
 * design's `SYNC_STALE_H`, read from configuration by the caller).
 */
object SyncView {
    private const val NET_TXT = "Telefonda Tailscale kapalı olabilir ya da bilgisayar kapalı veya uykuda."

    /** Hours since the last good round, or since the pairing when there has been none; 0 when unpaired. */
    fun staleHours(f: SyncFacts, now: Long): Double = when {
        f.lastOk != null -> (now - f.lastOk) / 3_600_000.0
        f.paired && f.pairedAt != null -> (now - f.pairedAt) / 3_600_000.0
        else -> 0.0
    }

    fun failing(f: SyncFacts) = f.outcome != null && f.outcome != SyncOutcome.OK

    fun stale(f: SyncFacts, now: Long, staleHours: Int) = f.paired && staleHours(f, now) >= staleHours

    fun level(f: SyncFacts, now: Long, staleHours: Int): SyncLevel = when {
        !f.paired -> SyncLevel.OFF
        f.outcome == SyncOutcome.KEY -> SyncLevel.BAD
        stale(f, now, staleHours) || failing(f) -> SyncLevel.WARN
        f.lastOk != null -> SyncLevel.OK
        else -> SyncLevel.WAIT
    }

    /** "1 gündür", "3 gündür", "5 saattir": the design's `sinceTxt`. */
    fun since(hours: Double): String = when {
        hours >= 48 -> "${(hours / 24).toInt()} gündür"
        hours >= 24 -> "1 gündür"
        else -> "${maxOf(1, hours.toInt())} saattir"
    }

    fun words(f: SyncFacts, now: Long, staleHours: Int): SyncWords {
        if (!f.paired) return SyncWords("Eşleşmedi", "USB ile bir kez eşleştirilir", "Bu telefon henüz bir bilgisayarla eşleşmedi. Veri yalnız bu telefonda duruyor.")
        if (f.outcome == SyncOutcome.KEY) return SyncWords(
            "Bilgisayar eşleşmeyi kabul etmiyor", "yeniden eşleştirmek gerekiyor",
            "Bilgisayarda telefon yolu kapatıldı ya da başka bir eşleştirme yapıldı; bu telefonun anahtarı geçmiyor. Yeniden eşleştirince eşitleme kaldığı yerden sürer, veri İz'de bekliyor.",
        )
        if (f.lastOk == null && !failing(f)) return SyncWords("Eşleşti, ilk tur bekleniyor", "eşleşti; ilk tur birkaç dakika içinde", "İlk eşitleme birkaç dakika içinde olur. Telefonda Tailscale açık olmalı.")
        if (f.outcome == SyncOutcome.HTTP || f.outcome == SyncOutcome.LOCAL) return SyncWords(
            "Son tur tamamlanmadı", "son deneme bilgisayarda hata verdi",
            if (f.outcome == SyncOutcome.HTTP && f.code != null) "Bilgisayardaki köprü turu reddetti (hata ${f.code}); ayrıntısı köprünün kaydında. İz yeniden deniyor, veri İz'de bekliyor."
            else "Son tur tamamlanmadı. İz yeniden deniyor, veri İz'de bekliyor.",
        )
        if (f.lastOk == null) return SyncWords("Eşleşti, henüz eşitlenmedi", "bilgisayara henüz ulaşılamadı", "Bilgisayara henüz ulaşılamadı. $NET_TXT Veri İz'de bekliyor; ulaşınca hepsi gider.")
        if (stale(f, now, staleHours)) {
            val s = since(staleHours(f, now))
            return SyncWords(
                s.replaceFirstChar { it.uppercase(Locale.forLanguageTag("tr")) } + " eşitlenmedi", "$s eşitlenmedi · son deneme ulaşamadı",
                "Son deneme bilgisayara ulaşamadı. $NET_TXT Veri İz'de bekliyor; ulaşınca o anki tam yedek gider, arada kalan bir şey kaybolmaz.",
            )
        }
        if (failing(f)) return SyncWords("Son deneme ulaşamadı", "son deneme bilgisayara ulaşamadı", "Son deneme bilgisayara ulaşamadı. $NET_TXT İz birkaç dakika sonra yeniden dener.")
        return SyncWords("Eşitlendi", "Tailscale üzerinden", "Veri bilgisayarında güncel. Claude'un yazdıkları her turda gelir.")
    }

    private fun local(ms: Long, zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

    /** "bugün 22:46", "dün 23:10", "16 Aralık 21:08": the design's `relWhen`. */
    fun relWhen(ms: Long, now: Long, zone: ZoneId): String {
        val t = local(ms, zone); val today = local(now, zone).toLocalDate()
        val day = when (t.toLocalDate()) { today -> "bugün"; today.minusDays(1) -> "dün"; else -> Tr.dayMonth(t.toLocalDate()) }
        return "$day ${Tr.time(t)}"
    }

    fun hostLabel(host: String?): String = host?.substringBefore('.')?.takeIf { it.isNotBlank() } ?: "bilgisayar"

    /** The row's "when": eşleşmedi, the last good round, or henüz yok. */
    fun rowWhen(f: SyncFacts, now: Long, zone: ZoneId): String = when {
        !f.paired -> "eşleşmedi"
        f.lastOk != null -> relWhen(f.lastOk, now, zone)
        else -> "henüz yok"
    }

    /** The page's "Durum" rows: label, value and its tone (true good, false warning, null plain); empty when unpaired. */
    fun rows(f: SyncFacts, now: Long, staleHours: Int, zone: ZoneId): List<Triple<String, String, Boolean?>> {
        if (!f.paired) return emptyList()
        val out = mutableListOf<Triple<String, String, Boolean?>>()
        out += Triple("Son eşitleme", f.lastOk?.let { relWhen(it, now, zone) } ?: "henüz yok", if (stale(f, now, staleHours)) false else if (f.lastOk != null) true else null)
        val tried = f.lastTry?.let {
            relWhen(it, now, zone) + " · " + when (f.outcome) {
                SyncOutcome.OK -> "tamam"; SyncOutcome.KEY -> "anahtar geçmedi"
                SyncOutcome.HTTP -> f.code?.let { c -> "hata $c" } ?: "tamamlanmadı"; SyncOutcome.LOCAL -> "tamamlanmadı"
                else -> "ulaşamadı"
            }
        } ?: "henüz yok"
        out += Triple("Son deneme", tried, if (failing(f)) false else null)
        if (failing(f) && f.outcome != SyncOutcome.KEY && f.nextTry != null) out += Triple("Sonraki deneme", Tr.time(local(f.nextTry, zone)), null)
        out += Triple("Eşleşme", hostLabel(f.host) + (f.pairedAt?.let { " · " + Tr.dayMonth(local(it, zone).toLocalDate()) } ?: ""), null)
        return out
    }

    /** The pairing note under "Eşleştirme" for a paired phone. */
    fun pairedNote(f: SyncFacts, zone: ZoneId): String {
        val at = f.pairedAt?.let { local(it, zone) }?.let { " (${Tr.dayMonth(it.toLocalDate())} ${Tr.time(it)})" } ?: ""
        return "${hostLabel(f.host)} ile eşleşti$at. Yeniden eşleştirmek için telefonu USB ile tak ve eşleştirme komutunu yeniden çalıştır; eski anahtar o anda geçersiz olur."
    }

    val steps = listOf(
        "Telefonda Tailscale açık ve bilgisayarla aynı hesapta olsun.",
        "Telefonu USB ile bilgisayara tak.",
        "Bilgisayarda köprünün eşleştirme komutu çalışır (phone pair). İz adresi ve anahtarı oradan alır; burada bir şey yazman gerekmez.",
        "İz hemen bir deneme turu yapar; sonucu bu ekranda görünür.",
    )

    /** "dakikada bir", "yarım saatte bir", "saatte bir", "5 dakikada bir". */
    fun every(minutes: Int): String = when (minutes) { 1 -> "dakikada bir"; 30 -> "yarım saatte bir"; 60 -> "saatte bir"; else -> if (minutes % 60 == 0) "${minutes / 60} saatte bir" else "$minutes dakikada bir" }

    /** "Ne gider, ne gelir", with the round times of the sync configuration (tracking.json `bridge`). */
    fun whatGoes(debounceSeconds: Int, foregroundSeconds: Int, intervalMinutes: Int): String =
        "Her turda verinin tam yedeği ve son günlerin özeti bilgisayarına gider; Claude'un eklediği, düzelttiği ve sildiği kayıtlar dönüşte gelir. " +
            "Tur, bir değişiklikten ${Tr.duration((debounceSeconds / 60).toLong().coerceAtLeast(1))} sonra, İz açıkken ${every((foregroundSeconds / 60).coerceAtLeast(1))}, " +
            "arka planda ${every(intervalMinutes)} olur. Telefonda Tailscale kapalıyken veri İz'de bekler. Bildirim gelmez."

    /** The whisper of the pairing moment (the trial round's result while İz is open). */
    fun pairedWhisper(ok: Boolean) = if (ok) "Bilgisayarla eşleşti · deneme turu tamam" else "Eşleşti · deneme turu bilgisayara ulaşamadı"
}

/** What a sync view is drawn from: the facts, the clock, the stale threshold (hours) and the time zone. */
data class SyncShown(val facts: SyncFacts, val now: Long, val staleHours: Int, val zone: ZoneId = ZoneId.systemDefault())

/** The store's facts, as the views take them; the error text stays out (it can carry the paired name). */
fun SyncStatus.facts() = SyncFacts(
    paired = state != SyncState.UNPAIRED, host = host, pairedAt = pairedAt, lastOk = lastSyncAt,
    lastTry = lastTryAt, outcome = lastOutcome, code = lastCode, nextTry = nextTryAt,
)

/** A counter that steps at every turn of the wall-clock minute, for views whose relative times move with the clock. */
@Composable
internal fun rememberMinuteTick(): Long {
    var minute by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS); minute++ } }
    return minute
}

private const val MINUTE_MS = 60_000L

/**
 * The live sync view: read again whenever the store changes ([SyncStore.version]) and every minute (the relative times
 * and the stale threshold move with the clock); the read decrypts the key, so it runs off the main thread. Null until
 * the first read.
 */
@Composable
fun rememberSyncShown(): SyncShown? {
    val context = LocalContext.current.applicationContext
    val version by SyncStore.version.collectAsState()
    val minute = rememberMinuteTick()
    val stale = context.appContainer.repository.config.sync.syncStaleHours
    val shown by produceState<SyncShown?>(null, version, minute) {
        value = withContext(Dispatchers.IO) { SyncShown(Sync.status(context).facts(), System.currentTimeMillis(), stale) }
    }
    return shown
}

/**
 * "Bilgisayarla eşitleme". [shown] is the tests' fixed view; the app reads the store. When a pairing arrives while the
 * page is open, the trial round's result is whispered with its sound (screens.md, the pairing row): the first view
 * with a newer pairing and a try made after it.
 */
@Composable
fun SyncPage(onBack: () -> Unit, shown: SyncShown? = null) {
    val live = if (shown == null) rememberSyncShown() else null
    val v = shown ?: live ?: return
    val feedback = LocalFeedback.current
    val cfg = LocalContext.current.appContainer.repository.config.sync
    var whisper by remember { mutableStateOf<String?>(null) }
    // the pairing the page opened with is not news; a newer one is, until its trial round's result arrives
    var known by remember { mutableStateOf(v.facts.pairedAt) }
    var waiting by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(v.facts.pairedAt, v.facts.lastTry) {
        val f = v.facts
        val p = f.pairedAt
        if (f.paired && p != null && p != known) { known = p; waiting = p; feedback.moment("tick") }
        val w = waiting
        if (w != null && f.lastTry != null && f.lastTry >= w) {
            waiting = null
            val ok = f.outcome == SyncOutcome.OK
            feedback.moment(if (ok) "done" else "reject")
            whisper = SyncView.pairedWhisper(ok)
        }
    }
    SyncPageContent(
        v.facts, v.now, v.staleHours, SyncView.whatGoes(cfg.syncDebounceSeconds, cfg.foregroundSyncSeconds, cfg.syncIntervalMinutes), v.zone, onBack,
        overlay = { Whisper(whisper, onDismiss = { whisper = null }) },
    )
}

/** The design's star colours of the five levels (`SYNC_DOT`, `.sy-hero[data-sync]`). */
fun syncColor(level: SyncLevel): Color = when (level) {
    SyncLevel.OK -> Color(0xFFC4FFE2)
    SyncLevel.WAIT -> Color(0xFFECEBF5).copy(alpha = 0.6f)
    SyncLevel.WARN -> Color(0xFFFFD9A8)
    SyncLevel.BAD -> Color(0xFFFFB4BD)
    SyncLevel.OFF -> Color(0xFFECEBF5).copy(alpha = 0.45f)
}

/** A row title with its value in the plain weight: "Bilgisayarla son eşitleme: bugün 22:46". */
internal fun labelledValue(label: String, value: String): AnnotatedString = buildAnnotatedString {
    append(label)
    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = IzColor.text.copy(alpha = 0.82f))) { append(value) }
}

/** The Settings row (settings_sync, settings_sync_stale, settings_sync_unpaired). */
@Composable
fun SyncRow(f: SyncFacts, now: Long, staleHours: Int, zone: ZoneId = ZoneId.systemDefault(), onClick: () -> Unit) {
    val c = syncColor(SyncView.level(f, now, staleHours))
    StarNavCard(labelledValue("Bilgisayarla son eşitleme: ", SyncView.rowWhen(f, now, zone)), SyncView.words(f, now, staleHours).line, c, c.copy(alpha = 0.5f), onClick)
}

/** The pair views' canvas is 280 units wide: the two stars at 46 and 234, the line between 62 and 218, 26 dp down. */
internal const val PAIR_WIDTH = 280f

/** The line between the two stars of a pair view; [dash] in the design's px, scaled to the canvas like the design. */
internal fun DrawScope.pairLine(color: Color, dash: FloatArray?) {
    val u = size.width / PAIR_WIDTH
    val y = 26.dp.toPx()
    drawLine(color, Offset(62 * u, y), Offset(218 * u, y), 1.6.dp.toPx(), cap = StrokeCap.Round,
        pathEffect = dash?.let { d -> PathEffect.dashPathEffect(floatArrayOf(d[0] * u * density / 2.6f, d[1] * u * density / 2.6f)) })
}

/** The two names under a pair view, inset to sit under their stars. */
@Composable
internal fun PairLabels(left: String, leftInset: Int, right: String, rightInset: Int) {
    Row(Modifier.widthIn(max = PAIR_WIDTH.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left, style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(start = leftInset.dp))
        Text(right, style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(end = rightInset.dp))
    }
}

/** Two stars, the phone and the computer; the line between them is the state (solid, broken or absent). */
@Composable
private fun SyncPair(level: SyncLevel) {
    val c = syncColor(level)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.widthIn(max = PAIR_WIDTH.dp).fillMaxWidth().height(48.dp)) {
            val u = size.width / PAIR_WIDTH
            val y = 26.dp.toPx(); val a = Offset(46 * u, y); val b = Offset(234 * u, y)
            if (level != SyncLevel.OFF) {
                val dash = when (level) { SyncLevel.WAIT -> floatArrayOf(2f, 7f); SyncLevel.WARN -> floatArrayOf(10f, 9f); SyncLevel.BAD -> floatArrayOf(54f, 48f); else -> null }
                val alpha = when (level) { SyncLevel.WARN -> 0.55f; SyncLevel.BAD -> 0.5f; else -> 0.75f }
                pairLine(c.copy(alpha = c.alpha * alpha), dash)
            }
            for ((p, pc) in listOf(a to false, b to true)) {
                // unpaired: no glow (the design's `off` filter is none on the computer and a dim star on the phone)
                if (level != SyncLevel.OFF) drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), Color.Transparent), p, 14.dp.toPx()), 14.dp.toPx(), p)
                if (pc && level == SyncLevel.OFF) drawCircle(Color(0xFFECEBF5).copy(alpha = 0.35f), 7.dp.toPx(), p, style = Stroke(1.2.dp.toPx()))
                else drawCircle(c, 7.dp.toPx(), p)
            }
        }
        PairLabels("telefon", 26, "bilgisayar", 18)
    }
}

/** "Bilgisayarla eşitleme": the state, its rows, the pairing and what goes and comes (sync_* cases). */
@Composable
fun SyncPageContent(f: SyncFacts, now: Long, staleHours: Int, whatGoes: String, zone: ZoneId = ZoneId.systemDefault(), onBack: () -> Unit, overlay: @Composable BoxScope.() -> Unit = {}) {
    val level = SyncView.level(f, now, staleHours)
    val w = SyncView.words(f, now, staleHours)
    Page(title = "Bilgisayarla eşitleme", subtitle = "Tailscale üzerinden, yalnız senin bilgisayarın", onBack = onBack, overlay = overlay) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            IzCard {
                SyncPair(level)
                // the design's `.sy-head`: the condensed face at 600, 18 px, line 1.25
                Text(w.head, style = style("sectionTitle", IzColor.text).copy(fontSize = 18.sp, lineHeight = 22.5.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                Text(w.text, style = style("note", IzColor.textDim), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp))
            }
            val rows = SyncView.rows(f, now, staleHours, zone)
            if (rows.isNotEmpty()) {
                SectionTitle("Durum", Modifier.padding(top = 20.dp))
                IzCard {
                    for ((k, v, tone) in rows) SettingRow(k) {
                        Text(v, style = style("rowMeta", when (tone) { true -> syncColor(SyncLevel.OK); false -> syncColor(SyncLevel.WARN); null -> IzColor.textDim }))
                    }
                }
            }
            if (!f.paired) {
                Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.Bottom) {
                    SectionTitle("Eşleştirme", Modifier.weight(1f))
                    Text("bir kez, USB ile", style = style("rowMeta", IzColor.textFaint), modifier = Modifier.padding(bottom = 10.dp))
                }
                IzCard {
                    SyncView.steps.forEachIndexed { i, s ->
                        Row(Modifier.padding(top = if (i == 0) 0.dp else 10.dp)) {
                            // the design's `.sy-steps`: 14 px, line 1.5
                            val st = style("note", IzColor.text.copy(alpha = 0.86f)).copy(fontSize = 14.sp, lineHeight = 21.sp)
                            Text("${i + 1}.", style = st, modifier = Modifier.width(22.dp))
                            Text(s, style = st)
                        }
                    }
                }
            } else {
                SectionTitle("Eşleştirme", Modifier.padding(top = 20.dp))
                Text(SyncView.pairedNote(f, zone), style = style("note", IzColor.textDim))
            }
            SectionTitle("Ne gider, ne gelir", Modifier.padding(top = 20.dp))
            Text(whatGoes, style = style("note", IzColor.textDim))
        }
    }
}
