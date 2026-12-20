package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.SleepSummary
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.DateTimeField
import io.github.kaptanlimonata.iz.ui.design.DayHeader
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.NoteField
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.RangeChips
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.StatRow
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.drawStar
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.nav.izViewModel
import io.github.kaptanlimonata.iz.ui.sleep.SleepViewModel
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private val SleepStyle get() = IzFields.all.getValue("sleep")

/** The range of a page's charts: last 14 or 30 days, all, or a chosen span. */
internal data class DayRange(val from: LocalDate?, val to: LocalDate) {
    fun contains(d: LocalDate) = (from == null || !d.isBefore(from)) && !d.isAfter(to)
}

internal fun rangeOf(choice: Int, today: LocalDate, custom: DayRange?): DayRange = when (choice) {
    0 -> DayRange(today.minusDays(13), today)
    1 -> DayRange(today.minusDays(29), today)
    2 -> DayRange(null, today)
    else -> custom ?: DayRange(today.minusDays(13), today)
}

/** The sleep page (field_sleep): last night, main action, nights' rays for the range, averages. */
@Composable
fun SleepPage(trackerId: Long, onBack: () -> Unit, onRecords: () -> Unit, links: @Composable () -> Unit = {}) {
    val vm = izViewModel(key = "sleep-$trackerId") { SleepViewModel(it, trackerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val feedback = LocalFeedback.current
    var range by remember { mutableIntStateOf(0) }
    var custom by remember { mutableStateOf<DayRange?>(null) }
    var rangeSheet by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<Sleep?>(null) }
    var adding by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    var deleted by remember { mutableStateOf<Sleep?>(null) }
    val color = SleepStyle.color

    Page(
        title = s.tracker?.name ?: "Uyku", onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onRecords() }, description = "Kayıtlar") { Icon(Icons.AutoMirrored.Filled.List, null, tint = IzColor.textDim) } },
        overlay = {
            SleepEditor(trackerId, editor, adding, s.sessions, onClose = { editor = null; adding = false }, onMessage = { whisper = it }, onDeleted = { deleted = it })
            RangeSheet(rangeSheet, s.today, custom, onClose = { rangeSheet = false }, onShow = { custom = it; range = 3; rangeSheet = false })
            Whisper(whisper, onDismiss = { whisper = null })
            DeletedSleepWhisper(trackerId, deleted, onDismiss = { deleted = null })
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            // hero: big star, last night or the running session
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
                Canvas(Modifier.size(72.dp)) { drawStar(center, 15f, color, SleepStyle.glow, if (s.open != null) 1.5f else 1.2f) }
                Spacer(Modifier.width(16.dp))
                Column {
                    val open = s.open
                    val last = s.lastNight
                    when {
                        open != null -> {
                            Text(Tr.duration(Duration.between(open.bedAt, LocalDateTime.now()).toMinutes()), style = style("heroValue"))
                            Text("Yatıyorsun · ${Tr.sinceTime(open.bedAt!!)}", style = style("rowMeta", color))
                        }
                        last != null -> {
                            // the watch's sleep leads; without watch data the in-bed time does
                            val bed = last.timeInBedMinutes?.let { Tr.duration(it) } ?: "yok"
                            val span = "${Tr.time(last.sleep.bedAt!!)} → ${Tr.time(last.sleep.wakeAt!!)}"
                            if (last.sleepMinutes != null) {
                                Text("Uyku ${Tr.duration(last.sleepMinutes)}", style = style("heroValue"))
                                Text("Yatakta $bed · $span", style = style("rowMeta", IzColor.textDim))
                            } else {
                                Text("Yatakta $bed", style = style("heroValue"))
                                Text("uyku: saat verisi yok · $span", style = style("rowMeta", IzColor.textDim))
                            }
                        }
                        // nothing until the nights first arrive, so a page that has records never says it has none
                        s.loaded -> Text("Henüz kayıt yok", style = style("heroValue"))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Pill(if (s.open == null) "Yattım" else "Kalktım", main = true, color = color, onClick = {
                    if (s.open == null) { feedback.moment("start"); vm.goToBed() } else { feedback.moment("end"); vm.wakeUp() }
                })
                Pill("Elle ekle", onClick = { feedback.moment("open"); adding = true })
                Pill("Kayıtlar", onClick = { feedback.moment("open"); onRecords() })
            }
            if (s.sessions.isEmpty()) { links(); return@Column }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Geceler", Modifier.weight(1f))
                Text("soluk ışın yatakta · parlak ışın uyku (saat)", style = style("rowMeta", IzColor.textFaint))
            }
            val customLabel = custom?.let { "${Tr.dayMonthShort(it.from!!)} – ${Tr.dayMonthShort(it.to)}" } ?: "Aralık seç"
            RangeChips(listOf("14 gün", "30 gün", "Hepsi", customLabel), range) { if (it == 3) rangeSheet = true else range = it }
            val r = rangeOf(range, s.today, custom)
            val inRange = s.sessions.filter { r.contains(it.dayKey) }
            IzCard {
                SleepRays(inRange, s.nights, r, s.today, s.watch)
                Text(
                    "Soluk ışın \"Yattım\"dan \"Kalktım\"a yatakta geçen süredir; içindeki parlak ışın saatin ölçtüğü uykudur. " +
                        "Parlak ışını olmayan gecenin saat verisi yoktur. Turuncu nokta: telafi uykusu. " +
                        "Kesik çizgi: kalkışı girilmemiş yarım oturum. Şekerlemeler ışın olmaz.",
                    style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            val sum = rangeSummary(s.sessions, r, s.rules)
            StatRow(listOf(
                (rangeWatchAverage(inRange, s.nights)?.let { Tr.duration(it) } ?: "yok") to "uyku, ortalama (saat)",
                (sum.avgMinutes?.let { Tr.duration(it) } ?: "yok") to "yatakta, ortalama",
                (inRange.mapNotNull { s.latency[it.id] }.takeIf { it.isNotEmpty() }?.average()?.let { Tr.duration(it) } ?: "yok") to "dalma süresi",
            ))
            Spacer(Modifier.height(8.dp))
            StatRow(listOf(
                countAndTime(sum.recoveryCount, sum.recoveryMinutes) to "telafi uykusu",
                countAndTime(sum.napCount, sum.napMinutes) to "şekerleme",
                inRange.count { !it.isComplete && it !== s.open }.toString() to "yarım oturum",
            ))
            Text(
                "Ortalamalara yalnız ana uykular girer. ${s.rules.mainSleepMinutes / 60} saatten kısa uyku şekerlemedir; " +
                    "önceki uyanıştan en az ${s.rules.recoveryGapHours} saat sonra yatılan uyku telafi uykusudur.",
                style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp),
            )
            links()
        }
    }
}

