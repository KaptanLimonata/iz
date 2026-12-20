package io.github.kaptanlimonata.iz.ui.relations

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.relations.RelationsData
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.MoodPalette
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.NightState
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.RelationsConfig
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.StatusTexts
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.RangeChips
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.field.DayRange
import io.github.kaptanlimonata.iz.ui.field.RangeSheet
import io.github.kaptanlimonata.iz.ui.field.rangeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * The four relations (architecture/tracking.md section 8; heart rate in sleep left with heart rate).
 * [a] and [b] are the two fields' style keys (`IzFields`): the line on the sky between them opens the screen.
 */
enum class RelationKind(val title: String, val a: String, val b: String) {
    MORNING("Sabah rengi ve gece", "sleep", "mood"),
    RHYTHM("Uyku ve günün ritmi", "sleep", "mood"),
    STEPS("Adım ve yerler", "steps", "location"),
    SCREEN("Son ekran ve uykuya geçiş", "screen", "sleep"),
}

/** What a relation screen shows: İz's computation for the range ([RelationsData]) and each awake day's time in bed (for a night without the watch). */
data class RelationsView(val result: RelationsData.Result, val inBedMinutes: Map<LocalDate, Long>, val config: RelationsConfig = RelationsConfig())

/** The data for [from]..[to] from the app's repository ([from] null: from the first night), computed on every call, never stored. */
suspend fun loadRelations(context: Context, start: LocalDate?, to: LocalDate): RelationsView = withContext(Dispatchers.IO) {
    val repo = context.appContainer.repository
    val from = start ?: (repo.allSleeps().mapNotNull { it.wakeAt?.toLocalDate() }.minOrNull() ?: to).coerceAtMost(to)
    val result = RelationsData(repo).compute(from, to, StatusAccess.current(context))
    // time in bed of the merged night opening each day: the faint ray of a night without the watch
    val inBed = SleepStats.classify(repo.allSleeps(), repo.config.sleepRules)
        .filter { (it.kind == SleepKind.MAIN || it.kind == SleepKind.RECOVERY) && it.sleep.wakeAt != null && it.sleep.wakeAt.toLocalDate() in from..to }
        .filter { it.sleep.bedAt != null }
        .groupBy { it.sleep.wakeAt!!.toLocalDate() }.mapValues { (_, v) -> v.minBy { it.sleep.wakeAt!! }.sleep.let { s -> Duration.between(s.bedAt, s.wakeAt).toMinutes() } }
    RelationsView(result, inBed, repo.config.relations)
}

private const val NONCAUSAL = "Birlikte görülenler; biri ötekinin sebebi demek değildir."
private const val SHOWN_DAYS = 31

/**
 * A relation screen as the approved design draws it (design/iz2/shots/link_*.png; constellation/app.js LINKVIEW):
 * the two fields' stars, the range ("14 gün", "30 gün", "Hepsi", "Aralık seç"), the relation's summary and its days.
 * Mood is only colour; every comparison carries "Birlikte görülenler; biri ötekinin sebebi demek değildir."
 * Without records, without the watch or without the permission the screen says so. [onOpen] opens the other relation
 * of the same two fields, [onPermissions] the permissions page, [onImport] the Timeline import; [load] is the data
 * (tests give their own).
 */
