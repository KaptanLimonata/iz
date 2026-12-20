package io.github.kaptanlimonata.iz.ui.sky

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.EndAction
import io.github.kaptanlimonata.iz.domain.SessionExclusivity
import io.github.kaptanlimonata.iz.domain.SessionRules
import io.github.kaptanlimonata.iz.domain.SessionState
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.ui.design.D
import io.github.kaptanlimonata.iz.ui.design.Feedback
import io.github.kaptanlimonata.iz.ui.design.FieldStyle
import io.github.kaptanlimonata.iz.ui.design.HoldToAct
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzDims
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.IzMotion
import io.github.kaptanlimonata.iz.ui.design.IzType
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.LocalMotion
import io.github.kaptanlimonata.iz.ui.design.Placement
import io.github.kaptanlimonata.iz.ui.design.PlacedStar
import io.github.kaptanlimonata.iz.ui.design.SkyBackground
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.drawStar
import io.github.kaptanlimonata.iz.ui.design.grouped
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.field.WATER_AMOUNTS
import io.github.kaptanlimonata.iz.ui.field.instantText
import io.github.kaptanlimonata.iz.ui.home.CardModel
import io.github.kaptanlimonata.iz.ui.home.GenericCard
import io.github.kaptanlimonata.iz.ui.home.HealthCard
import io.github.kaptanlimonata.iz.ui.home.HomeViewModel
import io.github.kaptanlimonata.iz.ui.home.InstantCard
import io.github.kaptanlimonata.iz.ui.home.LocationCard
import io.github.kaptanlimonata.iz.ui.home.MoodCard
import io.github.kaptanlimonata.iz.ui.home.SessionCard
import io.github.kaptanlimonata.iz.ui.home.SleepCard
import io.github.kaptanlimonata.iz.ui.mood.moodColor
import io.github.kaptanlimonata.iz.ui.nav.izViewModel
import io.github.kaptanlimonata.iz.ui.relations.RelationKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime

/** One star of today's sky, in sky units (407 × 904). */
internal data class SkyStar(
    val card: CardModel,
    val style: FieldStyle,
    val x: Float,
    val y: Float,
    val value: String,
    val running: Boolean,
    val moodDots: List<Color?>? = null,
)

/** The user's own fields take their colour from the tracker; size and glow of "kendi alanların" (tokens: coffee). */
private fun ownStyle(t: Tracker): FieldStyle {
    val c = Color(t.color.toInt())
    return FieldStyle("own-${t.id}", t.name, "daily", c, c.copy(alpha = 0.4f), IzFields.all.getValue("coffee").coreDp, null, null)
}

/** The sleep star's two value lines (components.md "Etiket"): in-bed time, then watch sleep or its absence. */
internal fun sleepLines(n: SleepNight): String =
    "yatakta ${n.timeInBedMinutes?.let { Tr.duration(it) } ?: "yok"}\n" + (n.sleepMinutes?.let { "uyku ${Tr.duration(it)}" } ?: "uyku: saat verisi yok")

/**
 * The link lines of the sky (components.md "Bağ çizgisi"; design data.js LINKS): one per pair of fields, the relation
 * screen it opens. "Uyku ve günün ritmi" shares the sleep and mood pair and has no line of its own: it is reached from
 * the morning screen and the field pages' "Bağlar".
 */
internal val SKY_LINKS = RelationKind.entries.filter { it != RelationKind.RHYTHM }

/** The value lines of a star without today's record. */
private val NO_RECORD_LINES = setOf("bugün yok", "henüz yok", "kayıt yok")

/** A star "has today's record" for the link's light: its value line is not one of the no-record lines. */
private fun hasToday(s: SkyStar): Boolean = s.value !in NO_RECORD_LINES

/** The key a tracker's running session has in the exclusivity rules (tracking.md section 2). */
private fun exclusivityKey(t: Tracker): String = SessionExclusivity.key(t.builtinKey, t.id)

/** The distance from [p] to the segment [a]–[b]. */
private fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a; val len2 = ab.x * ab.x + ab.y * ab.y
    val t = if (len2 == 0f) 0f else (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
    return (p - (a + ab * t)).getDistance()
}