/** "Kayıt silindi" with "geri al" after a sleep is deleted: the undo adds [deleted] back as it was. */
@Composable
private fun BoxScope.DeletedSleepWhisper(trackerId: Long, deleted: Sleep?, onDismiss: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    Whisper(deleted?.let { "Kayıt silindi" }, onDismiss = onDismiss, actionLabel = "geri al", onAction = {
        val d = deleted ?: return@Whisper
        scope.launch { repo.addSleep(trackerId, d.bedAt, d.wakeAt, d.note, d.flagged); feedback.moment("back") }
        onDismiss()
    })
}

/**
 * The day whose ray column a session is drawn in, and whose evening 20:00 starts its axis: the wake-up day; a session
 * without a wake-up belongs to the night its bedtime starts, so a bedtime from 12:00 on counts for the next day.
 */
internal fun rayDay(s: Sleep): LocalDate {
    s.wakeAt?.let { return it.toLocalDate() }
    val bed = s.bedAt!!
    return if (bed.hour >= 12) bed.toLocalDate().plusDays(1) else bed.toLocalDate()
}

/** Minutes after 20:00 of the evening before [day]; the axis spans 0..960 (20:00 to 12:00). */
internal fun minutesOnAxis(t: LocalDateTime, day: LocalDate): Long = Duration.between(day.minusDays(1).atTime(20, 0), t).toMinutes()

/**
 * The summary of the sleeps in [r], kinds decided on the whole history: summarizing only the range's sleeps
 * would turn a recovery sleep on its first day into a main sleep. A range [from, to] is the [SleepStats.summarizeDays]
 * window of its length ending at [DayRange.to].
 */