@Composable
fun RelationScreen(
    kind: RelationKind,
    onBack: () -> Unit,
    onOpen: (RelationKind) -> Unit = {},
    onPermissions: () -> Unit = {},
    onImport: () -> Unit = {},
    today: LocalDate = LocalDate.now(),
    load: (suspend (LocalDate?, LocalDate) -> RelationsView)? = null,
) {
    val context = LocalContext.current
    var range by remember { mutableIntStateOf(0) }
    var custom by remember { mutableStateOf<DayRange?>(null) }
    var rangeSheet by remember { mutableStateOf(false) }
    var bySleep by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<RelationsView?>(null) }
    val r = rangeOf(range, today, custom)
    LaunchedEffect(kind, r) { view = (load ?: { f, t -> loadRelations(context, f, t) })(r.from, r.to) }
    val a = IzFields.all.getValue(kind.a); val b = IzFields.all.getValue(kind.b)

    Page(
        title = kind.title, subtitle = "${a.name} · ${b.name}", onBack = onBack,
        overlay = { RangeSheet(rangeSheet, today, custom, onClose = { rangeSheet = false }, onShow = { custom = it; range = 3; rangeSheet = false }) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            PairHead(a.color, b.color)
            val customLabel = custom?.let { "${Tr.dayMonthShort(it.from!!)} – ${Tr.dayMonthShort(it.to)}" } ?: "Aralık seç"
            RangeChips(listOf("14 gün", "30 gün", "Hepsi", customLabel), range) { if (it == 3) rangeSheet = true else range = it }
            val v = view ?: return@Column
            when (kind) {
                RelationKind.MORNING -> Morning(v, onPermissions) { onOpen(RelationKind.RHYTHM) }
                RelationKind.RHYTHM -> Rhythm(v, bySleep, { bySleep = it }, onPermissions)
                RelationKind.STEPS -> Steps(v, onPermissions, onImport)
                RelationKind.SCREEN -> Screen(v, onPermissions)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ shared parts

@Composable
private fun PairHead(ca: Color, cb: Color) {
    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
        val y = size.height / 2; val x0 = size.width * 0.28f; val x1 = size.width * 0.72f
        drawLine(Brush.horizontalGradient(listOf(ca, cb), x0, x1), Offset(x0, y), Offset(x1, y), 1.5.dp.toPx())
        for ((x, c) in listOf(x0 to ca, x1 to cb)) {
            drawCircle(c.copy(alpha = 0.35f), 10.dp.toPx(), Offset(x, y))
            drawCircle(c, 5.dp.toPx(), Offset(x, y))
        }
    }
}

@Composable
private fun Section(title: String, span: String? = null, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(title, Modifier.weight(1f))
            span?.let { Text(it, style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp)) }
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier.padding(top = 10.dp)) =
    Text(text, style = style("note", IzColor.textDim).copy(fontSize = 12.5.sp), modifier = modifier)

@Composable
private fun Quiet(text: String, action: Pair<String, () -> Unit>? = null) {
    IzCard {
        Text(text, style = style("note", IzColor.textDim))
        action?.let { (label, go) -> Pill(label, onClick = go, modifier = Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun DayLabel(d: LocalDate) = Text(Tr.dayMonthShort(d), style = style("rowMeta", IzColor.textDim), modifier = Modifier.width(52.dp))

/** A mood as colour only: a glowing dot, or a dashed ring when there is no record. */
@Composable
private fun MoodDot(m: MoodPoint?, size: Dp) {
    Canvas(Modifier.size(size + 6.dp).semantics { contentDescription = if (m == null) "ölçüm yok" else "ruh hali rengi" }) {
        val c = Offset(this.size.width / 2, this.size.height / 2); val rad = size.toPx() / 2
        if (m == null) drawCircle(IzColor.textFaint, rad - 0.5.dp.toPx(), c, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f, 2.5f))))
        else {
            val col = Color(MoodPalette.argb(m))
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.45f), Color.Transparent), c, rad * 1.7f), rad * 1.7f, c)
            drawCircle(col, rad, c)
        }
    }
}

/**
 * The night as a ray, ten hours filling [w] (style.css `.lk .ray`): the faint head is the time to fall asleep, the
 * bright body the watch's sleep; without the watch a dashed frame as long as the time in bed; an orange dot over a
 * recovery sleep.
 */