/** The design's field style of a card: sleep, mood and location by type, the ready fields by their built-in key. */
internal fun fieldStyleKey(c: CardModel): String? = when (c) {
    is SleepCard -> "sleep"; is MoodCard -> "mood"; is LocationCard -> "location"
    else -> when (val k = c.tracker.builtinKey) {
        null -> null
        BuiltinKey.NOTIFICATIONS -> "notif"
        else -> k.takeIf { IzFields.all[it]?.xDp != null }
    }
}

/** What a running session field says on the sky (design: "Okuyorsun · 23:38'den beri"). */
internal fun sessionVerb(t: Tracker): String = when (t.builtinKey) {
    BuiltinKey.READING -> "Okuyorsun"
    BuiltinKey.MEAL -> "Yiyorsun"
    BuiltinKey.SPORT -> "Spor yapıyorsun"
    BuiltinKey.WORK -> "Çalışıyorsun"
    BuiltinKey.SHOWER -> "Duştasın"
    BuiltinKey.CHORES -> "Ev işi yapıyorsun"
    BuiltinKey.HOBBY -> "Hobiyle uğraşıyorsun"
    else -> "${t.name} sürüyor"
}

internal fun sessionValue(c: SessionCard): String = when {
    c.openSince != null -> "${sessionVerb(c.tracker)} · ${Tr.sinceTime(c.openSince)}"
    // a meal counts meals, not minutes (design: "3 öğün")
    c.tracker.builtinKey == BuiltinKey.MEAL -> if (c.todayCount > 0) "${c.todayCount} öğün" else "bugün yok"
    c.todayMinutes > 0 -> "bugün ${Tr.duration(c.todayMinutes)}"
    else -> "bugün yok"
}

/** Water: today's sum; weight: the latest (for example "2.390 ml", "70,5 kg"). */
internal fun instantValue(c: InstantCard): String = when (c.tracker.builtinKey) {
    BuiltinKey.WATER -> if (c.todayCount > 0) instantText(c.tracker, c.todaySum) else "bugün yok"
    else -> c.last?.let { instantText(c.tracker, it) } ?: "henüz yok"
}

/** "uyku" → "uykudan": the ablative of a field's name, lower case (a common noun, no apostrophe). */
internal fun fieldAblative(name: String): String = Tr.ablative(name.lowercase()).replace("'", "")

/** Today's stars: the design's fields at their places, the user's own placed by rule; with the sky's extension (dp). */
internal fun skyStars(cards: List<CardModel>): Pair<List<SkyStar>, Float> {
    val fixed = mutableListOf<SkyStar>()
    val own = mutableListOf<CardModel>()
    for (c in cards) {
        val key = fieldStyleKey(c)
        if (key == null) { own += c; continue }
        val st = IzFields.all.getValue(key)
        fixed += when (c) {
            is SleepCard -> {
                val open = c.openSince
                val v = when {
                    open != null -> "Yatıyorsun · ${Tr.sinceTime(open)}"
                    c.lastNight != null -> sleepLines(c.lastNight)
                    else -> "kayıt yok"
                }
                SkyStar(c, st, st.xDp!!, st.yDp!!, v, running = open != null)
            }
            is MoodCard -> {
                val dots = c.todayRhythm.map { r -> r?.let { moodColor(it.point) } }
                SkyStar(c, st, st.xDp!!, st.yDp!!, if (c.anyToday) "bugünün ritmi" else "bugün yok", false, dots)
            }
            is LocationCard -> SkyStar(c, st, st.xDp!!, st.yDp!!, c.stayNow ?: c.current?.place ?: "bugün yok", false)
            is SessionCard -> SkyStar(c, st, st.xDp!!, st.yDp!!, sessionValue(c), running = c.openSince != null)
            is InstantCard -> SkyStar(c, st, st.xDp!!, st.yDp!!, instantValue(c), false)
            is HealthCard -> SkyStar(c, st, st.xDp!!, st.yDp!!, c.today?.let {
                when (c.tracker.builtinKey) {
                    BuiltinKey.STEPS, BuiltinKey.NOTIFICATIONS -> grouped(it)
                    BuiltinKey.SCREEN -> Tr.duration(it)
                    else -> "${Tr.number(it, 0)} ort."
                }
            } ?: "bugün yok", false)
            is GenericCard -> SkyStar(c, st, st.xDp!!, st.yDp!!, c.today?.let { genericValue(c.tracker, it.value, it.text) } ?: "bugün yok", false)
        }
    }
    val placed = Placement.place(
        fixed.map { PlacedStar(it.style.key, it.style.name, it.x, it.y, if (it.style.key == "mood") MOOD_LABEL_BOTTOM else STAR_LABEL_BOTTOM) },
        links = SKY_LINKS.map { it.a to it.b }.filter { (a, b) -> fixed.any { it.style.key == a } && fixed.any { it.style.key == b } },
        new = own.map { "own-${it.tracker.id}" to it.tracker.name },
    )
    val ownStars = own.zip(placed.placed).map { (c, p) ->
        when (c) {
            is SessionCard -> SkyStar(c, ownStyle(c.tracker), p.x, p.y, sessionValue(c), running = c.openSince != null)
            is InstantCard -> SkyStar(c, ownStyle(c.tracker), p.x, p.y, instantValue(c), false)
            else -> SkyStar(c, ownStyle(c.tracker), p.x, p.y, (c as GenericCard).today?.let { genericValue(c.tracker, it.value, it.text) } ?: "bugün yok", false)
        }
    }
    return (fixed + ownStars) to placed.extensionDp
}

