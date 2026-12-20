package io.github.kaptanlimonata.iz.ui.design

import androidx.compose.runtime.rememberUpdatedState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

// ------------------------------------------------------------------ sky

private data class Dust(val x: Float, val y: Float, val r: Float, val a: Float)

/** The sky: three-stop gradient, two nebulae and fixed dust (a fixed seed, so the same sky every time). [dim] darkens it for pages. */
@Composable
fun SkyBackground(modifier: Modifier = Modifier, dim: Color? = null) {
    val dust = remember { Random(54).let { r -> List(140) { Dust(r.nextFloat(), r.nextFloat(), 0.4f + r.nextFloat() * 0.9f, 0.15f + r.nextFloat() * 0.55f) } } }
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(IzColor.skyTop, IzColor.skyMid, IzColor.skyBottom)))
        drawCircle(Brush.radialGradient(listOf(IzColor.nebulaViolet, Color.Transparent), center = Offset(size.width * 0.3f, size.height * 0.28f), radius = size.width * 0.75f), radius = size.width * 0.75f, center = Offset(size.width * 0.3f, size.height * 0.28f))
        drawCircle(Brush.radialGradient(listOf(IzColor.nebulaCyan, Color.Transparent), center = Offset(size.width * 0.8f, size.height * 0.7f), radius = size.width * 0.7f), radius = size.width * 0.7f, center = Offset(size.width * 0.8f, size.height * 0.7f))
        for (d in dust) drawCircle(Color.White.copy(alpha = d.a), radius = d.r.dp.toPx() / 2f, center = Offset(d.x * size.width, d.y * size.height))
        if (dim != null) drawRect(dim)
    }
}

/** A star's core and its two glows (components.md "Yıldız": inner 1.4 × s with spread 0.45 × s, outer 5 × s with spread 1.2 × s at 0.16 alpha). */
fun DrawScope.drawStar(center: Offset, coreDp: Float, color: Color, glow: Color, scale: Float = 1f, alpha: Float = 1f) {
    val s = coreDp.dp.toPx() * scale
    val outer = s * 5f / 2f + s * 1.2f
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = IzDims.outerGlowAlpha * alpha), Color.Transparent), center, outer), outer, center)
    val inner = s * 1.4f / 2f + s * 0.45f
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = glow.alpha * alpha), Color.Transparent), center, inner), inner, center)
    drawCircle(color.copy(alpha = alpha), s / 2f, center)
}

// ------------------------------------------------------------------ page

