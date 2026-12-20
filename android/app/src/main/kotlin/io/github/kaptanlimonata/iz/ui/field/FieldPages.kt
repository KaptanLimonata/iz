package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.DayValue
import io.github.kaptanlimonata.iz.domain.LocDay
import io.github.kaptanlimonata.iz.domain.LocationStats
import io.github.kaptanlimonata.iz.domain.MoodRecord
import io.github.kaptanlimonata.iz.domain.RhythmDay
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.packList
import io.github.kaptanlimonata.iz.domain.unpackList
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.D
import io.github.kaptanlimonata.iz.ui.design.DateTimeField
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
import io.github.kaptanlimonata.iz.ui.design.drawStar
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.mood.MoodEditor
import io.github.kaptanlimonata.iz.ui.mood.moodColor
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun trackerColor(t: Tracker) = Color(t.color.toInt())

/**
 * A field's hero: its big star (core radius [core], drawn at [scale]; a running session's star is larger), the main
 * value and an optional line under it.
 */
@Composable
internal fun Hero(color: Color, glow: Color, core: Float, value: String, line: String?, scale: Float = 1.2f, lineColor: Color = IzColor.textDim) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
        Canvas(Modifier.size(72.dp)) { drawStar(center, core, color, glow, scale) }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(value, style = style("heroValue"))
            if (line != null) Text(line, style = style("rowMeta", lineColor))
        }
    }
}

/** "11 Eylül Cuma": a day's title in rows and day headers. */
internal fun dayTitle(d: LocalDate): String = "${Tr.dayMonth(d)} ${Tr.weekdays[d.dayOfWeek.value - 1]}"

/** The value of a day of an own field, as a row trailing text. */
internal fun dayText(t: Tracker, v: DayValue): String = when (t.type) {
    TrackerType.BOOLEAN -> if ((v.value ?: 0.0) >= 1.0) "yapıldı" else "yapılmadı"
    TrackerType.CHOICE -> v.choices.joinToString(", ")
    TrackerType.DURATION -> v.value?.let { Tr.duration(it) } ?: "—"
    TrackerType.RATING -> v.value?.let { "${Tr.number(it, 0)} / ${t.ratingMax}" } ?: "—"
    else -> v.value?.let { Tr.number(it, t.decimals) + if (t.unit.isNotBlank()) " ${t.unit}" else "" } ?: "—"
}

// ------------------------------------------------------------------ own field

/**
 * A field the user defined (field_coffee, field_rating, field_choice): today's entry on top by type (Sayı "+1",
 * Evet/Hayır "Bugün yapıldı", Süre, Puan, Seçim open the day sheet), 14 days, the records by day, the field's settings.
 */