@Composable
private fun Ray(w: Dp, state: NightState, latency: Long?, sleep: Double?, inBed: Long?) {
    Canvas(Modifier.width(w).height(12.dp)) {
        if (state == NightState.SABAHLAMA) return@Canvas
        val h = 6.dp.toPx(); val top = size.height - h; val full = size.width
        val r = CornerRadius(h / 2)
        fun sc(m: Double) = (m / RAY_FULL_MINUTES * full).toFloat().coerceAtMost(full)
        if (sleep == null) {
            val len = sc((inBed ?: 0L).toDouble())
            if (len > 0f) drawRoundRect(RAY_BED, Offset(0.5f, top + 0.5f), Size(len - 1f, h - 1f), r,
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))))
            return@Canvas
        }
        val lat = sc((latency ?: 0L).toDouble())
        val len = minOf(sc(sleep), full - lat)
        if (lat > 0f) drawRoundRect(RAY_LATENCY, Offset(0f, top), Size(lat, h), r)
        drawRoundRect(RAY_GLOW, Offset(lat - 2.dp.toPx(), top - 2.dp.toPx()), Size(len + 4.dp.toPx(), h + 4.dp.toPx()), CornerRadius(h))
        drawRoundRect(Brush.horizontalGradient(listOf(RAY_SLEEP.copy(alpha = 0.45f), RAY_SLEEP), lat, lat + len), Offset(lat, top), Size(len, h), r)
        if (state == NightState.RECOVERY) drawCircle(RECOVERY, 3.dp.toPx(), Offset(lat + len, top - 3.dp.toPx()))
    }
}