internal fun rangeSummary(all: List<Sleep>, r: DayRange, rules: SleepRules): SleepSummary {
    val from = r.from ?: return SleepStats.summarize(all.filter { r.contains(it.dayKey) }, rules)
    val days = (r.to.toEpochDay() - from.toEpochDay() + 1).toInt()
    return SleepStats.summarizeDays(all, days, r.to, rules)
}

/** The parts of the watch's sleep records inside a night's time in bed ([bed], [wake]): the bright ray. */
internal fun watchSpans(bed: LocalDateTime, wake: LocalDateTime, watch: List<WatchSleep>, zone: ZoneId): List<Pair<LocalDateTime, LocalDateTime>> {
    fun local(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
    return watch.map { local(it.startMs) to local(it.endMs) }
        .filter { (a, b) -> a.isBefore(wake) && b.isAfter(bed) }
        .map { (a, b) -> maxOf(a, bed) to minOf(b, wake) }
        .sortedBy { it.first }
}

/**
 * The watch-sleep average of the sessions in a range: each session finds its night, and a night split in parts
 * counts once however many of its parts are in the range.
 */
internal fun rangeWatchAverage(inRange: List<Sleep>, nights: Map<Long, SleepNight>): Double? =
    averageWatchSleep(inRange.mapNotNull { nights[it.id] }.distinct())

/** The average watch sleep of the main sleeps among [nights] that have one; null when none has. */
internal fun averageWatchSleep(nights: List<SleepNight>): Double? =
    nights.filter { it.kind == SleepKind.MAIN }.mapNotNull { it.sleepMinutes }.takeIf { it.isNotEmpty() }?.average()

/** "1 · 6 sa 47 dk": how many and how long in all; "0" when there is none. */
private fun countAndTime(count: Int, minutes: Long): String = if (count == 0) "0" else "$count · ${Tr.duration(minutes)}"

/**
 * The nights as rays on an evening-to-noon axis (screens.md "Uyku ışınları"): 20:00 at the top, 12:00 next day at the
 * bottom, one column per day. In bed is a faint ray from bed to wake with a glowing dot at the wake; a recovery sleep
 * carries a warm dot above its ray; a half session is a dashed warm line from its bedtime with "?" below; naps draw no
 * ray. The watch's sleep ([watch], clipped to the time in bed by [watchSpans]) is a bright ray inside the faint one.
 * Longer than 45 days: one ray per week from the main sleeps' average bed and wake.
 */
@Composable
internal fun SleepRays(sessions: List<Sleep>, nights: Map<Long, SleepNight>, range: DayRange, today: LocalDate, watch: List<WatchSleep> = emptyList()) {
    val from = range.from ?: sessions.minOfOrNull { it.dayKey } ?: today
    val days = (Duration.between(from.atStartOfDay(), range.to.atStartOfDay()).toDays() + 1).toInt().coerceAtLeast(1)
    val weekly = days > 45
    val ray = SleepStyle.color
    val measurer = rememberTextMeasurer()
    val q = style("rowMeta", IzColor.warnText)
    Column {
        if (weekly) Text("haftalık", style = style("rowMeta", IzColor.textFaint), modifier = Modifier.align(Alignment.End))
        Row {
            // each hour label sits on its grid line: 22, 02, 06, 10 are 2, 6, 10, 14 hours down the 16-hour axis
            Box(Modifier.height(186.dp).padding(end = 6.dp)) {
                for ((k, l) in listOf("22", "02", "06", "10").withIndex()) {
                    Text(l, style = style("rowMeta", IzColor.textFaint), modifier = Modifier.offset(y = (186f * (2 + 4 * k) / 16f - 8f).dp))
                }
            }
            Canvas(Modifier.weight(1f).height(186.dp)) {
                // minutes after 20:00 of the evening before the day the sleep belongs to; the axis spans 16 h
                fun y(m: Long) = (m.coerceIn(0L, 960L) / 960f) * size.height
                fun y(m: Float) = (m.coerceIn(0f, 960f) / 960f) * size.height
                for (k in 0..3) {
                    val yy = size.height * (2f + 4f * k) / 16f
                    drawLine(IzColor.hairline, Offset(0f, yy), Offset(size.width, yy), 1f)
                }
                val cols = if (weekly) (days + 6) / 7 else days
                val w = size.width / cols
                val beam = (w * 0.55f).coerceIn(2.dp.toPx(), 6.dp.toPx())
                fun col(d: LocalDate) = Duration.between(from.atStartOfDay(), d.atStartOfDay()).toDays().toInt().let { if (weekly) it / 7 else it }
                fun drawRay(x: Float, y0: Float, y1: Float) {
                    val tl = Offset(x - beam / 2, y0)
                    val sz = Size(beam, (y1 - y0).coerceAtLeast(beam))
                    val cr = CornerRadius(beam / 2)
                    drawRoundRect(ray.copy(alpha = 0.16f), tl, sz, cr)
                    drawRoundRect(ray.copy(alpha = 0.3f), tl, sz, cr, style = Stroke(0.6.dp.toPx()))
                    drawCircle(ray.copy(alpha = 0.45f), 3.dp.toPx(), Offset(x, y1))
                    drawCircle(Color.White, 1.5.dp.toPx(), Offset(x, y1))
                }
                if (weekly) {
                    val mains = sessions.filter { nights[it.id]?.kind == SleepKind.MAIN }.groupBy { col(it.dayKey) }
                    for ((idx, list) in mains) {
                        if (idx !in 0 until cols) continue
                        val bed = list.map { minutesOnAxis(it.bedAt!!, it.dayKey).toFloat() }.average().toFloat()
                        val wake = list.map { minutesOnAxis(it.wakeAt!!, it.dayKey).toFloat() }.average().toFloat()
                        drawRay(w * idx + w / 2, y(bed), y(wake))
                    }
                    return@Canvas
                }
                for (s in sessions) {
                    val day = rayDay(s)
                    val idx = col(day)
                    if (idx !in 0 until cols) continue
                    val x = w * idx + w / 2
                    val bed = s.bedAt ?: continue
                    val kind = nights[s.id]?.kind
                    if (s.wakeAt != null) {
                        if (kind == SleepKind.NAP) continue
                        val y0 = y(minutesOnAxis(bed, day))
                        drawRay(x, y0, y(minutesOnAxis(s.wakeAt, day)))
                        // the watch's sleep inside the time in bed: a bright ray (#d4ceff 0.25 → 0.95)
                        for ((a, b) in watchSpans(bed, s.wakeAt, watch, ZoneId.systemDefault())) {
                            val ya = y(minutesOnAxis(a, day)); val yb = y(minutesOnAxis(b, day))
                            if (yb - ya < 1f) continue
                            drawRoundRect(
                                Brush.verticalGradient(listOf(ray.copy(alpha = 0.25f), ray.copy(alpha = 0.95f)), ya, yb),
                                Offset(x - beam / 2, ya), Size(beam, yb - ya), CornerRadius(beam / 2),
                            )
                        }
                        if (kind == SleepKind.RECOVERY) drawCircle(IzColor.warnText, 1.3.dp.toPx(), Offset(x, y0 - 7.dp.toPx()))
                    } else {
                        val y0 = y(minutesOnAxis(bed, day))
                        val y1 = (y0 + 50.dp.toPx()).coerceAtMost(size.height)
                        drawLine(IzColor.warnText, Offset(x, y0), Offset(x, y1), 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                        val t = measurer.measure("?", q)
                        drawText(t, topLeft = Offset(x - t.size.width / 2f, (y1 + 2.dp.toPx()).coerceAtMost(size.height - t.size.height)))
                    }
                }
            }
        }
    }
}

/** The sleep records (records_sleep): day headers, newest first; a row opens the editor. */
@Composable
fun SleepRecordsPage(trackerId: Long, onBack: () -> Unit) {
    val vm = izViewModel(key = "sleep-$trackerId") { SleepViewModel(it, trackerId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val feedback = LocalFeedback.current
    var editor by remember { mutableStateOf<Sleep?>(null) }
    var adding by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    var deleted by remember { mutableStateOf<Sleep?>(null) }
    Page(
        title = "${s.tracker?.name ?: "Uyku"} kayıtları", subtitle = "${s.sessions.size} kayıt", onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); adding = true }, description = "Elle ekle") { Icon(Icons.Filled.Add, null, tint = IzColor.text) } },
        overlay = {
            SleepEditor(trackerId, editor, adding, s.sessions, onClose = { editor = null; adding = false }, onMessage = { whisper = it }, onDeleted = { deleted = it })
            Whisper(whisper, onDismiss = { whisper = null })
            DeletedSleepWhisper(trackerId, deleted, onDismiss = { deleted = null })
        },
    ) {
        val groups = s.sessions.groupBy { it.dayKey }
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            for ((day, list) in groups) {
                item(key = "d$day") { DayHeader(dayTitle(day)) }
                items(list, key = { it.id }) { r -> SleepRow(r, s.nights[r.id], s.open) { feedback.moment("open"); editor = r } }
            }
        }
    }
}

