package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.DateTimeField
import io.github.kaptanlimonata.iz.ui.design.DayHeader
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.grouped
import io.github.kaptanlimonata.iz.ui.design.style
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** The quick water amounts (design: 200, 330, 500 ml); a hold on the star adds the first. */
internal val WATER_AMOUNTS = listOf(200.0, 330.0, 500.0)

private fun instantColor(t: Tracker): Color = IzFields.all[t.builtinKey ?: ""]?.color ?: Color(t.color.toInt())

/** "2.390 ml" or "72,4 kg": an instant value with its field's unit. */
internal fun instantText(t: Tracker, v: Double): String = when (t.builtinKey) {
    BuiltinKey.WATER -> "${grouped(v)} ml"
    BuiltinKey.WEIGHT -> "${Tr.number(v, 1)} kg"
    else -> Tr.number(v, t.decimals) + if (t.unit.isNotBlank()) " ${t.unit}" else ""
}

/**
 * Su and Kilo (field_water, field_weight; tracking.md section 1 "İçilen su", "Profil ve kilo"): today's water or the
 * last weight, quick amounts or "Tartıldım", manual entry, records, the last days.
 */
@Composable
fun InstantPage(trackerId: Long, onBack: () -> Unit, onRecords: () -> Unit, openEntry: Boolean = false) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    val entries by repo.observeInstants(trackerId).collectAsState(initial = emptyList())
    val t = tracker ?: return
    val water = t.builtinKey == BuiltinKey.WATER
    val color = instantColor(t)
    val today = LocalDate.now()
    fun day(e: InstantEntry) = e.at.toLocalDateTimeFromMinutes().toLocalDate()
    val todays = entries.filter { day(it) == today }
    val last = entries.maxByOrNull { it.at }
    var sheet by remember { mutableStateOf(openEntry) }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(
        title = t.name, onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onRecords() }, description = "Kayıtlar") { Icon(Icons.AutoMirrored.Filled.List, null, tint = IzColor.textDim) } },
        overlay = {
            InstantSheet(t, null, sheet, onClose = { sheet = false }, onMessage = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            if (water) Hero(color, color.copy(alpha = 0.4f), 9f, instantText(t, todays.sumOf { it.value ?: 0.0 }), "Bugün · ${todays.size} kez")
            else Hero(color, color.copy(alpha = 0.4f), 9f, last?.value?.let { instantText(t, it) } ?: "henüz yok", last?.let { "Son ölçüm · ${dayTitle(day(it))}" })
            if (water) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    for (ml in WATER_AMOUNTS) Pill("${Tr.number(ml, 0)} ml", onClick = {
                        scope.launch { repo.addWater(LocalDateTime.now().withSecond(0).withNano(0), ml); feedback.moment("save"); whisper = "Su · ${Tr.number(ml, 0)} ml" }
                    })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                if (!water) Pill("Tartıldım", main = true, color = color, onClick = { feedback.moment("open"); sheet = true })
                Pill("Elle ekle", onClick = { feedback.moment("open"); sheet = true })
                Pill("Kayıtlar", onClick = { feedback.moment("open"); onRecords() })
            }
            SectionTitle(if (water) "Günler" else "Ölçümler")
            IzCard {
                if (water) DayDots((13 downTo 0).map { k -> entries.filter { day(it) == today.minusDays(k.toLong()) }.sumOf { it.value ?: 0.0 }.toLong() }, color, unit = "ml")
                else {
                    val last14 = entries.sortedBy { it.at }.takeLast(14).mapNotNull { it.value }
                    DayDots(last14.map { (it * 10).toLong() }, color, topLabel = last14.maxOrNull()?.let { "${instantText(t, it)} en yüksek" } ?: "henüz ölçüm yok")
                }
            }
            Text(if (water) "Yıldıza basılı tutmak ${Tr.number(WATER_AMOUNTS.first(), 0)} ml ekler." else "Kilo ölçümle girilir; boy ve doğum tarihi Ayarlar › Benim bilgilerim'dedir.",
                style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** Water's amount (chips) or weight (−1 − + +1), its time; Save adds or changes; Delete with an existing entry. */
@Composable
fun BoxScope.InstantSheet(t: Tracker, initial: InstantEntry?, visible: Boolean, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val water = t.builtinKey == BuiltinKey.WATER
    val entries by repo.observeInstants(t.id).collectAsState(initial = emptyList())
    var value by remember(visible, initial) { mutableDoubleStateOf(initial?.value ?: if (water) WATER_AMOUNTS.first() else 70.0) }
    LaunchedEffect(visible, initial) { if (visible && initial == null && !water) entries.maxByOrNull { it.at }?.value?.let { value = it } }
    var at by remember(visible, initial) { mutableStateOf(initial?.at?.toLocalDateTimeFromMinutes() ?: LocalDateTime.now().withSecond(0).withNano(0)) }
    var open by remember(visible) { mutableStateOf(false) }
    val days = remember { (0 until 60).map { LocalDate.now().minusDays(59L - it) } }
    IzSheet(visible, onDismiss = onClose, title = when { initial != null -> "Kaydı düzenle"; water -> "Elle ekle"; else -> "Tartıldım" }) {
        Text(t.name, style = style("rowMeta", IzColor.textDim))
        Text(if (water) "Miktar" else "Kilo (kg)", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        if (water) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (ml in WATER_AMOUNTS) Pill("${Tr.number(ml, 0)} ml", main = ml == value, onClick = { value = ml })
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            fun step(d: Double) { feedback.moment("tick"); value = Math.round((value + d).coerceIn(20.0, 300.0) * 10) / 10.0 }
            IconTap(onClick = { step(-1.0) }, description = "Kilo, bir azalt") { Text("−1", style = style("rowTitle")) }
            IconTap(onClick = { step(-0.1) }, description = "Kilo, azalt") { Text("−", style = style("heroValue")) }
            Text(Tr.number(value, 1), style = style("heroValue"))
            IconTap(onClick = { step(0.1) }, description = "Kilo, artır") { Text("+", style = style("heroValue")) }
            IconTap(onClick = { step(1.0) }, description = "Kilo, bir artır") { Text("+1", style = style("rowTitle")) }
        }
        DateTimeField("Saat", at, { at = it }, days, open) { open = !open }
        Spacer(Modifier.height(16.dp))
        WideButton("Kaydet", color = instantColor(t), onClick = {
            scope.launch {
                val ok = when {
                    initial != null -> repo.updateInstant(initial.id, at, value) != null
                    water -> repo.addWater(at, value) != null
                    else -> repo.addWeight(at, value) != null
                }
                if (ok) { feedback.moment("save"); onMessage(if (initial == null) "Kayıt eklendi" else "Kayıt güncellendi"); onClose() }
                else { feedback.moment("reject"); onMessage("Değer aralık dışında") }
            }
        })
        if (initial != null) {
            Spacer(Modifier.height(8.dp))
            WideButton("Sil", kind = ButtonKind.Danger, onClick = { scope.launch { repo.deleteInstant(initial.id); feedback.moment("delete"); onMessage("Kayıt silindi"); onClose() } })
        }
    }
}

/** Water's or weight's records, newest first under day headers; a row opens its editor. */
@Composable
fun InstantRecordsPage(trackerId: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    // null until the records first arrive, so a page that has records never draws its empty state
    val loaded by repo.observeInstants(trackerId).collectAsState(initial = null)
    val t = tracker ?: return
    val entries = loaded ?: return
    val color = instantColor(t)
    var editing by remember { mutableStateOf<InstantEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(
        title = "${t.name} kayıtları", subtitle = "${entries.size} kayıt", onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); adding = true }, description = "Elle ekle") { Icon(Icons.Filled.Add, null, tint = IzColor.text) } },
        overlay = {
            InstantSheet(t, editing, editing != null || adding, onClose = { editing = null; adding = false }, onMessage = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        val groups = entries.sortedByDescending { it.at }.groupBy { it.at.toLocalDateTimeFromMinutes().toLocalDate() }
        if (groups.isEmpty()) Text("Henüz kayıt yok.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 16.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            for ((d, list) in groups) {
                item(key = "d$d") { DayHeader(dayTitle(d)) }
                items(list, key = { it.id }) { e ->
                    RecordRow(title = Tr.time(e.at.toLocalDateTimeFromMinutes()), meta = e.note.ifBlank { null }, trailing = e.value?.let { instantText(t, it) },
                        marker = { StarMarker(color, color.copy(alpha = 0.4f)) }, onClick = { feedback.moment("open"); editing = e }, claude = e.addedBy != "user")
                }
            }
        }
    }
}