@Composable
fun OwnFieldPage(trackerId: Long, onBack: () -> Unit, onEdit: () -> Unit, openEntry: Boolean = false, links: @Composable () -> Unit = {}) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    // null until the records first arrive, so a page that has records never draws its empty state
    val loadedValues by repo.observeValues(trackerId).collectAsState(initial = null)
    var entry by remember { mutableStateOf<LocalDate?>(if (openEntry) LocalDate.now() else null) }
    var whisper by remember { mutableStateOf<String?>(null) }
    val t = tracker ?: return
    val values = loadedValues ?: return
    val color = trackerColor(t)
    val today = LocalDate.now()
    val todayV = values.firstOrNull { it.date == today }

    Page(
        title = t.name, onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onEdit() }, description = "Alanın ayarları") { Icon(Icons.Filled.Edit, null, tint = IzColor.textDim) } },
        overlay = {
            DayEntrySheet(t, entry, onClose = { entry = null }, onMessage = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Hero(color, color.copy(alpha = 0.45f), IzFields.all.getValue("coffee").coreDp, todayV?.let { dayText(t, it) } ?: "bugün yok", "Bugün")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                when (t.type) {
                    TrackerType.NUMBER -> Pill("+1", main = true, color = color, onClick = {
                        scope.launch { repo.setValue(t.id, today, (todayV?.value ?: 0.0) + 1.0, todayV?.text.orEmpty(), todayV?.note.orEmpty()); feedback.moment("save") }
                    })
                    TrackerType.BOOLEAN -> Pill(if ((todayV?.value ?: 0.0) >= 1.0) "Bugün yapılmadı" else "Bugün yapıldı", main = true, color = color, onClick = {
                        scope.launch {
                            if ((todayV?.value ?: 0.0) >= 1.0) repo.clearValue(t.id, today) else repo.setValue(t.id, today, 1.0)
                            feedback.moment("save")
                        }
                    })
                    else -> Pill("Bugünü gir", main = true, color = color, onClick = { feedback.moment("open"); entry = today })
                }
                Pill("Elle ekle", onClick = { feedback.moment("open"); entry = today.minusDays(1) })
            }
            if (values.isEmpty()) { Text("Henüz kayıt yok.", style = style("note", IzColor.textDim)); links(); return@Column }
            SectionTitle("Son 14 gün")
            IzCard { DayBars(values, today, color) }
            SectionTitle("Kayıtlar", Modifier.padding(top = 16.dp))
            for (v in values.sortedByDescending { it.date }.take(60)) {
                RecordRow(
                    title = dayTitle(v.date), meta = v.note.ifBlank { null }, trailing = dayText(t, v),
                    marker = { StarMarker(color, color.copy(alpha = 0.45f)) }, onClick = { feedback.moment("open"); entry = v.date },
                )
            }
            links()
        }
    }
}

/** 14 days as small bars (a value) or dots (yes / no). */
@Composable
private fun DayBars(values: List<DayValue>, today: LocalDate, color: Color) {
    val days = (13 downTo 0).map { today.minusDays(it.toLong()) }
    val byDay = values.associateBy { it.date }
    val max = days.mapNotNull { byDay[it]?.value }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val w = size.width / days.size
        for ((i, d) in days.withIndex()) {
            val v = byDay[d]?.value
            val x = w * i + w * 0.2f
            if (v == null) { drawCircle(IzColor.hairline, 2.dp.toPx(), Offset(w * i + w / 2, size.height - 3.dp.toPx())); continue }
            val h = (v / max).toFloat().coerceIn(0.04f, 1f) * (size.height - 6.dp.toPx())
            drawRoundRect(color, Offset(x, size.height - h), Size(w * 0.6f, h), CornerRadius(3.dp.toPx()))
        }
    }
}

/**
 * The day entry sheet of an own field or of location: by type a stepper (Sayı), hour and minute (Süre), five or ten
 * buttons (Puan), done or not (Evet/Hayır), the options (Seçim), place names with the recent ones (Konum); note; save,
 * delete.
 */
