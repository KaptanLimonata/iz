package io.github.kaptanlimonata.iz.ui.field

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.PlaceStay
import io.github.kaptanlimonata.iz.data.location.DistrictsAsset
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Districts
import io.github.kaptanlimonata.iz.domain.FoodSearch
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.StayDay
import io.github.kaptanlimonata.iz.domain.StayRow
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
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.RangeChips
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.drawStar
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.meal.Chip
import io.github.kaptanlimonata.iz.ui.meal.NumberlessField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

private val placeColor get() = IzFields.all.getValue("location").color

/** A stay's name: "district, province"; an abroad stay "Yurt dışı"; a trip "Yolda". */
internal fun stayName(s: PlaceStay): String = when {
    s.kind == StayRow.TRAVEL -> "Yolda"
    s.district != null -> "${s.district}, ${s.province}"
    else -> "Yurt dışı"
}

/** [ms] as local time: at the stay's own UTC offset when it has one, else in the phone's zone. */
private fun local(ms: Long, offsetMin: Int?): LocalDateTime =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), offsetMin?.let { ZoneOffset.ofTotalSeconds(it * 60) } ?: ZoneId.systemDefault())

/** The stay [nowMs] falls in, else the latest one (stays only, not trips). */
internal fun currentStay(stays: List<PlaceStay>, nowMs: Long): Pair<PlaceStay, Boolean>? {
    val list = stays.filter { it.kind == StayRow.STAY }
    list.firstOrNull { nowMs in it.startUtc until it.endUtc }?.let { return it to true }
    return list.maxByOrNull { it.endUtc }?.let { it to false }
}

/** District and province minutes over the days of a range (StayRules.byDay); the null key is abroad. */
internal fun placeTotals(days: Map<LocalDate, StayDay>): Map<Place?, Long> {
    val out = HashMap<Place?, Long>()
    for (d in days.values) for ((p, m) in d.minutes) out[p] = (out[p] ?: 0L) + m
    return out
}

/**
 * Konum (field_location): where you are, the districts and provinces with the time spent in a range, a stay of
 * your own, the Timeline import, the boundary data's source. No map and no coordinate (tracking.md section 1 "Konum").
 */