/** How far below its centre a star's label reaches (dp), and the mood star's with its rhythm dots. */
private const val STAR_LABEL_BOTTOM = 50f
private const val MOOD_LABEL_BOTTOM = 98f

private fun genericValue(t: Tracker, v: Double?, text: String): String = when (t.type) {
    TrackerType.BOOLEAN -> if ((v ?: 0.0) >= 1.0) "bugün yapıldı" else "bugün yok"
    TrackerType.CHOICE -> text.ifBlank { "bugün yok" }
    TrackerType.DURATION -> v?.let { Tr.duration(it) } ?: "bugün yok"
    else -> v?.let { Tr.number(it, t.decimals) + if (t.unit.isNotBlank()) " ${t.unit}" else "" } ?: "bugün yok"
}

/**
 * The sky (design/iz2/README.md "Gök", "Dokunuş kuralı"): stars of the fields at their places; tap opens the field's
 * page, a 0.7 s hold does the field's main action (sleep starts or ends, mood opens its entry, location opens the
 * day's entry, own fields add or mark today). The running session's star grows and its light lines turn.
 */
@Composable
fun SkyScreen(
    onOpenTracker: (Tracker) -> Unit,
    onSettings: () -> Unit,
    onMoodEntry: (Tracker) -> Unit,
    onDayEntry: (Tracker) -> Unit,
    onMealEntry: (trackerId: Long, sessionId: Long) -> Unit = { _, _ -> },
    onStatus: () -> Unit = {},
    onLink: (RelationKind) -> Unit = {},
) {
    val vm = izViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val feedback = LocalFeedback.current
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    var whisper by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) { vm.refresh(); onPauseOrDispose { } }

    val (stars, extension) = remember(state) { skyStars(state.cards) }
    val sleeping = stars.any { it.running && it.style.key == "sleep" }
    // exclusivity (tracking.md section 2): what a running session forbids now; a forbidden star is dimmed and says until when
    val rules = repo.config.exclusivity
    val runningKeys = stars.filter { it.running }.associate { exclusivityKey(it.card.tracker) to it.card.tracker.name }
    fun blocker(s: SkyStar): String? {
        if (s.running || runningKeys.isEmpty()) return null
        val key = exclusivityKey(s.card.tracker)
        val isSession = s.card is SessionCard || s.card is SleepCard
        val r = if (isSession) (SessionExclusivity.decide(runningKeys.keys, key, rules) as? StartDecision.Reject)?.blocker
                else runningKeys.keys.sorted().firstOrNull { it in rules.alone }
        return r?.let { runningKeys.getValue(it) }
    }

    Box(Modifier.fillMaxSize().background(IzColor.skyBottom)) {
        SkyBackground()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sx = maxWidth.value / IzDims.skyWidthDp
            val sy = maxHeight.value / (IzDims.skyHeightDp + extension)
            // link lines (components.md "Bağ çizgisi"): 1 dp; lit when both ends have today's record, faint while sleeping.
            // A tap within LINK_TAP_DP of a line opens its relation screen; stars above take their own taps.
            fun recordToday(s: SkyStar): Boolean = when (val c = s.card) {
                is SleepCard -> c.last?.dayKey == state.today
                is MoodCard -> c.anyToday
                else -> hasToday(s)
            }
            val lines = SKY_LINKS.mapNotNull { k ->
                val a = stars.firstOrNull { it.style.key == k.a } ?: return@mapNotNull null
                val b = stars.firstOrNull { it.style.key == k.b } ?: return@mapNotNull null
                Triple(k, a, b)
            }
            Canvas(Modifier.fillMaxSize().pointerInput(lines) {
                detectTapGestures { p ->
                    lines.map { (k, a, b) -> k to distanceToSegment(p, Offset(a.x * sx * density, a.y * sy * density), Offset(b.x * sx * density, b.y * sy * density)) }
                        .filter { it.second <= LINK_TAP_DP.dp.toPx() }.minByOrNull { it.second }?.let { feedback.moment("open"); onLink(it.first) }
                }
            }) {
                for ((_, a, b) in lines) {
                    val lit = recordToday(a) && recordToday(b)
                    val c = if (sleeping) Color(200, 195, 255, 13) else if (lit) Color(210, 205, 255, 92) else Color(200, 195, 255, 33)
                    drawLine(c, Offset(a.x * sx * density, a.y * sy * density), Offset(b.x * sx * density, b.y * sy * density), 1.dp.toPx())
                }
            }
            // each line also has a node at its middle for the screen reader ("Bağ: Sabah rengi ve gece")
            for ((k, a, b) in lines) Box(
                Modifier.offset(((a.x + b.x) / 2 * sx - LINK_TAP_DP).dp, ((a.y + b.y) / 2 * sy - LINK_TAP_DP).dp).size((2 * LINK_TAP_DP).dp)
                    .semantics { contentDescription = "Bağ: ${k.title}"; role = Role.Button; onClick { feedback.moment("open"); onLink(k); true } }
                    .pointerInput(k) { detectTapGestures { feedback.moment("open"); onLink(k) } },
            )
            for (s0 in stars) {
                val blockedBy = blocker(s0)
                val s = if (blockedBy != null) s0.copy(value = "${fieldAblative(blockedBy)} sonra") else s0
                StarView(
                    s, sx, sy,
                    dimmed = blockedBy != null,
                    onTap = { feedback.moment("open"); onOpenTracker(s.card.tracker) },
                    onHold = hold@{
                        if (blockedBy != null) {
                            feedback.moment("reject"); whisper = "$blockedBy sürerken ${s.card.tracker.name.lowercase()} kaydedilmez"; return@hold
                        }
                        when (val c = s.card) {
                            // the watch's fields are collected, not entered: a hold opens their page
                            is HealthCard -> { feedback.moment("open"); onOpenTracker(c.tracker) }
                            // water adds the first quick amount; weight opens "Tartıldım"
                            is InstantCard -> if (c.tracker.builtinKey == BuiltinKey.WATER) scope.launch {
                                val ml = WATER_AMOUNTS.first()
                                repo.addWater(LocalDateTime.now().withSecond(0).withNano(0), ml); feedback.moment("save")
                                whisper = "Su · ${Tr.number(ml, 0)} ml"
                            } else { feedback.moment("open"); onDayEntry(c.tracker) }
                            is SessionCard -> scope.launch {
                                toggleSession(c, vm, repo, feedback, { state.cards }, onMealEntry)?.let { whisper = it }
                            }
                            is SleepCard -> if (c.openSince == null) { feedback.moment("start"); vm.goToBed(c.tracker.id) } else { feedback.moment("end"); vm.wakeUp(c.tracker.id) }
                            is MoodCard -> { feedback.moment("open"); onMoodEntry(c.tracker) }
                            is GenericCard -> when (c.tracker.type) {
                                // Sayı adds one, Evet/Hayır marks today or clears it (design README "Dokunuş kuralı")
                                TrackerType.NUMBER -> scope.launch {
                                    val v = (c.today?.value ?: 0.0) + 1.0
                                    repo.setValue(c.tracker.id, state.today, v, c.today?.text.orEmpty(), c.today?.note.orEmpty())
                                    feedback.moment("save"); whisper = "${c.tracker.name} · ${Tr.number(v, c.tracker.decimals)}"
                                }
                                TrackerType.BOOLEAN -> scope.launch {
                                    val done = (c.today?.value ?: 0.0) >= 1.0
                                    if (done) repo.clearValue(c.tracker.id, state.today) else repo.setValue(c.tracker.id, state.today, 1.0)
                                    feedback.moment("save"); whisper = "${c.tracker.name} · bugün " + if (done) "yapılmadı" else "yapıldı"
                                }
                                else -> { feedback.moment("open"); onDayEntry(c.tracker) }
                            }
                            else -> { feedback.moment("open"); onDayEntry(s.card.tracker) }
                        }
                    },
                )
            }
        }
        // header: brand, date, settings
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("İz", style = style("brand"))
                Text(Tr.dateWithWeekday(state.today), style = style("rowMeta", IzColor.textDim))
                // the status (README "Durum"): a small light and its name under the date
                Row(
                    Modifier.padding(top = 6.dp).heightIn(min = 44.dp)
                        .clickable { feedback.moment("open"); onStatus() }
                        .semantics(mergeDescendants = true) { contentDescription = "Durum" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(Modifier.size(10.dp)) { drawCircle(IzColor.text.copy(alpha = 0.8f), 3.dp.toPx()) }
                    Spacer(Modifier.width(6.dp))
                    Text("Durum", style = style("rowMeta", IzColor.text))
                }
            }
            IconTap(onClick = { feedback.moment("open"); onSettings() }, description = "Ayarlar") {
                Icon(Icons.Filled.Settings, contentDescription = null, tint = IzColor.textDim)
            }
        }
        Whisper(whisper, onDismiss = { whisper = null })
    }
}