/**
 * The line under a sleep row (records_sleep): the row's right side is the in-bed time; below it the
 * watch's sleep or its absence, the night's kind, then the note.
 */
internal fun sleepRowMeta(r: Sleep, night: SleepNight?, half: Boolean): String? {
    val measure = when {
        half -> "yarım oturum, süreye girmez"
        night == null -> null
        night.kind == SleepKind.NAP -> "şekerleme"
        else -> (night.sleepMinutes?.let { "uyku ${Tr.duration(it)}" } ?: "uyku: saat verisi yok") +
            if (night.kind == SleepKind.RECOVERY) " · telafi uykusu" else ""
    }
    return listOfNotNull(measure, r.note.ifBlank { null }).joinToString(" · ").ifBlank { null }
}

@Composable
private fun SleepRow(r: Sleep, night: SleepNight?, open: Sleep?, onClick: () -> Unit) {
    val bed = r.bedAt
    val wake = r.wakeAt
    val half = !r.isComplete && r !== open
    val title = when {
        bed != null && wake != null -> "${Tr.time(bed)} → ${Tr.time(wake)}" + if (wake.toLocalDate() != bed.toLocalDate()) "  ertesi gün" else ""
        bed != null && r === open -> "${Tr.time(bed)} → sürüyor"
        bed != null -> "${Tr.time(bed)} → kalkış girilmedi"
        else -> "? → ${Tr.time(wake!!)}"
    }
    val meta = sleepRowMeta(r, night, half)
    RecordRow(
        title = title, meta = meta, trailing = r.durationMinutes?.let { Tr.duration(it) }, trailingUnit = "yatakta",
        marker = { StarMarker(SleepStyle.color, SleepStyle.glow, open = half) }, onClick = onClick,
    )
}