@Composable
fun PlacePage(onBack: () -> Unit, onRecords: () -> Unit, onImport: () -> Unit, openEntry: Boolean = false, links: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val repo = context.appContainer.repository
    val feedback = LocalFeedback.current
    val loadedStays by remember { repo.observePlaceStays() }.collectAsState(initial = null)
    val stays = loadedStays.orEmpty()
    var range by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(openEntry) }
    var about by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    val districts by produceState<Districts?>(null) { value = withContext(Dispatchers.IO) { DistrictsAsset.get(context) } }
    val today = LocalDate.now()
    val from = when (range) { 0 -> today.minusDays(13); 1 -> today.minusDays(29); else -> stays.minOfOrNull { local(it.startUtc, it.zoneOffsetMin).toLocalDate() } ?: today }
    // null until the records first arrive, so a page that has records never draws its empty state
    val loadedTotals by produceState<Map<Place?, Long>?>(null, stays, range) { value = placeTotals(repo.placeDays(from, today)) }
    val totals = loadedTotals.orEmpty()
    Page(
        title = "Konum", onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onRecords() }, description = "Kayıtlar") { Icon(Icons.AutoMirrored.Filled.List, null, tint = IzColor.textDim) } },
        overlay = {
            AddPlaceSheet(adding, districts, stays, onClose = { adding = false }, onMessage = { whisper = it })
            IzSheet(about, onDismiss = { about = false }, title = "Sınır verisinin kaynağı") {
                val d = districts
                if (d != null) {
                    Text("Kaynak: ${d.source}", style = style("note", IzColor.textDim))
                    Text("Lisans: ${d.license}", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 6.dp))
                    Text("Sınırların geçerli olduğu tarih: ${d.validFrom}", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 6.dp))
                    Text("İl ve ilçe telefonda bu sınırlardan bulunur; koordinat saklanmaz ve gösterilmez.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp))
                }
            }
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            val cur = currentStay(stays, System.currentTimeMillis())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
                Canvas(Modifier.size(72.dp)) { drawStar(center, 10f, placeColor, placeColor.copy(alpha = 0.4f), 1.2f) }
                Spacer(Modifier.width(16.dp))
                Column {
                    if (loadedStays != null) Text(cur?.let { stayName(it.first) } ?: "bilinmiyor", style = style("heroValue"))
                    cur?.let { (s, now) ->
                        val start = local(s.startUtc, s.zoneOffsetMin)
                        Text(if (now) "Şu an · ${Tr.sinceTime(start)}" else "Son kalış · ${Tr.dayMonth(local(s.endUtc, s.zoneOffsetMin).toLocalDate())}", style = style("rowMeta", IzColor.textDim))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Pill("Kalınan yer ekle", main = true, color = placeColor, onClick = { feedback.moment("open"); adding = true })
                Pill("Elle ekle", onClick = { feedback.moment("open"); adding = true })
                Pill("Kayıtlar", onClick = { feedback.moment("open"); onRecords() })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Kaldığın yerler", Modifier.weight(1f))
                Text("il ve ilçe, toplam süre", style = style("rowMeta", IzColor.textFaint))
            }
            RangeChips(listOf("14 gün", "30 gün", "Hepsi"), range) { range = it }
            val byDistrict = totals.entries.sortedByDescending { it.value }
            if (loadedTotals == null) Unit
            else if (byDistrict.isEmpty()) Text("Bu aralıkta kalış yok.", style = style("note", IzColor.textDim))
            else IzCard {
                val top = byDistrict.first().value.coerceAtLeast(1L)
                for ((p, m) in byDistrict.take(10)) Bar(p?.district ?: "Yurt dışı", p?.province, m, top)
            }
            SectionTitle("İllere göre", Modifier.padding(top = 16.dp))
            val byProvince = totals.entries.groupBy { it.key?.province ?: "Yurt dışı" }.mapValues { (_, v) -> v.sumOf { it.value } }.entries.sortedByDescending { it.value }
            IzCard { for ((p, m) in byProvince) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(p, style = style("rowTitle"), modifier = Modifier.weight(1f)); Text(Tr.duration(m), style = style("rowTitle"))
            } }
            Text("Kalışlar telefondan dışa aktardığın Google Zaman Çizelgesi'nden gelir; harita yok.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Zaman Çizelgesi'ni içe aktar", onClick = { feedback.moment("open"); onImport() })
                Pill("Hakkında", onClick = { feedback.moment("open"); about = true })
            }
            links()
        }
    }
}

@Composable
private fun Bar(name: String, province: String?, minutes: Long, top: Long) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(110.dp)) {
            Text(name, style = style("rowTitle"), maxLines = 1)
            province?.let { Text(it, style = style("rowMeta", IzColor.textDim), maxLines = 1) }
        }
        Box(Modifier.weight(1f).height(6.dp)) {
            Box(Modifier.fillMaxWidth(minutes.toFloat() / top).height(6.dp).clip(RoundedCornerShape(3.dp)).background(placeColor.copy(alpha = 0.7f)))
        }
        Text("  ${Tr.duration(minutes)}", style = style("rowMeta", IzColor.text))
    }
}

