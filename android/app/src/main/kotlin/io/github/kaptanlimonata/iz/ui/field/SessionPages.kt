package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.SessionExclusivity
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.DateTimeField
import io.github.kaptanlimonata.iz.ui.design.DayHeader
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.NoteField
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.home.HomeViewModel
import io.github.kaptanlimonata.iz.ui.sky.fieldAblative
import io.github.kaptanlimonata.iz.ui.sky.sessionVerb
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime

/** The colour of a session field: the design's for a ready field, the tracker's own for one the user defined. */
private fun sessionColor(builtinKey: String?, own: Long): Color = builtinKey?.let { IzFields.all[it]?.color } ?: Color(own.toInt())

/** The name of the field whose running session refused a start; "Başka bir oturum" when it is not found. */
internal suspend fun blockerName(repo: IzRepository, rejected: StartDecision.Reject): String =
    repo.allTrackers().firstOrNull { SessionExclusivity.key(it.builtinKey, it.id) == rejected.blocker }?.name ?: "Başka bir oturum"

/**
 * A session field's page (field_reading, field_work, …; tracking.md section 2): today's time or what runs, this week,
 * start or end, a manual entry, the last 14 days as a dotted line, the records.
 */
@Composable
fun SessionPage(trackerId: Long, onBack: () -> Unit, onRecords: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    val sessions by repo.observeSleeps(trackerId).collectAsState(initial = emptyList())
    val t = tracker ?: return
    val color = sessionColor(t.builtinKey, t.color)
    val card = HomeViewModel.sessionCard(t, sessions, LocalDateTime.now(), repo.sessionLimits(t))
    var adding by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(
        title = t.name, onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onRecords() }, description = "Kayıtlar") { Icon(Icons.AutoMirrored.Filled.List, null, tint = IzColor.textDim) } },
        overlay = {
            SessionEditor(trackerId, t.name, null, adding, onClose = { adding = false }, onMessage = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            val open = card.openSince
            if (open != null) Hero(
                color, color.copy(alpha = 0.4f), 9f, Tr.duration(Duration.between(open, LocalDateTime.now()).toMinutes()),
                "${sessionVerb(t)} · ${Tr.sinceTime(open)}", scale = 1.5f, lineColor = color,
            )
            else Hero(color, color.copy(alpha = 0.4f), 9f, if (card.todayMinutes > 0) Tr.duration(card.todayMinutes) else "bugün yok", "Bu hafta ${Tr.duration(card.weekMinutes)}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Pill(if (card.openSince == null) "Başla" else "Bitir", main = true, color = color, onClick = {
                    scope.launch {
                        val now = LocalDateTime.now().withSecond(0).withNano(0)
                        if (card.openSince != null) { repo.endSession(trackerId, now); feedback.moment("end") }
                        else when (val d = repo.startSession(trackerId, now)) {
                            is StartDecision.Reject -> {
                                feedback.moment("reject")
                                val blocker = blockerName(repo, d)
                                whisper = "$blocker sürerken ${t.name.lowercase()} kaydedilmez; ${fieldAblative(blocker)} sonra başlar"
                            }
                            else -> feedback.moment("start")
                        }
                    }
                })
                Pill("Elle ekle", onClick = { feedback.moment("open"); adding = true })
                Pill("Kayıtlar", onClick = { feedback.moment("open"); onRecords() })
            }
            SectionTitle("Günler")
            IzCard { DayDots(card.days, color) }
        }
    }
}

/** The last days' minutes as dots joined by a line (field_reading), with the highest day's value above its dot. */
@Composable
internal fun DayDots(days: List<Long>, color: Color, unit: String = "", topLabel: String? = null) {
    val highest = days.maxOrNull() ?: 0L
    val top = highest.coerceAtLeast(1L)
    Column {
        Text(topLabel ?: if (unit.isEmpty()) "${Tr.duration(highest)} en uzun" else "${Tr.number(highest.toDouble(), 0)} $unit en çok", style = style("rowMeta", IzColor.textFaint))
        Canvas(Modifier.fillMaxWidth().height(110.dp).padding(vertical = 10.dp)) {
            val step = size.width / (days.size - 1).coerceAtLeast(1)
            val pts = days.mapIndexed { i, m -> Offset(i * step, size.height * (1f - m.toFloat() / top)) }
            for (i in 0 until pts.size - 1) drawLine(color.copy(alpha = 0.35f), pts[i], pts[i + 1], 1.dp.toPx())
            for (p in pts) drawCircle(color, 3.dp.toPx(), p)
        }
    }
}