/** A value bar (style.css `.lk .lbar`): 5 dp high, rounded; [glow] for the steps bar. */
@Composable
private fun Bar(width: Dp, color: Color, glow: Boolean = false) {
    Canvas(Modifier.width(width.coerceAtLeast(2.dp)).height(9.dp)) {
        val h = 5.dp.toPx(); val top = (size.height - h) / 2
        if (glow) drawRoundRect(color.copy(alpha = 0.25f), Offset(-2.dp.toPx(), top - 2.dp.toPx()), Size(size.width + 4.dp.toPx(), h + 4.dp.toPx()), CornerRadius(h))
        drawRoundRect(color, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
    }
}

/** The minutes a night's ray fills its whole width with (ten hours). */
private const val RAY_FULL_MINUTES = 600.0

/** Steps that fill a steps bar; more draw it full. */
private const val FULL_BAR_STEPS = 14_000.0

/** Minutes that fill a screen-and-sleep average bar; more draw it full. */
private const val FULL_BAR_SCREEN_MINUTES = 45.0

private val RAY_SLEEP = Color(0xFFD4CEFF)
private val RAY_LATENCY = Color(212, 206, 255, 56)
private val RAY_BED = Color(212, 206, 255, 89)
private val RAY_GLOW = Color(190, 180, 255, 40)
private val RECOVERY = Color(0xFFFFB067)
private val BAR_LATENCY = Color(0xFF8F84FF)
private val BAR_GAP = Color(220, 216, 245, 179)

@Composable
private fun PermissionCard(text: String, button: String, onPermissions: () -> Unit) = Quiet(text, button to onPermissions)

private fun nightLabel(state: NightState, sleep: Double?) = when {
    state == NightState.SABAHLAMA -> "sabahladın"
    sleep != null -> Tr.duration(sleep)
    else -> "saat verisi yok"
}

@Composable
private fun NightValue(state: NightState, sleep: Double?, modifier: Modifier) =
    Text(nightLabel(state, sleep), style = style("rowMeta", if (sleep != null && state != NightState.SABAHLAMA) IzColor.text else IzColor.textFaint), modifier = modifier)

private fun <T> lastDays(rows: List<T>, date: (T) -> LocalDate): List<T> = rows.sortedByDescending(date).take(SHOWN_DAYS)

@Composable
private fun MoreNote(count: Int) { if (count > SHOWN_DAYS) Note("Aralığın son $SHOWN_DAYS günü; daha eskisi için aralığı daralt.") }

private fun placeLabel(p: Place?) = if (p == null) "Yurt dışı" else "${p.district}, ${p.province}"

/** Local minutes since the epoch (Relations' clock) as "HH:MM". */
private fun minuteTime(m: Long) = Tr.time(LocalDateTime.ofEpochSecond(m * 60, 0, ZoneOffset.UTC))

// ------------------------------------------------------------------------------------------------ sabah rengi ve gece

@Composable
private fun Morning(v: RelationsView, onPermissions: () -> Unit, onRhythm: () -> Unit) {
    val res = v.result.morning
    val noPerm = HealthType.SLEEP !in v.result.access.health
    val h = "Gecenin uykusuna göre sabah rengi"
    when {
        noPerm -> Section(h) { PermissionCard("Health Connect'te uyku verisini okuma izni yok.", "İzni aç", onPermissions) }
        res.message == "no_watch" -> Section(h) { Quiet("Saat verisi yok: uyku süresi saatten gelir. Bu aralıkta saatten uyku kaydı gelmedi.") }
        res.message == "no_morning" -> Section(h) { Quiet("Bu aralıkta sabah ölçümü yok.") }
        else -> Section(h, "saatin uykusu · ilk ölçüm") {
            IzCard {
                val use = res.rows.filter { it.state == NightState.NIGHT && it.sleepMinutes != null && it.firstMood != null }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (g in res.groups) {
                        val members = use.filter { (g.fromHours == null || it.sleepMinutes!! >= g.fromHours * 60) && (g.toHours == null || it.sleepMinutes!! < g.toHours * 60) }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Orb(g.color)
                            val label = when { g.fromHours == null -> "${g.toHours} saatten az"; g.toHours == null -> "${g.fromHours} saat ve üstü"; else -> "${g.fromHours}-${g.toHours} saat" }
                            Text(label, style = style("rowMeta", IzColor.text).copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 8.dp))
                            Row(Modifier.padding(top = 4.dp)) { members.forEach { MoodDot(it.firstMood, 7.dp) } }
                            if (g.color == null) Text("az sabah", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 11.sp))
                        }
                    }
                }
                val out = res.rows.size - use.size
                if (out > 0) Note("$out gün gruplara girmedi: saat verisi olmayan gece, telafi uykusu, gecesi olmayan gün ya da sabah ölçümü olmayan gün.")
                Note(NONCAUSAL)
            }
        }
    }
    if (!noPerm) Section("Gece gece", "uyku · o sabahın ilk rengi") {
        IzCard {
            for (d in lastDays(res.rows) { it.date }) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                DayLabel(d.date)
                Ray(112.dp, d.state, d.latency, d.sleepMinutes, v.inBedMinutes[d.date])
                NightValue(d.state, d.sleepMinutes, Modifier.weight(1f).padding(start = 12.dp))
                MoodDot(d.firstMood, 13.dp)
            }
            MoreNote(res.rows.size)
            Note("Parlak ışın saatin uykusu, soluk başı uykuya dalma; turuncu nokta telafi uykusu, ortalamaya girmez. Kesikli halka: o sabah ölçüm yok. Tarih kalkışın günüdür.")
        }
    }
    Section("Aynı iki alanın öteki bağı") { LinkChip(RelationKind.RHYTHM, onRhythm) }
}

@Composable
private fun Orb(m: MoodPoint?) {
    Canvas(Modifier.size(64.dp).semantics { contentDescription = if (m == null) "az sabah" else "ortalama renk" }) {
        val c = Offset(size.width / 2, size.height / 2)
        if (m == null) drawCircle(IzColor.textFaint, size.minDimension / 2 - 1.dp.toPx(), c, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))))
        else {
            val col = Color(MoodPalette.argb(m))
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.4f), Color.Transparent), c, size.minDimension / 2), size.minDimension / 2, c)
            drawCircle(col, size.minDimension / 2 - 6.dp.toPx(), c)
        }
    }
}