/**
 * A stay of the user's own (add_place): province and district from the boundary list (typing narrows it), arrival and
 * departure; an overlap with another stay is shown and the stay is still kept.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.AddPlaceSheet(visible: Boolean, districts: Districts?, stays: List<PlaceStay>, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val now = remember(visible) { LocalDateTime.now().withSecond(0).withNano(0) }
    var province by remember(visible) { mutableStateOf("") }
    var district by remember(visible) { mutableStateOf("") }
    var chosen by remember(visible) { mutableStateOf<Place?>(null) }
    var start by remember(visible) { mutableStateOf(now.minusHours(2)) }
    var end by remember(visible) { mutableStateOf(now) }
    var open by remember(visible) { mutableStateOf<String?>(null) }
    val days = remember { (0 until 60).map { LocalDate.now().minusDays(59L - it) } }
    IzSheet(visible, onDismiss = onClose, title = "Elle ekle") {
        Text("Konum", style = style("rowMeta", IzColor.textDim))
        Text("İl", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        NumberlessField(province, { province = it; chosen = null }, "İl", "il")
        Text("İlçe", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        NumberlessField(district, { district = it; chosen = null }, "İlçe", "ilçe")
        // the boundary list narrowed by what is typed (Turkish letters folded); before typing, the latest places
        val p = FoodSearch.fold(province); val d = FoodSearch.fold(district)
        val suggestions = remember(p, d, districts, stays) {
            if (p.isBlank() && d.isBlank()) stays.sortedByDescending { it.startUtc }.mapNotNull { s -> s.districtCode?.let { Place(s.provinceCode ?: "", s.province ?: "", it, s.district ?: "") } }.distinct().take(5)
            else districts?.places.orEmpty().filter { pl -> FoodSearch.fold(pl.province).startsWith(p) && FoodSearch.fold(pl.district).contains(d) }.take(6)
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (pl in suggestions) Chip("${pl.district}, ${pl.province}", pl == chosen) { chosen = pl; province = pl.province; district = pl.district }
        }
        DateTimeField("Geliş", start, { start = it }, days, open == "start") { open = if (open == "start") null else "start" }
        DateTimeField("Ayrılış", end, { end = it }, days, open == "end") { open = if (open == "end") null else "end" }
        val zone = ZoneId.systemDefault()
        val s0 = start.atZone(zone).toInstant().toEpochMilli(); val e0 = end.atZone(zone).toInstant().toEpochMilli()
        stays.firstOrNull { it.kind == StayRow.STAY && it.startUtc < e0 && s0 < it.endUtc }?.let { o ->
            Text("Bu aralık ${stayName(o)} kalışıyla çakışıyor; kayıt yine de alınır.", style = style("note", IzColor.warnText), modifier = Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(16.dp))
        WideButton("Kaydet", color = placeColor, onClick = {
            val pl = chosen
            if (pl == null) { feedback.moment("reject"); onMessage("İlçeyi listeden seç"); return@WideButton }
            scope.launch {
                val id = repo.addPlaceStay(pl, start, end, zone.rules.getOffset(start))
                if (id == null) { feedback.moment("reject"); onMessage("Ayrılış gelişten sonra olmalı") } else { feedback.moment("save"); onMessage("${pl.district} eklendi"); onClose() }
            }
        })
    }
}

/** The stays and trips, newest first under day headers; a row offers to delete it. The legacy day records stay reachable. */
@Composable
fun PlaceRecordsPage(onBack: () -> Unit, onLegacy: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    // null until the records first arrive, so a page that has records never draws its empty state
    val loaded by remember { repo.observePlaceStays() }.collectAsState(initial = null)
    // read once here: the lazy list's content runs later, at measure, and would see a newer value than [stays]
    val isLoaded = loaded != null
    val stays = loaded.orEmpty()
    var deleting by remember { mutableStateOf<PlaceStay?>(null) }
    Page(title = "Konum kayıtları", subtitle = "${stays.size} kayıt", onBack = onBack, overlay = {
        IzSheet(deleting != null, onDismiss = { deleting = null }, title = "Kalış silinsin mi?") {
            val s = deleting ?: return@IzSheet
            Text("${stayName(s)} · ${Tr.dayMonth(local(s.startUtc, s.zoneOffsetMin).toLocalDate())}", style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 16.dp))
            WideButton("Sil", kind = ButtonKind.Danger, onClick = { scope.launch { repo.deletePlaceStay(s.id); feedback.moment("delete") }; deleting = null })
            Spacer(Modifier.height(8.dp))
            WideButton("Vazgeç", kind = ButtonKind.Ghost, onClick = { deleting = null })
        }
    }) {
        val groups = stays.sortedByDescending { it.startUtc }.groupBy { local(it.startUtc, it.zoneOffsetMin).toLocalDate() }
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            if (isLoaded && groups.isEmpty()) item("empty") { Text("Henüz kalış yok.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 16.dp)) }
            for ((d, list) in groups) {
                item(key = "d$d") { DayHeader(dayTitle(d)) }
                items(list, key = { it.id }) { s ->
                    val a = local(s.startUtc, s.zoneOffsetMin); val b = local(s.endUtc, s.zoneOffsetMin)
                    RecordRow(
                        title = stayName(s), meta = "${Tr.time(a)} → ${Tr.time(b)} · ${if (s.source == "manual") "elle" else "Zaman Çizelgesi"}",
                        trailing = Tr.duration((s.endUtc - s.startUtc) / 60_000),
                        marker = { StarMarker(placeColor, placeColor.copy(alpha = 0.4f), open = s.kind == StayRow.TRAVEL) },
                        onClick = { feedback.moment("open"); deleting = s },
                    )
                }
            }
            item("legacy") { Pill("v0.2 gün kayıtları", onClick = { feedback.moment("open"); onLegacy() }, modifier = Modifier.padding(top = 16.dp)) }
        }
    }
}

