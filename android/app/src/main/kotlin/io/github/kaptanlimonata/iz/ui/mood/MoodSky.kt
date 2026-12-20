package io.github.kaptanlimonata.iz.ui.mood

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.domain.MoodPalette
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.MoodRecord
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.DateTimeField
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzDims
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.NoteField
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.style
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import android.graphics.Bitmap

/** The colour of a mood point (palette C, domain/Mood.kt). */
fun moodColor(p: MoodPoint): Color = Color(MoodPalette.argb(p))

/**
 * The mood entry (mood_entry): the whole screen is palette C; the touchable band (x 8-399, y 130-800 of the 407 × 904
 * sky) carries the whole square, four words at its edges, no numbers anywhere. The chosen point is a
 * white-cored star in its colour. Save with an optional single word.
 */
@Composable
fun MoodSkyEntry(trackerId: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    var point by remember { mutableStateOf<MoodPoint?>(null) }
    var note by remember { mutableStateOf("") }
    val field = rememberMoodPalette()

    Box(Modifier.fillMaxSize().background(IzColor.ink)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sx = constraints.maxWidth / IzDims.skyWidthDp
            val sy = constraints.maxHeight / IzDims.skyHeightDp
            val band = Rect(8f * sx, 130f * sy, 399f * sx, 800f * sy)
            fun pick(o: Offset) {
                val v = ((o.x - band.left) / band.width).coerceIn(0f, 1f) * 2f - 1f
                val a = 1f - ((o.y - band.top) / band.height).coerceIn(0f, 1f) * 2f
                point = MoodPoint(v, a)
            }
            Canvas(
                Modifier.fillMaxSize().testTag("mood-field")
                    .semantics { contentDescription = "Ruh hali alanı: sol kötü, sağ iyi, alt durgun, üst enerjik" }
                    .pointerInput(band) { detectTapGestures { feedback.moment("tick"); pick(it) } }
                    .pointerInput(band) { detectDragGestures(onDragStart = { pick(it) }) { ch, _ -> pick(ch.position) } },
            ) {
                // the band carries the whole square; outside it the palette's edge colours continue, darkened
                drawImage(field, dstOffset = IntOffset(0, 0), dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.High, alpha = 0.55f)
                drawImage(field, dstOffset = IntOffset(band.left.toInt(), band.top.toInt()), dstSize = IntSize(band.width.toInt(), band.height.toInt()), filterQuality = FilterQuality.High)
                drawRect(Brush.verticalGradient(listOf(Color(0, 0, 0, 140), Color.Transparent), 0f, band.top))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0, 0, 0, 170)), band.bottom, size.height), topLeft = Offset(0f, band.bottom))
                val p = point
                if (p != null) {
                    val c = Offset(band.left + (p.valence + 1f) / 2f * band.width, band.top + (1f - (p.arousal + 1f) / 2f) * band.height)
                    val col = moodColor(p)
                    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.6f), Color.Transparent), c, 75.dp.toPx()), 75.dp.toPx(), c)
                    drawCircle(Color.White, 11.dp.toPx(), c)
                    drawCircle(col, 11.dp.toPx(), c, style = Stroke(2.5.dp.toPx()))
                }
            }
            // the four words sit just inside the band's edges (components.md "Ruh hali alanı")
            val pxPerDp = constraints.maxWidth / maxWidth.value
            val words = style("starName", Color(5, 4, 10, 140)).copy(fontSize = 12.sp)
            Text("enerjik", style = words, modifier = Modifier.align(Alignment.TopCenter).offset(y = (band.top / pxPerDp + 18f).dp))
            Text("durgun", style = words, modifier = Modifier.align(Alignment.TopCenter).offset(y = (band.bottom / pxPerDp - 32f).dp))
            Text("kötü", style = words, modifier = Modifier.align(Alignment.CenterStart).padding(start = (band.left / pxPerDp + 6f).dp))
            Text("iyi", style = words, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp))
        }
        Box(Modifier.statusBarsPadding().padding(start = 12.dp, top = 8.dp)) {
            IconTap(onClick = { feedback.moment("back"); onBack() }, description = "Kapat") { Icon(Icons.Filled.Close, null, tint = IzColor.ink) }
        }
        // save bar, 44 above the bottom
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 24.dp, end = 24.dp, bottom = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shape = RoundedCornerShape(18.dp)
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(Color(0, 0, 0, 115)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (note.isEmpty()) Text("not, istersen", style = style("input", IzColor.textDim))
                BasicTextField(
                    note, { note = it.take(repo.config.bridgeNoteMaxChars) }, maxLines = 4, textStyle = style("input"), cursorBrush = SolidColor(IzColor.text),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { contentDescription = "Not" },
                )
            }
            Spacer(Modifier.width(10.dp))
            val col = point?.let { moodColor(it) } ?: IzColor.textFaint
            Box(
                Modifier.heightIn(min = 48.dp).clip(shape).background(IzColor.ink).border(1.5.dp, col, shape)
                    .clickable(enabled = point != null) {
                        val p = point ?: return@clickable
                        val at = LocalDateTime.now().withSecond(0).withNano(0)
                        scope.launch {
                            // a new measurement takes its day and place in the rhythm from its time (tracking.md section 4)
                            repo.addMood(trackerId, p, at, moodNoteToSave(note, repo.config.bridgeNoteMaxChars))
                            feedback.moment("mood")
                            onBack()
                        }
                    }
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Kaydet", style = style("actionButton", if (point != null) IzColor.text else IzColor.textFaint)) }
        }
    }
}