@Composable
private fun LinkChip(kind: RelationKind, onClick: () -> Unit) {
    val feedback = LocalFeedback.current
    val a = IzFields.all.getValue(kind.a); val b = IzFields.all.getValue(kind.b)
    IzCard(onClick = { feedback.moment("open"); onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.width(34.dp).height(12.dp)) {
                val y = size.height / 2
                drawLine(Brush.horizontalGradient(listOf(a.color, b.color)), Offset(4.dp.toPx(), y), Offset(size.width - 4.dp.toPx(), y), 1.dp.toPx())
                drawCircle(a.color, 3.dp.toPx(), Offset(4.dp.toPx(), y)); drawCircle(b.color, 3.dp.toPx(), Offset(size.width - 4.dp.toPx(), y))
            }
            Text(kind.title, style = style("rowTitle"), modifier = Modifier.weight(1f).padding(start = 10.dp))
            Text("›", style = style("rowTitle", IzColor.textFaint))
        }
    }
}

// ------------------------------------------------------------------------------------------------ uyku ve günün ritmi

@Composable
private fun Rhythm(v: RelationsView, bySleep: Boolean, onSort: (Boolean) -> Unit, onPermissions: () -> Unit) {
    val res = v.result.rhythm
    val h = "Gece ve ertesi gün"
    if (HealthType.SLEEP !in v.result.access.health) { Section(h) { PermissionCard("Health Connect'te uyku verisini okuma izni yok.", "İzni aç", onPermissions) }; return }
    if (res.message == "no_sleep") { Section(h) { Quiet("Bu aralıkta uyku kaydı yok.") }; return }
    Section(h, trailing = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SortChip("Tarihe göre", !bySleep) { onSort(false) }
            SortChip("Uykuya göre", bySleep) { onSort(true) }
        }
    }) {
        IzCard {
            val shown = lastDays(res.rows) { it.date }.let { if (bySleep) it.sortedByDescending { r -> r.sleepMinutes ?: -1.0 } else it }
            for (n in shown) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                DayLabel(n.date)
                Column {
                    val inBed = v.inBedMinutes[n.date]
                    val ticks = if (n.state == NightState.SABAHLAMA || n.nightMotion == null || inBed == null) 0 else (n.nightMotion * inBed / 60).roundToInt().coerceIn(0, 12)
                    Row(Modifier.height(6.dp)) { repeat(ticks) { Canvas(Modifier.width(3.dp).height(6.dp)) { drawLine(IzColor.textDim, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx()) } } }
                    Ray(92.dp, n.state, n.latency, n.sleepMinutes, inBed)
                }
                NightValue(n.state, n.sleepMinutes, Modifier.weight(1f).padding(start = 12.dp))
                Row { n.positions.forEach { MoodDot(it, 11.dp) } }
            }
            MoreNote(res.rows.size)
            Note("Işın: saatin uykusu, soluk başı uykuya dalma süresi; üstteki çentikler gece hareketi. Noktalar: günün dört ölçümü. Tarih kalkışın günüdür.")
        }
    }
    val thirds = "Kısa ve uzun gecelerden sonra"
    if (res.shown) Section(thirds, "dört ölçümün ortalama rengi") {
        IzCard {
            for ((label, colors) in listOf("En kısa ${res.third} gece" to res.short, "En uzun ${res.third} gece" to res.long))
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = style("rowMeta", IzColor.text), modifier = Modifier.weight(1f))
                    Row { colors.forEach { MoodDot(it, 16.dp) } }
                }
            Note("Gruplar saatin uykusuna göre; saat verisi olmayan gece ve telafi uykusu girmez.")
            Note(NONCAUSAL)
        }
    } else if (res.message == "no_watch") Section(thirds) { Quiet("Saat verisi yok: geceler uzunluğa göre ayrılamıyor.") }
}

/** The small two-way sort chip of "Gece ve ertesi gün" (link_day_rhythm). */
@Composable
private fun SortChip(text: String, on: Boolean, onClick: () -> Unit) {
    val feedback = LocalFeedback.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape).then(if (on) Modifier.background(IzColor.accent) else Modifier.border(1.dp, IzColor.hairline, shape))
            .clickable(role = Role.Tab) { feedback.moment("tick"); onClick() }.semantics { selected = on }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(text, style = style("note", if (on) IzColor.ink else IzColor.textDim).copy(fontSize = 12.sp)) }
}