@Composable
fun BoxScope.DayEntrySheet(t: Tracker, date: LocalDate?, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val scope = rememberCoroutineScope()
    val feedback = LocalFeedback.current
    val color = trackerColor(t)
    var day by remember(date) { mutableStateOf(date ?: LocalDate.now()) }
    var existing by remember(date) { mutableStateOf<DayValue?>(null) }
    var existingLoc by remember(date) { mutableStateOf<LocDay?>(null) }
    var known by remember { mutableStateOf<List<String>>(emptyList()) }
    var value by remember(date) { mutableDoubleStateOf(0.0) }
    val picked = remember(date) { mutableStateListOf<String>() }
    var note by remember(date) { mutableStateOf("") }
    var placeText by remember(date) { mutableStateOf("") }
    var openDay by remember(date) { mutableStateOf(false) }
    LaunchedEffect(t.id, day, date) {
        if (date == null) return@LaunchedEffect
        if (t.type == TrackerType.LOCATION) {
            existingLoc = repo.getLocation(t.id, day)
            known = LocationStats.knownPlaces(repo.getLocations(t.id))
            placeText = existingLoc?.places?.joinToString(" → ").orEmpty()
            note = existingLoc?.note.orEmpty()
        } else {
            existing = repo.getValue(t.id, day)
            value = existing?.value ?: 0.0
            picked.clear(); picked.addAll(existing?.choices.orEmpty())
            note = existing?.note.orEmpty()
        }
    }
    val days = remember { (0 until 365).map { LocalDate.now().minusDays(364L - it) } }
    IzSheet(date != null, onDismiss = onClose, title = if (existing != null || existingLoc != null) "Kaydı düzenle" else "Elle ekle") {
        Text(t.name, style = style("rowMeta", IzColor.textDim))
        DateTimeField("Gün", day.atStartOfDay(), { day = it.toLocalDate() }, days, openDay, dateOnly = true) { openDay = !openDay }
        Spacer(Modifier.height(10.dp))
        when (t.type) {
            TrackerType.NUMBER -> Stepper(value, step = 1.0, decimals = t.decimals, unit = t.unit) { value = it.coerceAtLeast(0.0) }
            TrackerType.DURATION -> Stepper(value, step = 5.0, decimals = 0, unit = "dk") { value = it.coerceIn(0.0, 1440.0) }
            TrackerType.RATING -> Presets((1..t.ratingMax).map { it.toString() }, setOf((value.toInt()).toString()), color) { value = it.toDouble() }
            TrackerType.BOOLEAN -> Presets(listOf("yapıldı", "yapılmadı"), setOf(if (value >= 1.0) "yapıldı" else "yapılmadı"), color) { value = if (it == "yapıldı") 1.0 else 0.0 }
            TrackerType.CHOICE -> Presets(t.choices.unpackList(), picked.toSet(), color) { o ->
                if (t.multiChoice) { if (o in picked) picked.remove(o) else picked.add(o) } else { picked.clear(); picked.add(o) }
            }
            TrackerType.LOCATION -> {
                NoteField(placeText, { placeText = it }, label = "Yer", placeholder = "il ya da il → il")
                if (known.isNotEmpty()) Presets(known.take(6), emptySet(), color) { placeText = if (placeText.isBlank()) it else "$placeText → $it" }
            }
            else -> {}
        }
        NoteField(note, { note = it }, multiline = true, maxChars = repo.config.bridgeNoteMaxChars)
        Spacer(Modifier.height(14.dp))
        WideButton("Kaydet", color = color, onClick = {
            scope.launch {
                when (t.type) {
                    TrackerType.LOCATION -> {
                        val places = placeText.split("→").map { it.trim() }.filter { it.isNotEmpty() }
                        if (places.isEmpty()) { feedback.moment("reject"); return@launch }
                        repo.setLocation(t.id, day, places, note)
                    }
                    TrackerType.CHOICE -> repo.setValue(t.id, day, picked.size.toDouble(), picked.toList().packList(), note)
                    else -> repo.setValue(t.id, day, value, "", note)
                }
                feedback.moment("save")
                onMessage("${t.name} · ${Tr.dayMonth(day)} kaydedildi")
                onClose()
            }
        })
        if (existing != null || existingLoc != null) {
            Spacer(Modifier.height(8.dp))
            WideButton("Sil", kind = ButtonKind.Danger, onClick = {
                scope.launch {
                    if (t.type == TrackerType.LOCATION) repo.clearLocation(t.id, day) else repo.clearValue(t.id, day)
                    feedback.moment("delete"); onMessage("Kayıt silindi"); onClose()
                }
            })
        }
    }
}