/** The sleep editor sheet (edit_wheel): bed and wake with wheels, note, who added it, Save, Delete → confirm → undo. */
@Composable
fun BoxScope.SleepEditor(
    trackerId: Long,
    initial: Sleep?,
    adding: Boolean,
    all: List<Sleep>,
    onClose: () -> Unit,
    onMessage: (String) -> Unit,
    onDeleted: (Sleep) -> Unit,
) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    val visible = initial != null || adding
    val now = LocalDateTime.now().withSecond(0).withNano(0)
    var bed by remember(initial, adding) { mutableStateOf(initial?.bedAt ?: now.minusHours(8)) }
    var wake by remember(initial, adding) { mutableStateOf(initial?.wakeAt ?: now) }
    var note by remember(initial, adding) { mutableStateOf(initial?.note.orEmpty()) }
    var openField by remember(initial, adding) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(initial) { mutableStateOf(false) }
    var error by remember(initial, adding) { mutableStateOf<String?>(null) }
    val days = remember { (0 until 90).map { now.toLocalDate().minusDays(89L - it) } + now.toLocalDate().plusDays(1) }
    val overlaps = all.any { it.id != initial?.id && it.bedAt != null && it.wakeAt != null && it.bedAt < wake && bed < it.wakeAt }

    IzSheet(visible && !confirmDelete, onDismiss = onClose, title = if (initial == null) "Elle ekle" else "Kaydı düzenle") {
        Text("Uyku · ${Tr.dayMonth(initial?.dayKey ?: wake.toLocalDate())}", style = style("rowMeta", IzColor.textDim))
        DateTimeField("Yatış", bed, { bed = it; error = null }, days, openField == "bed") { openField = if (openField == "bed") null else "bed" }
        DateTimeField("Kalkış", wake, { wake = it; error = null }, days, openField == "wake") { openField = if (openField == "wake") null else "wake" }
        NoteField(note, { note = it }, multiline = true, maxChars = repo.config.bridgeNoteMaxChars)
        if (overlaps) Text("Bu aralık başka bir uyku kaydıyla çakışıyor; yine de kaydedilir.", style = style("note", IzColor.warnText), modifier = Modifier.padding(top = 10.dp))
        if (error != null) Text(error!!, style = style("note", IzColor.danger), modifier = Modifier.padding(top = 10.dp))
        Text(if (initial == null) "Sen ekliyorsun" else "Sen ekledin", style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(top = 14.dp, bottom = 12.dp))
        WideButton("Kaydet", color = SleepStyle.color, onClick = {
            if (!wake.isAfter(bed)) { feedback.moment("reject"); error = "Kalkış yatıştan sonra olmalı."; return@WideButton }
            if (wake.isAfter(LocalDateTime.now())) { feedback.moment("reject"); error = "Kalkış gelecekte olamaz."; return@WideButton }
            scope.launch {
                if (initial == null) repo.addSleep(trackerId, bed, wake, note) else repo.updateSleep(initial.id, trackerId, bed, wake, note, flagged = false)
                feedback.moment("save")
                onMessage(if (initial == null) "Uyku eklendi" else "Kayıt güncellendi")
            }
            onClose()
        })
        if (initial != null) {
            Spacer(Modifier.height(8.dp))
            WideButton("Sil", kind = ButtonKind.Danger, onClick = { confirmDelete = true })
        }
    }
    IzSheet(confirmDelete, onDismiss = { confirmDelete = false }, title = "Kayıt silinsin mi?") {
        val r = initial
        if (r != null) Text(
            "${r.bedAt?.let { Tr.time(it) } ?: "?"} → ${r.wakeAt?.let { Tr.time(it) } ?: "?"} · ${Tr.dayMonth(r.dayKey)}. Birkaç saniye geri alınabilir.",
            style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 16.dp),
        )
        WideButton("Sil", kind = ButtonKind.Danger, onClick = {
            val r2 = initial ?: return@WideButton
            scope.launch {
                repo.deleteSleep(r2.id)
                feedback.moment("delete")
                onDeleted(r2)
            }
            confirmDelete = false
            onClose()
        })
        Spacer(Modifier.height(8.dp))
        WideButton("Vazgeç", kind = ButtonKind.Ghost, onClick = { confirmDelete = false })
    }
}

