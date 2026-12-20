package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.Aggregation
import io.github.kaptanlimonata.iz.domain.Palette
import io.github.kaptanlimonata.iz.domain.TrackerIcon
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.packList
import io.github.kaptanlimonata.iz.domain.unpackList
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.NoteField
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.RangeChips
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.style
import kotlinx.coroutines.launch

private val ownTypes = listOf(TrackerType.NUMBER to "Sayı", TrackerType.DURATION to "Süre", TrackerType.RATING to "Puan", TrackerType.BOOLEAN to "Evet/Hayır", TrackerType.CHOICE to "Seçim")

/** Fields (fields): every field; ready ones keep their name and type; own ones open their settings; "Yeni alan". */
@Composable
fun FieldsPage(onBack: () -> Unit, onEdit: (Long) -> Unit, onNew: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val trackers by repo.observeTrackers().collectAsState(initial = emptyList())
    Page(title = "Alanlar", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            for (t in trackers) {
                val own = t.builtinKey == null
                val c = Color(t.color.toInt())
                RecordRow(
                    title = t.name, meta = if (own) ownTypes.firstOrNull { it.first == t.type }?.second ?: t.type.name else "hazır alan", trailing = null,
                    marker = { StarMarker(c, c.copy(alpha = 0.45f)) },
                    onClick = if (own) ({ feedback.moment("open"); onEdit(t.id) }) else null,
                )
            }
            Spacer(Modifier.height(16.dp))
            WideButton("Yeni alan", onClick = { feedback.moment("open"); onNew() })
            Text("Yeni bir oturum alanı (başlat ve bitir) tanımlanamaz.", style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** A new own field or an own field's settings (new_field): name, type (new only), unit, options; rename or archive. */
@Composable
fun FieldEditorPage(trackerId: Long?, onBack: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    var existing by remember { mutableStateOf<Tracker?>(null) }
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(TrackerType.NUMBER) }
    var unit by remember { mutableStateOf("") }
    var options by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(trackerId) {
        val t = trackerId?.let { repo.getTracker(it) } ?: return@LaunchedEffect
        existing = t; name = t.name; type = t.type; unit = t.unit; options = t.choices.unpackList().joinToString(", ")
    }
    Page(title = if (trackerId == null) "Yeni alan" else "Alanın ayarları", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            NoteField(name, { name = it; error = null }, label = "Ad", placeholder = "Kahve, sayfa, spor…")
            if (existing == null) {
                SectionTitle("Tür", Modifier.padding(top = 12.dp))
                RangeChips(ownTypes.map { it.second }, ownTypes.indexOfFirst { it.first == type }) { type = ownTypes[it].first }
            }
            if (type == TrackerType.NUMBER) NoteField(unit, { unit = it }, label = "Birim", placeholder = "fincan, sayfa, adım")
            if (type == TrackerType.CHOICE) NoteField(options, { options = it; error = null }, label = "Seçenekler", placeholder = "ev, ofis, kafe (virgülle)")
            if (error != null) Text(error!!, style = style("note", IzColor.danger), modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(16.dp))
            WideButton(if (existing == null) "Oluştur" else "Kaydet", onClick = {
                val opts = options.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (name.isBlank()) { feedback.moment("reject"); error = "Ad gerekli."; return@WideButton }
                if (type == TrackerType.CHOICE && opts.size < 2) { feedback.moment("reject"); error = "En az iki seçenek gerekli."; return@WideButton }
                val e = existing
                val t = Tracker(
                    id = e?.id ?: 0, name = name.trim(), type = type, color = e?.color ?: Palette.defaultFor(type), icon = e?.icon ?: TrackerIcon.SCALE.key,
                    unit = unit.trim(), decimals = e?.decimals ?: if (type == TrackerType.NUMBER) 0 else 1, ratingMax = e?.ratingMax ?: 5,
                    choices = opts.packList(), multiChoice = e?.multiChoice ?: false,
                    aggregation = e?.aggregation ?: Aggregation.SUM, target = e?.target,
                    sortOrder = e?.sortOrder ?: 0, archived = e?.archived ?: false, createdAt = e?.createdAt ?: System.currentTimeMillis(),
                )
                scope.launch {
                    if (e == null) { repo.addTracker(t); feedback.moment("done") } else { repo.updateTracker(t); feedback.moment("save") }
                    onBack()
                }
            })
            if (existing != null) {
                Spacer(Modifier.height(8.dp))
                WideButton("Arşivle", kind = ButtonKind.Danger, onClick = {
                    val e = existing ?: return@WideButton
                    scope.launch { repo.updateTracker(e.copy(archived = true)); feedback.moment("delete"); onBack() }
                })
                Text("Arşivlenen alan gökten kalkar; kayıtları silinmez.", style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