@Composable
internal fun StarView(s: SkyStar, sx: Float, sy: Float, dimmed: Boolean, onTap: () -> Unit, onHold: () -> Unit) {
    val feedback = LocalFeedback.current
    val motion = LocalMotion.current
    val holdMs = IzMotion.durations.getValue("holdToAct").getValue("ms")
    var gather by remember { mutableFloatStateOf(0f) }
    // the gesture loop outlives recompositions: it reads the latest actions, whose cards hold today's value
    val tap by rememberUpdatedState(onTap)
    val hold0 by rememberUpdatedState(onHold)
    val spin = rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(IzMotion.durations.getValue("runningSpikes").getValue("ms"), easing = LinearEasing), RepeatMode.Restart), label = "angle")
    val touch = D.touch("star")
    val cx = s.x * sx
    val cy = s.y * sy
    val name = s.style.name
    val actionLabel = when (s.card) {
        is SleepCard -> if (s.running) "Uyku, bitir" else "Uyku, başlat"
        is MoodCard -> "Ruh hali, ölçüm gir"
        is SessionCard -> if (s.running) "$name, bitir" else "$name, başlat"
        is InstantCard -> if (s.card.tracker.builtinKey == BuiltinKey.WATER) "$name, ekle" else "$name, tartıldım"
        else -> "$name, bugünü gir"
    }
    Box(
        Modifier.offset((cx - touch.value / 2).dp, (cy - touch.value / 2).dp).size(touch)
            .testTag("star-${s.style.key}")
            .semantics {
                role = Role.Button
                contentDescription = "$name, ${s.value}"
                onClick(label = "$name sayfasını aç") { onTap(); true }
                customActions = listOf(CustomAccessibilityAction(actionLabel) { onHold(); true })
            }
            .pointerInput(s.card.tracker.id, s.running) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val hold = HoldToAct(holdMs.toLong())
                    hold.press(down.uptimeMillis)
                    feedback.moment("tick")
                    var acted = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.first()
                        gather = hold.progress(ch.uptimeMillis)
                        if (!acted && hold.tick(ch.uptimeMillis)) { acted = true; feedback.moment("charge"); hold0() }
                        if (!ch.pressed) { hold.release(ch.uptimeMillis); break }
                    }
                    gather = 0f
                    if (!acted) tap()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // a still finger produces no pointer events: drive the hold by time as well
        LaunchedEffect(gather > 0f) {
            if (gather > 0f && !motion.reduced) while (gather in 0.001f..0.999f) delay(16)
        }
        Canvas(Modifier.fillMaxSize()) {
            val scale = (if (s.running) 1.5f else 1f) * (1f + 0.35f * gather)
            val c = Offset(size.width / 2, size.height / 2)
            if (s.running) rotate(angle, c) {
                val len = 92.dp.toPx() / 2
                for (k in 0 until 4) rotate(k * 45f, c) {
                    val l = if (k % 2 == 0) len else len * 0.45f
                    drawLine(s.style.color.copy(alpha = 0.5f), Offset(c.x - l, c.y), Offset(c.x + l, c.y), 1.2.dp.toPx())
                }
            }
            if (s.style.key == "mood" && s.moodDots?.all { it == null } == true) {
                drawCircle(s.style.color, s.style.coreDp.dp.toPx() / 2, c, style = Stroke(1.4.dp.toPx()))
            } else {
                val color = s.moodDots?.lastOrNull { it != null } ?: s.style.color
                drawStar(c, s.style.coreDp, color, s.style.glow, scale, if (dimmed) 0.22f else 1f)
            }
        }
    }
    // label 56 below the centre (passive 50)
    Column(
        Modifier.offset((cx - 80).dp, (cy + 56 - 12).dp).width(160.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = style("starName"), textAlign = TextAlign.Center, maxLines = 1)
        Text(s.value, style = style("starName", if (s.running) s.style.color else IzColor.textDim).copy(fontSize = STAR_VALUE_SP.sp), textAlign = TextAlign.Center, maxLines = 2)
        if (s.moodDots != null) Row(Modifier.padding(top = 6.dp)) {
            for ((i, d) in s.moodDots.withIndex()) {
                if (i > 0) Spacer(Modifier.width(5.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(d ?: Color.Transparent)) {
                    if (d == null) Canvas(Modifier.fillMaxSize()) { drawCircle(Color(236, 235, 245, 77), size.minDimension / 2 - 0.5f, style = Stroke(1.dp.toPx())) }
                }
            }
        }
    }
}