// ------------------------------------------------------------------------------------------------ adım ve yerler

@Composable
private fun Steps(v: RelationsView, onPermissions: () -> Unit, onImport: () -> Unit) {
    val res = v.result.places
    val noPerm = HealthType.STEPS !in v.result.access.health
    val stepsColor = IzFields.all.getValue("steps").color
    if (noPerm) Section("Adım") { PermissionCard("Health Connect'te adım verisini okuma izni yok.", "İzni aç", onPermissions) }
    Section("Gün gün", "adım · günün yerleri") {
        IzCard {
            for (d in lastDays(res.rows) { it.date }) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                DayLabel(d.date)
                Column(Modifier.weight(1f)) {
                    val steps = d.steps
                    if (steps != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Bar((150 * (steps / FULL_BAR_STEPS).coerceAtMost(1.0)).dp, stepsColor, glow = true)
                        Text(StatusTexts.thousands(steps.roundToInt().toLong()), style = style("rowMeta", IzColor.text), modifier = Modifier.padding(start = 8.dp))
                    } else Text("adım yok", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp))
                    // the day's districts by time, durations brighter (link_steps_places), then the time on the road
                    val parts = d.places.map { (p, m) -> placeLabel(p) to Tr.duration(m) } + listOfNotNull(d.travelMinutes.takeIf { it > 0 }?.let { "yolda" to Tr.duration(it) })
                    val text = if (parts.isEmpty()) AnnotatedString("kalış yok") else buildAnnotatedString {
                        parts.forEachIndexed { i, (name, time) ->
                            if (i > 0) append(" · ")
                            append("$name ")
                            withStyle(SpanStyle(color = IzColor.text)) { append(time) }
                        }
                    }
                    Text(text, style = style("rowMeta", if (parts.isEmpty()) IzColor.textFaint else IzColor.textDim).copy(fontSize = 12.sp), modifier = Modifier.padding(top = 2.dp))
                }
            }
            MoreNote(res.rows.size)
        }
    }
    val h = "İlçeye göre adım"
    if (res.message == "no_stays") Section(h) { Quiet("Bu aralıkta kalış yok. Kalışlar Zaman Çizelgesi'nden ya da elle eklenir.", "Zaman Çizelgesi'ni içe aktar" to onImport) }
    else if (!noPerm) Section(h, "günün en uzun kalınan ilçesi") {
        IzCard {
            for (p in res.byPlace.sortedByDescending { it.avgSteps ?: -1.0 }) Column(Modifier.padding(vertical = 6.dp)) {
                Text(placeLabel(p.place), style = style("rowMeta", IzColor.text).copy(fontWeight = FontWeight.SemiBold))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    val avg = p.avgSteps
                    if (avg != null) {
                        Bar((190 * (avg / FULL_BAR_STEPS).coerceAtMost(1.0)).dp, stepsColor, glow = true)
                        Text("ort. ${StatusTexts.thousands(avg.roundToInt().toLong())}", style = style("rowMeta", IzColor.text), modifier = Modifier.padding(start = 8.dp))
                    } else Canvas(Modifier.width(40.dp).height(9.dp)) {
                        // fewer days than minGroupNights: drawn faint, no value (tracking.md section 8)
                        drawRoundRect(RAY_BED, Offset(0.5f, 2.dp.toPx()), Size(size.width - 1f, 5.dp.toPx()), CornerRadius(2.5.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))))
                    }
                    Text("${p.days} gün", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp), modifier = Modifier.padding(start = 8.dp))
                }
            }
            Note(NONCAUSAL)
        }
    }
}

// ------------------------------------------------------------------------------------------------ son ekran ve uykuya geçiş