/** Plus and minus (48 dp round buttons) around the value in Barlow Condensed 34. */
@Composable
private fun Stepper(value: Double, step: Double, decimals: Int, unit: String, onChange: (Double) -> Unit) {
    val feedback = LocalFeedback.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        for ((label, d) in listOf("−" to -step, "+" to step)) {
            if (label == "+") {
                Text(Tr.number(value, decimals) + if (unit.isNotBlank()) " $unit" else "", style = style("heroValue").copy(fontSize = 34.sp), modifier = Modifier.padding(horizontal = 20.dp))
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).border(1.dp, IzColor.hairline, CircleShape)
                    .clickable(role = Role.Button) { feedback.moment("tick"); onChange(value + d) }.semantics { contentDescription = if (d > 0) "artır" else "azalt" },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = style("heroValue")) }
        }
    }
}

/** Equal-width preset buttons (48 dp, corner 16); the chosen ones in the field colour. */
@Composable
private fun Presets(options: List<String>, chosen: Set<String>, color: Color, onPick: (String) -> Unit) {
    val feedback = LocalFeedback.current
    for (row in options.chunked(5)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in row) {
                val on = o in chosen
                val shape = RoundedCornerShape(D.radius("preset"))
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                        .then(if (on) Modifier.background(color) else Modifier.border(1.dp, IzColor.hairline, shape))
                        .clickable(role = Role.Button) { feedback.moment("tap"); onPick(o) }.padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(o, style = style("statValue", if (on) IzColor.ink else IzColor.text).copy(fontSize = 17.sp), maxLines = 1) }
            }
        }
    }
}

// ------------------------------------------------------------------ location

/** Location (field_location, today's data): the current place, where you stayed and how long, the records. */
@Composable
fun LocationPage(trackerId: Long, onBack: () -> Unit, openEntry: Boolean = false) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    // null until the records first arrive, so a page that has records never draws its empty state
    val loadedDays by repo.observeLocations(trackerId).collectAsState(initial = null)
    var entry by remember { mutableStateOf<LocalDate?>(if (openEntry) LocalDate.now() else null) }
    var whisper by remember { mutableStateOf<String?>(null) }
    val t = tracker ?: return
    val days = loadedDays ?: return
    val st = IzFields.all.getValue("location")
    val today = LocalDate.now()
    val timeline = remember(days) { LocationStats.timeline(days, today) }
    val current = LocationStats.currentStay(timeline)
    Page(title = t.name, onBack = onBack, overlay = {
        DayEntrySheet(t, entry, onClose = { entry = null }, onMessage = { whisper = it })
        Whisper(whisper, onDismiss = { whisper = null })
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Hero(st.color, st.glow, st.coreDp, current?.place ?: "bilinmiyor", current?.let { "${Tr.ablative(Tr.dayMonth(it.start))} beri · ${it.days}. gün" })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Pill("Buradayım", main = true, color = st.color, onClick = { feedback.moment("open"); entry = today })
                Pill("Elle ekle", onClick = { feedback.moment("open"); entry = today.minusDays(1) })
            }
            if (days.isEmpty()) { Text("Henüz kayıt yok.", style = style("note", IzColor.textDim)); return@Column }
            SectionTitle("Kaldığın yerler")
            IzCard {
                val per = LocationStats.daysPerPlace(timeline)
                val top = per.firstOrNull()?.second ?: 1
                for ((place, n) in per.take(8)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(place, style = style("rowTitle"), modifier = Modifier.width(120.dp), maxLines = 1)
                        Box(Modifier.weight(1f).height(6.dp)) {
                            Box(Modifier.fillMaxWidth(n.toFloat() / top).height(6.dp).clip(RoundedCornerShape(3.dp)).background(st.color.copy(alpha = 0.7f)))
                        }
                        Text("  $n gün", style = style("rowMeta", IzColor.textDim))
                    }
                }
            }
            SectionTitle("Kayıtlar", Modifier.padding(top = 16.dp))
            for (d in days.sortedByDescending { it.date }.take(60)) {
                RecordRow(
                    title = d.places.joinToString(" → "), meta = dayTitle(d.date) + if (d.note.isNotBlank()) " · ${d.note}" else "",
                    trailing = null, marker = { StarMarker(st.color, st.glow) }, onClick = { feedback.moment("open"); entry = d.date },
                )
            }
        }
    }
}

