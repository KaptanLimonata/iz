package io.github.kaptanlimonata.iz.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.domain.Tr
import java.time.LocalDate
import java.time.LocalDateTime

/** A wheel of [items] (150 dp high, 40 dp rows, a selection band in the middle; scrolling snaps to a row). */
@Composable
fun Wheel(items: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, label: String) {
    val rowH = 40.dp
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    val feedback = LocalFeedback.current
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > 20) 1 else 0 }
            .collect { i -> if (i in items.indices && i != selected) { feedback.moment("tick"); onSelect(i) } }
    }
    Box(modifier.height(150.dp).semantics { contentDescription = "$label: ${items.getOrNull(selected).orEmpty()}" }) {
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(rowH).clip(D.shape("input")).background(Color(207, 200, 255, 20)).border(1.dp, IzColor.hairline, D.shape("input")))
        LazyColumn(
            state = state, flingBehavior = rememberSnapFlingBehavior(state),
            contentPadding = PaddingValues(vertical = (150.dp - rowH) / 2),
        ) {
            items(items.size) { i ->
                Box(Modifier.fillMaxWidth().height(rowH), contentAlignment = Alignment.Center) {
                    Text(items[i], style = style("rowTitle", if (i == selected) IzColor.text else IzColor.textDim), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** A date-time row ("17 Ara · 01:11", "değiştir") that opens a day / hour / minute wheel below it. */
@Composable
fun DateTimeField(label: String, value: LocalDateTime, onChange: (LocalDateTime) -> Unit, days: List<LocalDate>, open: Boolean, dateOnly: Boolean = false, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(bottom = 6.dp, top = 10.dp))
        val shape = D.shape("timeChip")
        Row(
            Modifier.fillMaxWidth().heightIn(min = D.touch("timeChip")).clip(shape)
                .border(1.dp, if (open) IzColor.accent.copy(alpha = 0.6f) else IzColor.hairline, shape)
                .clickable(role = Role.Button, onClickLabel = "$label değiştir") { onToggle() }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (dateOnly) Tr.dayMonth(value.toLocalDate()) else "${Tr.dayMonthShort(value.toLocalDate())} · ${Tr.time(value)}", style = style("input"), modifier = Modifier.weight(1f))
            Text("değiştir", style = style("rowMeta", IzColor.textDim))
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                val dayIdx = days.indexOf(value.toLocalDate()).coerceAtLeast(0)
                Wheel(days.map { Tr.dayMonthShort(it) }, dayIdx, { onChange(value.with(days[it])) }, Modifier.weight(1.3f), "$label günü")
                if (!dateOnly) {
                    Wheel((0..23).map { "%02d".format(it) }, value.hour, { onChange(value.withHour(it)) }, Modifier.weight(1f), "$label saati")
                    Wheel((0..59).map { "%02d".format(it) }, value.minute, { onChange(value.withMinute(it)) }, Modifier.weight(1f), "$label dakikası")
                }
            }
        }
    }
}

/** A single-line note input ("istersen"). */
@Composable
fun NoteField(value: String, onChange: (String) -> Unit, label: String = "Not", placeholder: String = "istersen", multiline: Boolean = false, maxChars: Int? = null) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(bottom = 6.dp, top = 10.dp))
        val shape = D.shape("input")
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).border(1.dp, IzColor.hairline, shape).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = style("input", IzColor.textFaint))
            // a free-text note takes several lines; names, units and options stay on one line
            BasicTextField(
                value, { onChange(if (maxChars != null) it.take(maxChars) else it) },
                singleLine = !multiline, maxLines = if (multiline) 6 else 1, textStyle = style("input"), cursorBrush = SolidColor(IzColor.accent),
                modifier = Modifier.fillMaxWidth().then(if (multiline) Modifier.padding(vertical = 12.dp) else Modifier).semantics { contentDescription = label },
            )
        }
    }
}

/** The range shortcuts above a chart: "14 gün", "30 gün", "Hepsi", "Aralık seç" (components.md "Aralık seçici"). */
@Composable
fun RangeChips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val feedback = LocalFeedback.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((i, o) in options.withIndex()) {
            val shape = D.shape("chip")
            val on = i == selected
            Box(
                Modifier.heightIn(min = D.touch("chip")).clip(shape)
                    .then(if (on) Modifier.background(IzColor.accent) else Modifier.border(1.dp, IzColor.hairline, shape))
                    .clickable(role = Role.Tab) { feedback.moment("tap"); onSelect(i) }
                    .semantics { this.selected = on }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(o, style = style("note", if (on) IzColor.ink else IzColor.textDim).copy(fontSize = 13.5.sp)) }
        }
    }
}

/** Remembers which of several fields has its wheel open. */
@Composable
fun rememberOpenField() = remember { mutableStateOf<String?>(null) }