@Composable
private fun Screen(v: RelationsView, onPermissions: () -> Unit) {
    val res = v.result.screen
    if (!v.result.access.usage) { Section("Son ekran") { PermissionCard("Kullanım verisi erişimi yok: son ekranın saati bilinmiyor.", "Erişimi aç", onPermissions) }; return }
    if (res.message == "no_sleep") { Section("Son ekran") { Quiet("Bu aralıkta uyku kaydı yok.") }; return }
    val gap = BAR_GAP; val lat = BAR_LATENCY
    val counted = res.rows.filter { it.state == NightState.NIGHT && it.a != null }
    if (res.avgK != null && res.avgA != null) Section("Ekran ve uyku", "ortalama") {
        IzCard {
            Text("Ekran kapandıktan uykuya dalana kadar", style = style("rowMeta", IzColor.text))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)) {
                Bar((170 * (res.avgK / FULL_BAR_SCREEN_MINUTES).coerceAtMost(1.0)).dp, lat)
                Text(Tr.duration(res.avgK), style = style("rowMeta", IzColor.text), modifier = Modifier.padding(start = 8.dp))
                Text("${counted.size} gece", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp), modifier = Modifier.padding(start = 8.dp))
            }
            Text("Yattıktan sonra ekranda geçen süre", style = style("rowMeta", IzColor.text))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Bar((170 * (res.avgA / FULL_BAR_SCREEN_MINUTES).coerceAtMost(1.0)).dp, gap)
                Text(Tr.duration(res.avgA), style = style("rowMeta", IzColor.text), modifier = Modifier.padding(start = 8.dp))
                Text("ekrana baktığın ${res.lookedNights} / ${counted.size} gece", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp), modifier = Modifier.padding(start = 8.dp))
            }
            Note("\"Yattım\"a basmak da ekranı açar; son ekran, uykuya dalmadan önceki son kapanıştır. Telafi uykusu ve saat verisi olmayan gece girmez.")
        }
    } else if (res.message == "no_watch") Section("Ekran ve uyku") { Quiet("Saat verisi yok: uykuya dalış anı saatten gelir.") }
    Section("Gece gece", "yatakta ekran · ekrandan uykuya") {
        IzCard {
            for (n in lastDays(res.rows) { it.date }) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                DayLabel(n.date)
                if (n.state == NightState.SABAHLAMA || n.bedMin == null) { Text("sabahladın", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp)); return@Row }
                Column(Modifier.weight(1f)) {
                    val asleep = n.asleepMin; val k = n.k
                    // the screen-off time needs K; a night without screen coverage still shows its sleep time
                    val top = "yatış ${minuteTime(n.bedMin)}" + when {
                        asleep != null && k != null -> " · ekran kapandı ${minuteTime(asleep - k)} · uyku ${minuteTime(asleep)}"
                        asleep != null -> " · uyku ${minuteTime(asleep)}"
                        else -> ""
                    }
                    Text(top, style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp))
                    // screen coverage missing (no_coverage): only the line above, nothing below it
                    if (n.why == null || n.why == "no_watch") Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                        when {
                            n.why == "no_watch" -> Text("saat yok", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp))
                            else -> {
                                if (n.looked) { Bar(minOf(80, (n.a!! * 2).toInt()).dp, gap); Text(Tr.duration(n.a), style = style("rowMeta", IzColor.text), modifier = Modifier.padding(start = 6.dp, end = 10.dp)) }
                                else Text("ekrana bakmadın", style = style("rowMeta", IzColor.textFaint).copy(fontSize = 12.sp), modifier = Modifier.padding(end = 10.dp))
                                Bar(minOf(80, (k!! * 2).toInt()).dp, lat); Text(Tr.duration(k), style = style("rowMeta", IzColor.text), modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
            MoreNote(res.rows.size)
            Note("Açık çizgi: yattıktan sonra ekranda geçen süre. Mor çizgi: ekran kapandıktan uykuya dalana kadar (saatten). Tarih kalkışın günüdür.")
        }
    }
}
