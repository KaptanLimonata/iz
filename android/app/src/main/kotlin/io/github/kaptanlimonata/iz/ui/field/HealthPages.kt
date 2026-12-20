package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_USER
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.grouped
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.meal.NumberBox
import io.github.kaptanlimonata.iz.ui.meal.parseNumber
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** A collected field's information line: where İz takes the values from and how a wrong day is corrected. */
@Composable
internal fun SourceNote(text: String) {
    IzCard(Modifier.padding(bottom = 16.dp)) {
        Text(text, style = style("note", IzColor.textDim))
    }
}

/**
 * Adım (field_steps): today's steps, the last 14 days; İz collects them from Health Connect; a wrong day is corrected
 * from "Günlere göre" (the correction is kept beside the source's value and can go back to it).
 */
@Composable
fun StepsPage(onBack: () -> Unit, onDays: () -> Unit, links: @Composable () -> Unit = {}) {
    // a day's steps are truncated for its dot; the other collected kinds round
    PassivePage(
        IzRepository.STEPS_KIND, "İz bunu kendisi toplar: Health Connect (saat ve telefon). Yanlış bir günü \"Günlere göre\"den düzeltebilirsin.",
        onBack, onDays, links, dotValue = { it.toLong() },
    )
}

/** Steps day by day, newest first; a day opens its correction (a value, or back to the source). */
@Composable
fun StepsDaysPage(onBack: () -> Unit) {
    PassiveDaysPage(IzRepository.STEPS_KIND, onBack)
}

/** How a passive kind's days page names, formats and corrects its values (steps, screen minutes, notifications). */
internal class PassiveKind(val kind: String, val title: String, val dayLabel: String, val boxLabel: String, val boxUnit: String, val styleKey: String, val format: (Double) -> String)

internal fun passiveKind(kind: String): PassiveKind = when (kind) {
    IzRepository.STEPS_KIND -> PassiveKind(kind, "Adım günleri", "adımı", "Adım", "adım", "steps") { grouped(it) }
    ScreenTime.SCREEN_ON -> PassiveKind(kind, "Ekran süresi günleri", "ekran süresi", "Ekran süresi", "dk", "screen") { Tr.duration(it) }
    NotificationRule.KIND -> PassiveKind(kind, "Bildirim günleri", "bildirimi", "Bildirim", "bildirim", "notif") { grouped(it) }
    else -> throw IllegalArgumentException("$kind has no days page")
}

/** A passive kind day by day, newest first; a day opens its correction (a value, or back to the source; tracking.md section 1). */
@Composable
fun PassiveDaysPage(kind: String, onBack: () -> Unit) {
    val k = passiveKind(kind)
    val color = IzFields.all.getValue(k.styleKey).color
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var reload by remember { mutableIntStateOf(0) }
    val days by produceState(emptyList<IzRepository.PassiveDay>(), reload) { value = repo.passiveDays(kind, today.minusDays(59), today, ZoneId.systemDefault()).sortedByDescending { it.date } }
    var editing by remember { mutableStateOf<IzRepository.PassiveDay?>(null) }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(title = k.title, subtitle = "${days.size} gün", onBack = onBack, overlay = {
        val d = editing
        var text by remember(d) { mutableStateOf(d?.value?.let { Tr.number(it, 0) }.orEmpty()) }
        IzSheet(d != null, onDismiss = { editing = null }, title = d?.let { "${Tr.dayMonth(it.date)} ${k.dayLabel}" }) {
            val day = d ?: return@IzSheet
            Text("Kaynak: ${day.source?.let(k.format) ?: "yok"}", style = style("rowMeta", IzColor.textDim))
            Spacer(Modifier.height(10.dp))
            NumberBox(text, { text = it }, k.boxLabel, k.boxUnit, Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            WideButton("Kaydet", color = color, onClick = {
                scope.launch {
                    val why = repo.setPassiveOverride(kind, day.date, parseNumber(text), ADDED_BY_USER)
                    if (why != null) { feedback.moment("reject"); whisper = why } else { feedback.moment("save"); whisper = "Düzeltildi"; editing = null; reload++ }
                }
            })
            if (day.addedBy != null) {
                Spacer(Modifier.height(8.dp))
                WideButton("Kaynağa dön", kind = ButtonKind.Ghost, onClick = {
                    scope.launch { repo.revertPassiveOverride(kind, day.date); feedback.moment("back"); editing = null; reload++ }
                })
            }
        }
        Whisper(whisper, onDismiss = { whisper = null })
    }) {
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            items(days, key = { it.date.toEpochDay() }) { d ->
                RecordRow(
                    title = dayTitle(d.date),
                    meta = if (d.addedBy != null) "düzeltildi · kaynak ${d.source?.let(k.format) ?: "yok"}" else null,
                    trailing = d.value?.let(k.format) ?: "yok",
                    marker = { StarMarker(color, color.copy(alpha = 0.4f)) }, onClick = { feedback.moment("open"); editing = d },
                    claude = d.addedBy != null && d.addedBy != ADDED_BY_USER,
                )
            }
        }
    }
}