/** "Aralık seç" (range_sheet): start and end day wheels; an end before the start refuses "Göster". */
@Composable
internal fun BoxScope.RangeSheet(visible: Boolean, today: LocalDate, current: DayRange?, onClose: () -> Unit, onShow: (DayRange) -> Unit) {
    val feedback = LocalFeedback.current
    var from by remember(visible) { mutableStateOf(current?.from ?: today.minusDays(13)) }
    var to by remember(visible) { mutableStateOf(current?.to ?: today) }
    var open by remember(visible) { mutableStateOf<String?>(null) }
    val days = remember(today) { (0 until 730).map { today.minusDays(729L - it) } }
    IzSheet(visible, onDismiss = onClose, title = "Aralık seç") {
        DateTimeField("Başlangıç", from.atStartOfDay(), { from = it.toLocalDate() }, days, open == "from", dateOnly = true) { open = if (open == "from") null else "from" }
        DateTimeField("Bitiş", to.atStartOfDay(), { to = it.toLocalDate() }, days, open == "to", dateOnly = true) { open = if (open == "to") null else "to" }
        val bad = from.isAfter(to)
        if (bad) Text("Başlangıç bitişten sonra olamaz.", style = style("note", IzColor.danger), modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(14.dp))
        WideButton("Göster", onClick = { if (bad) feedback.moment("reject") else onShow(DayRange(from, to)) })
    }
}
