package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import java.time.LocalDate
import java.time.ZoneId

/**
 * Ekran süresi (field_screen) and Bildirim (field_notif): today's collected value, the last 14 days, "Günlere göre" for
 * a day's correction. The values are the collector's `passive_samples` through [IzRepository.passiveDays] (corrections
 * applied, a day without coverage is "yok"); nothing here writes the day entries of a field.
 */
@Composable
fun ScreenPage(onBack: () -> Unit, onDays: () -> Unit, links: @Composable () -> Unit = {}) {
    PassivePage(ScreenTime.SCREEN_ON, "İz bunu kendisi toplar: Telefonun kullanım verisi. Yanlış bir günü \"Günlere göre\"den düzeltebilirsin.", onBack, onDays, links)
}

@Composable
fun NotificationsPage(onBack: () -> Unit, onDays: () -> Unit, links: @Composable () -> Unit = {}) {
    PassivePage(NotificationRule.KIND, "İz bunu kendisi toplar: Bildirim erişimi; yalnız sayı, metin saklanmaz. Yanlış bir günü \"Günlere göre\"den düzeltebilirsin.", onBack, onDays, links)
}

/**
 * The page of a collected field ([kind]: steps, screen minutes or notifications) with its source [note]; [dotValue]
 * turns a day's value into its dot on the 14-day line.
 */
@Composable
internal fun PassivePage(
    kind: String, note: String, onBack: () -> Unit, onDays: () -> Unit, links: @Composable () -> Unit,
    dotValue: (Double) -> Long = { Math.round(it) },
) {
    val k = passiveKind(kind)
    val style = IzFields.all.getValue(k.styleKey)
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val today = LocalDate.now()
    var reload by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { reload++; onPauseOrDispose { } }
    val zone = ZoneId.systemDefault()
    val days by produceState(emptyList<IzRepository.PassiveDay>(), reload) { value = repo.passiveDays(kind, today.minusDays(13), today, zone) }
    // the screen's hero line also says how many times it was unlocked today (design field_screen)
    val unlocks by produceState<Double?>(null, reload) { value = if (kind == ScreenTime.SCREEN_ON) repo.passiveDays(ScreenTime.UNLOCK, today, today, zone).single().value else null }
    val byDay = days.associateBy { it.date }
    Page(title = style.name, subtitle = "Kendiliğinden", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Hero(style.color, style.color.copy(alpha = 0.4f), 9f, byDay[today]?.value?.let(k.format) ?: "bugün yok", unlocks?.let { "Bugün · ${Math.round(it)} kez açıldı" } ?: "Bugün")
            Pill("Günlere göre", onClick = { feedback.moment("open"); onDays() }, modifier = Modifier.padding(bottom = 16.dp))
            SourceNote(note)
            SectionTitle("Günler")
            val values = (13 downTo 0).map { dotValue(byDay[today.minusDays(it.toLong())]?.value ?: 0.0) }
            IzCard { DayDots(values, style.color, unit = if (kind == ScreenTime.SCREEN_ON) "" else k.boxUnit) }
            links()
        }
    }
}