private val STAR_VALUE_SP: Float = IzType.all.getValue("starValue").sizeSp

/** A tap within this many dp of a link line (an 18 dp invisible line) opens its relation screen. */
private const val LINK_TAP_DP = 9

/**
 * A hold on a session field's star: ends the running session or starts one as the exclusivity rules allow
 * (tracking.md section 2). Returns the whisper to show, or null to leave the current one.
 */
private suspend fun toggleSession(
    c: SessionCard,
    vm: HomeViewModel,
    repo: IzRepository,
    feedback: Feedback,
    cards: () -> List<CardModel>,
    onMealEntry: (trackerId: Long, sessionId: Long) -> Unit,
): String? {
    fun nameOf(key: String) = cards().firstOrNull { exclusivityKey(it.tracker) == key }?.tracker?.name
    if (c.openSince != null) {
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        // the repository deletes an end in the same minute without a word: say so
        val misTap = SessionRules.onEnd(
            SessionState(0, c.openSince.toEpochMinutes(), null, false), now.toEpochMinutes(), repo.sessionLimits(c.tracker),
        ) is EndAction.Delete
        vm.endSession(c.tracker.id)
        feedback.moment("end")
        // a meal that ended asks what was eaten (end_meal)
        if (!misTap && c.tracker.builtinKey == BuiltinKey.MEAL) {
            repo.getSleeps(c.tracker.id).filter { it.wakeAt != null }.maxByOrNull { it.sortKey }?.let { onMealEntry(c.tracker.id, it.id) }
        }
        return if (misTap) "Aynı dakika içinde bitti: yanlış dokunuş sayıldı, kaydedilmedi" else "${c.tracker.name} · ${Tr.duration(Duration.between(c.openSince, now).toMinutes())}"
    }
    return when (val d = vm.startSession(c.tracker.id)) {
        is StartDecision.Reject -> {
            feedback.moment("reject")
            "${nameOf(d.blocker) ?: "Başka bir oturum"} sürerken ${c.tracker.name.lowercase()} kaydedilmez"
        }
        is StartDecision.Allow -> {
            feedback.moment("start")
            if (d.close.isNotEmpty()) d.close.mapNotNull { nameOf(it) }.joinToString(", ") + " bitti" else null
        }
        StartDecision.Restart -> { feedback.moment("start"); null }
    }
}