/** The note a mood entry saves from what was typed: free text, words and lines kept, up to [maxChars]. */
internal fun moodNoteToSave(typed: String, maxChars: Int): String = typed.trim().take(maxChars)

/** The mood palette, small and scaled up smoothly (no blur computation): x unpleasant → pleasant, y energetic → calm. */
@Composable
internal fun rememberMoodPalette(): ImageBitmap = remember {
    val w = 40; val h = 60
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    for (y in 0 until h) for (x in 0 until w) {
        bmp.setPixel(x, y, MoodPalette.argb(MoodPoint(x / (w - 1f) * 2f - 1f, 1f - y / (h - 1f) * 2f)))
    }
    bmp.asImageBitmap()
}

/** The mood point under [o] on a palette of [size] px: x unpleasant → pleasant, y energetic → calm, clamped to the edges. */
private fun paletteAt(o: Offset, size: IntSize): MoodPoint =
    MoodPoint((o.x / size.width).coerceIn(0f, 1f) * 2f - 1f, 1f - (o.y / size.height).coerceIn(0f, 1f) * 2f)

/**
 * Edit a mood record (edit_mood): its colour on the palette, its time and note, Save, Delete with a confirmation. A rhythm
 * record takes its day and place again from its time; a legacy morning or evening record keeps them ([IzRepository.updateMood]).
 */
@Composable
fun BoxScope.MoodEditor(record: MoodRecord?, trackerName: String, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    var point by remember(record) { mutableStateOf(record?.point) }
    var at by remember(record) { mutableStateOf(record?.at ?: LocalDateTime.now()) }
    var note by remember(record) { mutableStateOf(record?.note.orEmpty()) }
    var timeOpen by remember(record) { mutableStateOf(false) }
    var confirmDelete by remember(record) { mutableStateOf(false) }
    val today = LocalDate.now()
    val days = remember { (0 until 90).map { today.minusDays(89L - it) } }
    val field = rememberMoodPalette()
    IzSheet(record != null && !confirmDelete, onDismiss = onClose, title = "Kaydı düzenle") {
        Text("$trackerName · ${Tr.dayMonth(at.toLocalDate())}", style = style("rowMeta", IzColor.textDim))
        Text("Renk", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        val shape = RoundedCornerShape(16.dp)
        Canvas(
            Modifier.fillMaxWidth().height(180.dp).clip(shape)
                .semantics { contentDescription = "Ruh hali rengi: sol kötü, sağ iyi, alt durgun, üst enerjik" }
                .pointerInput(Unit) { detectTapGestures { feedback.moment("tick"); point = paletteAt(it, size) } }
                .pointerInput(Unit) { detectDragGestures(onDragStart = { point = paletteAt(it, size) }) { ch, _ -> point = paletteAt(ch.position, size) } },
        ) {
            drawImage(field, dstOffset = IntOffset(0, 0), dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.High)
            val p = point ?: return@Canvas
            val c = Offset((p.valence + 1f) / 2f * size.width, (1f - (p.arousal + 1f) / 2f) * size.height)
            drawCircle(Brush.radialGradient(listOf(moodColor(p).copy(alpha = 0.6f), Color.Transparent), c, 30.dp.toPx()), 30.dp.toPx(), c)
            drawCircle(Color.White, 9.dp.toPx(), c)
            drawCircle(moodColor(p), 9.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        }
        DateTimeField("Saat", at, { at = it }, days, timeOpen) { timeOpen = !timeOpen }
        NoteField(note, { note = it }, placeholder = "not, istersen", multiline = true, maxChars = repo.config.bridgeNoteMaxChars)
        Spacer(Modifier.height(16.dp))
        WideButton("Kaydet", onClick = {
            val r = record ?: return@WideButton
            val p = point ?: return@WideButton
            scope.launch {
                repo.updateMood(r.id, p, at.withSecond(0).withNano(0), moodNoteToSave(note, repo.config.bridgeNoteMaxChars))
                feedback.moment("save"); onMessage("Kayıt güncellendi")
            }
            onClose()
        })
        Spacer(Modifier.height(8.dp))
        WideButton("Sil", kind = ButtonKind.Danger, onClick = { confirmDelete = true })
    }
    IzSheet(confirmDelete, onDismiss = { confirmDelete = false }, title = "Kayıt silinsin mi?") {
        if (record != null) Text("$trackerName · ${Tr.dayMonth(record.at.toLocalDate())} ${Tr.time(record.at)}", style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 16.dp))
        WideButton("Sil", kind = ButtonKind.Danger, onClick = {
            val r = record ?: return@WideButton
            scope.launch { repo.deleteMood(r.id); feedback.moment("delete"); onMessage("Kayıt silindi") }
            confirmDelete = false
            onClose()
        })
        Spacer(Modifier.height(8.dp))
        WideButton("Vazgeç", kind = ButtonKind.Ghost, onClick = { confirmDelete = false })
    }
}