/** A page: dark background with the dimmed sky, a header (back, title, subtitle, up to two actions) and scrolling content. */
@Composable
fun Page(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val feedback = LocalFeedback.current
    Box(Modifier.fillMaxSize().background(IzColor.pageBackground)) {
        SkyBackground(dim = IzColor.pageSkyDim)
        Column(Modifier.fillMaxSize()) {
            val hp = IzDims.spacing.getValue("headerPadding")
            Row(
                Modifier.fillMaxWidth().heightIn(min = 92.dp).padding(top = hp[0].dp, end = hp[1].dp, bottom = hp[2].dp, start = hp[3].dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTap(onClick = { feedback.moment("back"); onBack() }, description = "Geri") {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = IzColor.text)
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(title, style = style("pageTitle"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = style("rowMeta", IzColor.textDim).copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                actions()
            }
            val pp = IzDims.spacing.getValue("pagePadding")
            // page content makes room for the keyboard with the keyboard's animation
            Column(Modifier.fillMaxSize().imePadding().padding(start = pp[1].dp, end = pp[1].dp, top = pp[0].dp), content = content)
        }
        overlay()
    }
}

/** A 44 × 44 icon button. */
@Composable
fun IconTap(onClick: () -> Unit, description: String, content: @Composable () -> Unit) {
    Box(
        Modifier.size(D.touch("iconButton")).clip(CircleShape).clickable(onClickLabel = description, role = Role.Button) { onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ------------------------------------------------------------------ card, stats, section

@Composable
fun IzCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = D.shape("card")
    Column(
        modifier.fillMaxWidth().clip(shape).background(IzColor.panel).border(1.dp, IzColor.hairline, shape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(IzDims.spacing.getValue("cardPadding")[0].dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = style("sectionTitle", IzColor.textDim), modifier = modifier.padding(top = 6.dp, bottom = 10.dp))
}

/** The three-up statistics boxes ("kv"). */
@Composable
fun StatRow(items: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in items) {
            val shape = D.shape("stat")
            Column(Modifier.weight(1f).clip(shape).background(IzColor.panel).border(1.dp, IzColor.hairline, shape).padding(10.dp)) {
                Text(value, style = style("statValue"), maxLines = 2)
                Text(label, style = style("rowMeta", IzColor.textDim).copy(fontSize = 11.5.sp), maxLines = 2)
            }
        }
    }
}

// ------------------------------------------------------------------ sheet

/** A bottom sheet over a scrim (components.md "Alt sayfa"): 8 dp inset, 28 dp corners, handle, slides in (motion.sheet). */
@Composable
fun BoxScope.IzSheet(visible: Boolean, onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val motion = LocalMotion.current
    val ms = motion.ms("sheet")
    // back closes the open sheet, not the page under it (an open keyboard is closed by the system first)
    BackHandler(enabled = visible) { onDismiss() }
    // gesture loops outlive recompositions: they call the latest callback
    val dismiss by rememberUpdatedState(onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(tween(ms / 2)), exit = fadeOut(tween(ms / 2))) {
        Box(Modifier.fillMaxSize().background(IzColor.scrim).pointerInput(Unit) { detectTapGestures { dismiss() } })
    }
    AnimatedVisibility(
        visible, modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(tween(ms, easing = IzEasing.standard)) { it },
        exit = slideOutVertically(tween(ms, easing = IzEasing.standard)) { it },
    ) {
        val shape = D.shape("sheet")
        val sp = IzDims.spacing.getValue("sheetPadding")
        Column(
            // the sheet rides on the keyboard (the insets follow the keyboard's own animation) and its content
            // scrolls, so the focused field stays above the keyboard
            Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(8.dp).fillMaxWidth()
                .clip(shape).background(IzColor.sheetBackground)
                .border(1.dp, Color(220, 215, 255, 36), shape)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(top = sp[0].dp, end = sp[1].dp, bottom = sp[2].dp, start = sp[1].dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(CircleShape).background(IzColor.textFaint))
            Spacer(Modifier.height(12.dp))
            if (title != null) Text(title, style = style("sheetTitle"), modifier = Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}

// ------------------------------------------------------------------ list row

/** A record row (components.md "Liste satırı"): marker, title, meta line, trailing value; [claude] adds the spark. */
@Composable
fun RecordRow(
    title: String,
    meta: String?,
    trailing: String?,
    marker: @Composable () -> Unit,
    onClick: (() -> Unit)?,
    claude: Boolean = false,
    metaAccent: Boolean = false,
    /** A small word after the trailing value ("yatakta" on a sleep row). */
    trailingUnit: String? = null,
) {
    val rp = IzDims.spacing.getValue("rowPadding")
    Row(
        Modifier.fillMaxWidth().heightIn(min = D.touch("row"))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .hairlineBelow()
            .padding(top = rp[0].dp, end = rp[1].dp, bottom = rp[2].dp, start = rp[3].dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { marker() }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = style("rowTitle"), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (claude) { Spacer(Modifier.width(6.dp)); Spark(Modifier.semantics { contentDescription = "Claude ekledi" }) }
            }
            if (!meta.isNullOrBlank()) Text(meta, style = style("rowMeta", if (metaAccent) IzColor.accent else IzColor.textDim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Text(trailing, style = style("rowTitle").copy(fontFamily = IzFonts.display, fontWeight = FontWeight.SemiBold), maxLines = 1)
        if (trailing != null && trailingUnit != null) Text(" $trailingUnit", style = style("rowMeta", IzColor.textDim).copy(fontSize = 11.sp), maxLines = 1)
    }
}

@Composable
fun DayHeader(text: String) {
    Text(text, style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

/** The 8 dp star marker of a row; a half (open) session is a dashed empty ring. */
@Composable
fun StarMarker(color: Color, glow: Color, open: Boolean = false) {
    Canvas(Modifier.size(18.dp)) {
        if (open) drawCircle(color, 4.dp.toPx(), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))))
        else drawStar(center, 8f, color, glow)
    }
}

// ------------------------------------------------------------------ spark (Claude)

/** Claude's spark: a 10 × 10 four-pointed star in the Claude colour (components.md "Kıvılcım"). */
@Composable
fun Spark(modifier: Modifier = Modifier, size: Dp = 10.dp, color: Color = IzColor.claude) {
    Canvas(modifier.size(size)) {
        val k = this.size.width / 10f
        val p = Path().apply {
            moveTo(5 * k, 0f)
            cubicTo(5.5f * k, 3.3f * k, 6.7f * k, 4.5f * k, 10 * k, 5 * k)
            cubicTo(6.7f * k, 5.5f * k, 5.5f * k, 6.7f * k, 5 * k, 10 * k)
            cubicTo(4.5f * k, 6.7f * k, 3.3f * k, 5.5f * k, 0f, 5 * k)
            cubicTo(3.3f * k, 4.5f * k, 4.5f * k, 3.3f * k, 5 * k, 0f)
            close()
        }
        drawPath(p, color)
    }
}

// ------------------------------------------------------------------ buttons

enum class ButtonKind { Main, Ghost, Danger }

/** The wide action button (48 dp, corner 18): main in the field colour with its glow, ghost with a hairline, danger in red. */
@Composable
fun WideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.Main, color: Color = IzColor.accent, enabled: Boolean = true) {
    val shape = D.shape("action")
    val feedback = LocalFeedback.current
    Box(
        modifier.heightIn(min = D.touch("action")).fillMaxWidth()
            .then(if (kind == ButtonKind.Main) Modifier.drawBehind { drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)), size.maxDimension * 0.6f) } else Modifier)
            .clip(shape)
            .then(
                when (kind) {
                    ButtonKind.Main -> Modifier.background(if (enabled) color else color.copy(alpha = 0.4f))
                    ButtonKind.Ghost -> Modifier.border(1.dp, Color(220, 215, 255, 51), shape)
                    ButtonKind.Danger -> Modifier.border(1.dp, Color(255, 160, 170, 77), shape)
                },
            )
            .clickable(enabled = enabled, role = Role.Button) { feedback.moment("tap"); onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = style("actionButton", when (kind) { ButtonKind.Main -> IzColor.ink; ButtonKind.Ghost -> IzColor.text; ButtonKind.Danger -> IzColor.danger }))
    }
}

/** The action pill (44 dp): the main one in the field colour, the others raised with a hairline. */
@Composable
fun Pill(text: String, onClick: () -> Unit, main: Boolean = false, color: Color = IzColor.accent, modifier: Modifier = Modifier) {
    val shape = D.shape("pill")
    val feedback = LocalFeedback.current
    Box(
        modifier.heightIn(min = D.touch("pill")).clip(shape)
            .then(if (main) Modifier.background(color) else Modifier.background(IzColor.panelRaised).border(1.dp, IzColor.hairline, shape))
            .clickable(role = Role.Button) { feedback.moment("tap"); onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = style("pill", if (main) IzColor.ink else IzColor.text)) }
}

/**
 * Press and hold to confirm (components.md): the danger button fills from left to right over [holdMs], ticks every
 * 350 ms; released early nothing happens; when full, [onConfirm] with the delete sound and vibration.
 */
@Composable
fun HoldConfirmButton(text: String, onConfirm: () -> Unit, modifier: Modifier = Modifier, holdMs: Int = IzMotion.durations.getValue("holdConfirm").getValue("ms0")) {
    val feedback = LocalFeedback.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = D.shape("action")
    // the press loop outlives recompositions: it confirms the latest action, not the first composition's
    val confirm by rememberUpdatedState(onConfirm)
    Box(
        modifier.heightIn(min = D.touch("action")).fillMaxWidth().clip(shape).border(1.dp, Color(255, 160, 170, 77), shape)
            .semantics { role = Role.Button; contentDescription = "$text (basılı tut)"; stateDescription = "basılı tutarak onaylanır" }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    var done = false
                    val run = scope.launch {
                        val ticks = launch { while (true) { feedback.moment("tick"); delay(350) } }
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        ticks.cancel()
                        done = true
                        feedback.moment("delete")
                        confirm()
                    }
                    tryAwaitRelease()
                    if (!done) { run.cancel(); scope.launch { progress.snapTo(0f) } }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().drawBehind { drawRect(Color(255, 160, 170, 64), size = size.copy(width = size.width * progress.value)) })
        Text(text, style = style("actionButton", IzColor.danger))
    }
}

/** On/off switch (46 × 26, knob 20; motion.switch). */
@Composable
fun IzSwitch(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    val feedback = LocalFeedback.current
    val x by animateFloatAsState(if (checked) 1f else 0f, tween(LocalMotion.current.ms("switch"), easing = IzEasing.standard), label = "switch")
    Box(
        Modifier.size(46.dp, 26.dp).clip(CircleShape)
            .background(if (checked) Color(207, 200, 255, 77) else IzColor.panelRaised)
            .border(1.dp, IzColor.hairline, CircleShape)
            .clickable(role = Role.Switch, onClickLabel = label) { feedback.moment("tap"); onChange(!checked) }
            .semantics { stateDescription = if (checked) "açık" else "kapalı"; contentDescription = label },
    ) {
        Box(Modifier.padding(3.dp).padding(start = (20 * x).dp).size(20.dp).clip(CircleShape).background(if (checked) Color.White else IzColor.textFaint))
    }
}

// ------------------------------------------------------------------ whisper

/** The short notice at the bottom (components.md "Fısıltı"), with an optional "geri al". */
@Composable
fun BoxScope.Whisper(text: String?, onDismiss: () -> Unit, actionLabel: String? = null, onAction: (() -> Unit)? = null, visibleMs: Long = 3_200) {
    LaunchedEffect(text) { if (text != null) { delay(visibleMs); onDismiss() } }
    AnimatedVisibility(text != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(250)) + slideInVertically(tween(300)) { it / 2 }, exit = fadeOut(tween(250))) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 54.dp).navigationBarsPadding().clip(RoundedCornerShape(20.dp)).background(Color(0xFF15122A))
                .padding(horizontal = 16.dp, vertical = 10.dp).widthIn(max = 380.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text.orEmpty(), style = style("note").copy(fontSize = 13.sp), modifier = Modifier.weight(1f, fill = false))
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(12.dp))
                Box(Modifier.heightIn(min = 40.dp).clickable { onAction() }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Text(actionLabel, style = style("note", IzColor.accent).copy(fontSize = 13.sp))
                }
            }
        }
    }
}

/** The 1 dp hairline under a list or settings row. */
private fun Modifier.hairlineBelow(): Modifier =
    drawBehind { drawLine(IzColor.hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx()) }

/** A settings-style row with a label, an optional value and a trailing slot. */
@Composable
fun SettingRow(label: String, value: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = D.touch("row"))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .hairlineBelow()
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = style("rowTitle"))
            if (value != null) Text(value, style = style("rowMeta", IzColor.textDim))
        }
        trailing()
    }
}

/** Padding for page content that scrolls under the navigation bar. */
val PageBottom = PaddingValues(bottom = 40.dp)