/** A session field's records (records_*): newest first under day headers; a row opens the editor. */
@Composable
fun SessionRecordsPage(trackerId: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    // null until the records first arrive, so a page that has records never draws its empty state
    val loaded by repo.observeSleeps(trackerId).collectAsState(initial = null)
    val t = tracker ?: return
    val sessions = loaded ?: return
    val color = sessionColor(t.builtinKey, t.color)
    val open = SleepStats.openSession(sessions, LocalDateTime.now(), repo.sessionLimits(t))
    var editing by remember { mutableStateOf<Sleep?>(null) }
    var adding by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(
        title = "${t.name} kayıtları", subtitle = "${sessions.size} kayıt", onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); adding = true }, description = "Elle ekle") { Icon(Icons.Filled.Add, null, tint = IzColor.text) } },
        overlay = {
            SessionEditor(trackerId, t.name, editing, adding, onClose = { editing = null; adding = false }, onMessage = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        val groups = sessions.sortedByDescending { it.sortKey }.groupBy { it.dayKey }
        if (groups.isEmpty()) Text("Henüz kayıt yok.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 16.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            for ((day, list) in groups) {
                item(key = "d$day") { DayHeader(dayTitle(day)) }
                items(list, key = { it.id }) { r ->
                    val half = r.flagged || r.bedAt == null
                    val title = when {
                        r.bedAt != null && r.wakeAt != null -> "${Tr.time(r.bedAt)} → ${Tr.time(r.wakeAt)}"
                        r.bedAt != null && r === open -> "${Tr.time(r.bedAt)} → sürüyor"
                        r.bedAt != null -> "${Tr.time(r.bedAt)} → bitiş girilmedi"
                        else -> "? → ${Tr.time(r.wakeAt!!)}"
                    }
                    RecordRow(
                        title = title, meta = listOfNotNull(if (half) "yarım oturum, süreye girmez" else null, r.note.ifBlank { null }).joinToString(" · ").ifBlank { null },
                        trailing = r.durationMinutes?.let { Tr.duration(it) },
                        marker = { StarMarker(color, color.copy(alpha = 0.4f), open = half) }, onClick = { feedback.moment("open"); editing = r },
                    )
                }
            }
        }
    }
}

/** Add a past session or edit one: start and end with wheels, note, Save; Delete with a confirmation. */
@Composable
fun BoxScope.SessionEditor(
    trackerId: Long, name: String, initial: Sleep?, adding: Boolean, onClose: () -> Unit, onMessage: (String) -> Unit,
) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    val now = LocalDateTime.now().withSecond(0).withNano(0)
    var start by remember(initial, adding) { mutableStateOf(initial?.bedAt ?: now.minusHours(1)) }
    var end by remember(initial, adding) { mutableStateOf(initial?.wakeAt ?: now) }
    var note by remember(initial, adding) { mutableStateOf(initial?.note.orEmpty()) }
    var open by remember(initial, adding) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(initial) { mutableStateOf(false) }
    var error by remember(initial, adding) { mutableStateOf<String?>(null) }
    val days = remember { (0 until 90).map { now.toLocalDate().minusDays(89L - it) } }
    IzSheet((initial != null || adding) && !confirmDelete, onDismiss = onClose, title = if (initial == null) "Elle ekle" else "Kaydı düzenle") {
        Text("$name · ${Tr.dayMonth(start.toLocalDate())}", style = style("rowMeta", IzColor.textDim))
        DateTimeField("Başlangıç", start, { start = it; error = null }, days, open == "start") { open = if (open == "start") null else "start" }
        DateTimeField("Bitiş", end, { end = it; error = null }, days, open == "end") { open = if (open == "end") null else "end" }
        NoteField(note, { note = it }, multiline = true, maxChars = repo.config.bridgeNoteMaxChars)
        if (error != null) Text(error!!, style = style("note", IzColor.danger), modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(16.dp))
        WideButton("Kaydet", onClick = {
            if (!end.isAfter(start)) { feedback.moment("reject"); error = "Bitiş başlangıçtan sonra olmalı."; return@WideButton }
            if (end.isAfter(LocalDateTime.now())) { feedback.moment("reject"); error = "Bitiş gelecekte olamaz."; return@WideButton }
            scope.launch {
                if (initial == null) repo.addPastSession(trackerId, start, end, note) else repo.updateSession(initial.id, start, end, note, flagged = false)
                feedback.moment("save"); onMessage(if (initial == null) "$name eklendi" else "Kayıt güncellendi")
            }
            onClose()
        })
        if (initial != null) {
            Spacer(Modifier.height(8.dp))
            WideButton("Sil", kind = ButtonKind.Danger, onClick = { confirmDelete = true })
        }
    }
    IzSheet(confirmDelete, onDismiss = { confirmDelete = false }, title = "Kayıt silinsin mi?") {
        val r = initial
        if (r != null) Text("$name · ${r.bedAt?.let { Tr.time(it) } ?: "?"} → ${r.wakeAt?.let { Tr.time(it) } ?: "?"} · ${Tr.dayMonth(r.dayKey)}", style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 16.dp))
        WideButton("Sil", kind = ButtonKind.Danger, onClick = {
            val x = initial ?: return@WideButton
            scope.launch { repo.deleteSession(x.id); feedback.moment("delete"); onMessage("Kayıt silindi") }
            confirmDelete = false; onClose()
        })
        Spacer(Modifier.height(8.dp))
        WideButton("Vazgeç", kind = ButtonKind.Ghost, onClick = { confirmDelete = false })
    }
}