// ------------------------------------------------------------------ mood

/**
 * Mood (field_mood): today's rhythm, the last 14 days' rhythm (one cell per position, tracking.md section 4), the records;
 * no numbers. A day and a record's place come from [IzRepository.moodRhythmDays]; a row opens its record.
 */
@Composable
fun MoodPage(trackerId: Long, onBack: () -> Unit, onNew: () -> Unit, links: @Composable () -> Unit = {}) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    val records by repo.observeMoods(trackerId).collectAsState(initial = emptyList())
    val t = tracker ?: return
    val st = IzFields.all.getValue("mood")
    val today = LocalDate.now()
    val n = repo.config.rhythm.count
    val days by produceState(emptyList<RhythmDay>(), records) { value = repo.moodRhythmDays(trackerId, today.minusDays(13), today) }
    val byId = remember(records) { records.associateBy { it.id } }
    // a record's place in its day: "2. ölçüm" for a position, "ek ölçüm" for an extra (records older than 14 days have none)
    val placeOf = remember(days) {
        days.flatMap { d -> d.positions.mapIndexedNotNull { i, ref -> ref?.let { it.id to "${i + 1}. ölçüm" } } + d.extras.map { it.id to "ek ölçüm" } }.toMap()
    }
    val todayRow = days.firstOrNull { it.date == today }
    var editing by remember { mutableStateOf<MoodRecord?>(null) }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(title = t.name, onBack = onBack, overlay = {
        MoodEditor(editing, t.name, onClose = { editing = null }, onMessage = { whisper = it })
        Whisper(whisper, onDismiss = { whisper = null })
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            val last = records.maxByOrNull { it.at }?.takeIf { r -> todayRow?.let { d -> (d.positions.filterNotNull() + d.extras).any { it.id == r.id } } == true }
            Hero(last?.let { moodColor(it.point) } ?: st.color, st.glow, st.coreDp, if (last == null) "bugün yok" else "bugünün ritmi", null)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                for (i in 0 until n) {
                    val r = todayRow?.positions?.getOrNull(i)?.let { byId[it.id] }
                    Box(Modifier.size(14.dp).clip(RoundedCornerShape(7.dp)).background(r?.let { moodColor(it.point) } ?: IzColor.panelRaised))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Pill("Ölçüm gir", main = true, color = st.color, onClick = { feedback.moment("open"); onNew() })
            }
            SectionTitle("Son 14 gün")
            IzCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (k in 13 downTo 0) {
                        val date = today.minusDays(k.toLong())
                        val row = days.firstOrNull { it.date == date }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            for (i in 0 until n) {
                                val r = row?.positions?.getOrNull(i)?.let { byId[it.id] }
                                Box(Modifier.size(14.dp, 12.dp).clip(RoundedCornerShape(3.dp)).background(r?.let { moodColor(it.point) } ?: IzColor.panelRaised))
                            }
                            Text(date.dayOfMonth.toString(), style = style("rowMeta", IzColor.textFaint).copy(fontSize = 10.sp))
                        }
                    }
                }
            }
            SectionTitle("Kayıtlar", Modifier.padding(top = 16.dp))
            for (r in records.sortedByDescending { it.at }.take(60)) {
                MoodRow(r, placeOf[r.id]) { feedback.moment("open"); editing = r }
            }
            links()
        }
    }
}

@Composable
private fun MoodRow(r: MoodRecord, place: String?, onClick: () -> Unit) {
    RecordRow(
        title = "${Tr.dayMonth(r.at.toLocalDate())} · ${Tr.time(r.at)}", meta = listOfNotNull(place, r.note.ifBlank { null }).joinToString(" · ").ifBlank { null }, trailing = null,
        marker = { Box(Modifier.size(22.dp, 14.dp).clip(RoundedCornerShape(6.dp)).background(moodColor(r.point))) }, onClick = onClick,
    )
}
