package io.github.kaptanlimonata.iz.ui.status

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.status.StatusService
import io.github.kaptanlimonata.iz.domain.Level
import io.github.kaptanlimonata.iz.domain.StatusResult
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzDurum
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** The reasons that wait for a permission (status.md section 6): their row leads to Settings › İzinler. */
internal val PERMISSION_REASONS = setOf("no_data:usage_access", "no_data:notification_access", "no_data:health_connect")

/**
 * A state's light (components.md "Durum ışığı"): colour, opacity 0,4 + 0,6 × brightness and a glow of 6 + 22 ×
 * brightness; "öğreniyor" a dashed ring, "veri yok" a faint solid ring.
 */
@Composable
fun StatusLight(level: Level, size: Dp, modifier: Modifier = Modifier, box: Dp = size * 3) {
    val st = IzDurum.all[level.label]
    Canvas(modifier.size(box).semantics { contentDescription = level.label }) {
        val c = center
        val r = size.toPx() / 2
        when {
            level == Level.LEARNING -> drawCircle(IzColor.textDim, r, c, style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))))
            level == Level.NO_DATA || st == null -> drawCircle(IzColor.textFaint, r, c, style = Stroke(1.4.dp.toPx()))
            else -> {
                val glow = (6f + 22f * st.brightness).dp.toPx() * (size.value / 18f)
                drawCircle(Brush.radialGradient(listOf(st.color.copy(alpha = 0.2f + 0.45f * st.brightness), Color.Transparent), c, r + glow), r + glow, c)
                drawCircle(st.color.copy(alpha = st.alpha), r, c)
            }
        }
    }
}

/** The days the page's day row shows, today included. */
private const val SHOWN_DAYS = 14

/** The whole page's data: today's status and the overall state of each of the last [SHOWN_DAYS] days (oldest first). */
private data class StatusPageData(val today: StatusResult, val days: List<Pair<LocalDate, Level>>)

/**
 * Durum (status; architecture/status.md): the five dimensions as lights over the overall state and its
 * sentence, each dimension's state, direction and sentence, the days' overall states, the key of the states. The
 * computation's numbers never show; a reason that waits for a permission leads to it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusPage(onBack: () -> Unit, onPermissions: () -> Unit) {
    val context = LocalContext.current
    val repo = context.appContainer.repository
    val feedback = LocalFeedback.current
    val service = remember { StatusService.fromAssets(context, repo) }
    val today = remember { LocalDate.now() }
    // computed off the main thread (about 0,4 s a year of data); the page shows its frame meanwhile
    val data by produceState<StatusPageData?>(null) {
        value = withContext(Dispatchers.Default) {
            val t = service.status(today)
            StatusPageData(t, (SHOWN_DAYS - 1 downTo 0).map { k -> today.minusDays(k.toLong()).let { d -> d to (if (k == 0) t.level else service.status(d).level) } })
        }
    }
    Page(title = "Durum", subtitle = "Bugünün hâli · ${Tr.dayMonth(today)}", onBack = onBack) {
        val d = data
        if (d == null) {
            Text("Hesaplanıyor…", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 16.dp))
            return@Page
        }
        val s = d.today
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            // the dimensions as a small constellation, the overall state below
            IzCard {
                BoxWithConstraints(Modifier.fillMaxWidth().height(120.dp)) {
                    val w = maxWidth
                    val ys = listOf(40, 70, 60, 30, 20)
                    s.dimensions.forEachIndexed { i, dim ->
                        Column(
                            Modifier.offset(x = w * (0.04f + i * 0.19f), y = ys[i % ys.size].dp - 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            StatusLight(dim.level, 14.dp)
                            Text(dim.dimension.title, style = style("rowMeta", IzColor.textDim).copy(fontSize = 11.sp), textAlign = TextAlign.Center)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    StatusLight(s.level, 12.dp)
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text("Genel durum: ${s.level.label}", style = style("rowTitle"))
                        Text(service.sentence(s.reasonKey, s.amount, s.window), style = style("rowMeta", IzColor.textDim).copy(fontSize = 13.sp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            for (dim in s.dimensions) {
                val toPermission = dim.reasonKey in PERMISSION_REASONS
                val rowMod = if (toPermission) Modifier.semantics { contentDescription = "${dim.dimension.title}, izni aç" } else Modifier
                Row(
                    rowMod.fillMaxWidth().padding(vertical = 10.dp)
                        .then(if (toPermission) Modifier.clickable { feedback.moment("open"); onPermissions() } else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusLight(dim.level, 18.dp)
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(dim.dimension.title, style = style("dimensionName"))
                            Spacer(Modifier.width(8.dp))
                            Text(dim.level.label + (dim.arrow?.let { " $it" } ?: ""), style = style("rowMeta", IzColor.accent).copy(fontSize = 12.sp))
                        }
                        Text(service.sentence(dim.reasonKey, dim.amount, dim.window), style = style("rowMeta", IzColor.textDim).copy(fontSize = 13.sp))
                        if (toPermission) Text("İzni aç ›", style = style("rowMeta", IzColor.accent).copy(fontSize = 12.sp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Günlere göre genel durum", Modifier.weight(1f))
                Text("${Tr.dayMonthShort(d.days.first().first)} – ${Tr.dayMonthShort(d.days.last().first)}", style = style("rowMeta", IzColor.textFaint))
            }
            IzCard {
                // the days share the row equally; the glow fits a smaller box here
                Row(Modifier.fillMaxWidth()) {
                    for ((day, level) in d.days) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        StatusLight(level, 11.dp, Modifier.semantics { contentDescription = "${Tr.dayMonth(day)}: ${level.label}" }, box = 22.dp)
                    }
                }
            }
            SectionTitle("Hâller", Modifier.padding(top = 16.dp))
            IzCard {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (l in Level.entries) Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusLight(l, 12.dp)
                        Text(l.label, style = style("rowMeta", IzColor.textDim))
                    }
                }
            }
        }
    }
}