/**
 * Importing a Google Maps Timeline export (import_timeline): the system's file picker, then the import off the main thread
 * and its summary. The Timeline rows overlapping the file's span are replaced; the user's own stays are kept.
 */
@Composable
fun TimelineImportPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = context.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<IzRepository.TimelineImport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; error = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val d = DistrictsAsset.get(context)
                    context.contentResolver.openInputStream(uri)!!.use { repo.importTimeline(it, d) }
                }
            }.onSuccess { result = it; feedback.moment("save") }.onFailure { error = it.message ?: it.javaClass.simpleName; feedback.moment("reject") }
            busy = false
        }
    }
    Page(title = if (result != null) "İçe aktarıldı" else "Zaman Çizelgesi", subtitle = "Google Haritalar'dan dışa aktarılan dosya", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Text("Telefonunda Ayarlar › Konum › Konum hizmetleri › Zaman Çizelgesi › Zaman Çizelgesi'ni dışa aktar ile dosyayı al, sonra burada seç. Koordinatlar saklanmaz: yalnız il, ilçe ve süre kalır.",
                style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 16.dp))
            when {
                busy -> Text("İçe aktarılıyor…", style = style("rowTitle"))
                result != null -> {
                    val r = result!!
                    IzCard {
                        for ((k, v) in listOf(
                            "Kalış" to Tr.number(r.stays.toDouble(), 0),
                            "Yol" to Tr.number(r.trips.toDouble(), 0),
                            "İl ve ilçe kalışı" to Tr.number((r.stays - r.abroadStays).toDouble(), 0),
                            "Yurt dışı" to Tr.number(r.abroadStays.toDouble(), 0),
                            "İl · ilçe" to "${r.provinces} · ${r.districts}",
                            "Yolda" to Tr.duration(r.travelMinutes),
                            "Aralık" to listOfNotNull(r.fromUtc, r.toUtc).map { Tr.dayMonth(local(it, null).toLocalDate()) }.joinToString(" – "),
                        )) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(k, style = style("rowTitle"), modifier = Modifier.weight(1f)); Text(v, style = style("rowTitle")) }
                    }
                    Text("Dosyanın aralığındaki eski Zaman Çizelgesi kayıtlarının yerine geçti; elle eklediğin kalışlar duruyor.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp))
                }
            }
            error?.let { Text("Dosya okunamadı: $it", style = style("note", IzColor.danger), modifier = Modifier.padding(top = 10.dp)) }
            Spacer(Modifier.height(16.dp))
            if (!busy) WideButton(if (result == null) "Dosya seç" else "Başka dosya seç", color = placeColor, onClick = { feedback.moment("open"); pick.launch(arrayOf("application/json", "*/*")) })
        }
    }
}
