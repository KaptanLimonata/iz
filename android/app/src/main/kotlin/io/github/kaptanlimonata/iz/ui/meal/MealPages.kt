package io.github.kaptanlimonata.iz.ui.meal

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodSearch
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.MealCalc
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.DateTimeField
import io.github.kaptanlimonata.iz.ui.design.DayHeader
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.IzSwitch
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.NoteField
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.Pill
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.grouped
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.field.DayDots
import io.github.kaptanlimonata.iz.ui.field.Hero
import io.github.kaptanlimonata.iz.ui.field.blockerName
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** "5 adet ≈ 200 g ≈ 480 kcal": an item's portion. */
internal fun itemLine(i: MealItem, unitName: (String) -> String): String =
    "${quantityText(i.quantity)} ${unitName(i.unit).lowercase()}" + (i.grams?.let { " ≈ ${Tr.number(it, 0)} g" } ?: "")

/** A portion's quantity: "1", "1,25"; a whole number without decimals. */
private fun quantityText(q: Double): String = Tr.number(q, if (q % 1.0 == 0.0) 0 else 2)

/** The meal field's page (field_meal): today's meals and kcal, start, manual entry, records, the last 14 days' kcal. */
@Composable
fun MealPage(trackerId: Long, onBack: () -> Unit, onEntry: (Long) -> Unit, onRecords: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val tracker by repo.observeTracker(trackerId).collectAsState(initial = null)
    // null until the records first arrive, so a page that has records never draws its empty state
    val loaded by repo.observeSleeps(trackerId).collectAsState(initial = null)
    val t = tracker ?: return
    val sessions = loaded ?: return
    val today = LocalDate.now()
    val todays = sessions.filter { it.bedAt?.toLocalDate() == today }.sortedByDescending { it.bedAt }
    val items by produceState(emptyMap<Long, List<MealItem>>(), sessions) { value = todays.associate { it.id to repo.mealItems(it.id) } }
    val kcal by produceState(emptyMap<LocalDate, Double>(), sessions) { value = repo.mealKcalByDay(today.minusDays(13), today) }
    val open = sessions.firstOrNull { it.bedAt != null && it.wakeAt == null && !it.flagged }
    var whisper by remember { mutableStateOf<String?>(null) }
    Page(
        title = t.name, onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onRecords() }, description = "Kayıtlar") { Icon(Icons.AutoMirrored.Filled.List, null, tint = IzColor.textDim) } },
        overlay = { Whisper(whisper, onDismiss = { whisper = null }) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Hero(
                mealColor, mealColor.copy(alpha = 0.4f), 9f, if (todays.isEmpty()) "bugün yok" else "${todays.size} öğün",
                "Bugün · yaklaşık ${grouped(kcal[today] ?: 0.0)} kcal",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Pill(if (open == null) "Başla" else "Bitir", main = true, color = mealColor, onClick = {
                    scope.launch {
                        val now = LocalDateTime.now().withSecond(0).withNano(0)
                        if (open != null) {
                            repo.endSession(trackerId, now); feedback.moment("end")
                            // the meal is over: what was eaten (end_meal)
                            repo.getSleeps(trackerId).firstOrNull { it.id == open.id && it.wakeAt != null }?.let { onEntry(it.id) }
                        } else when (val d = repo.startSession(trackerId, now)) {
                            is StartDecision.Reject -> { feedback.moment("reject"); whisper = "${blockerName(repo, d)} sürerken yemek kaydedilmez" }
                            else -> feedback.moment("start")
                        }
                    }
                })
                Pill("Elle ekle", onClick = { feedback.moment("open"); onEntry(0L) })
                Pill("Kayıtlar", onClick = { feedback.moment("open"); onRecords() })
            }
            SectionTitle("Bugün")
            if (todays.isEmpty()) Text("Bugün yemek yok.", style = style("note", IzColor.textDim))
            for (s in todays) MealRow(s, items[s.id].orEmpty(), repo.catalog::unitName) { feedback.moment("open"); onEntry(s.id) }
            SectionTitle("Kalori", Modifier.padding(top = 16.dp))
            IzCard { DayDots((13 downTo 0).map { (kcal[today.minusDays(it.toLong())] ?: 0.0).toLong() }, mealColor, unit = "kcal") }
        }
    }
}

/** A meal's row: "19:26 · Izgara köfte, Çoban salata", the items' portions, the kcal. */
@Composable
internal fun MealRow(s: Sleep, items: List<MealItem>, unitName: (String) -> String, onClick: () -> Unit) {
    val time = s.bedAt?.let { Tr.time(it) } ?: "?"
    RecordRow(
        title = "$time · " + (items.joinToString(", ") { it.name }.ifBlank { "kalem yok" }),
        meta = items.joinToString(" · ") { "${itemLine(it, unitName)} ${it.name.lowercase()}" }.ifBlank { null },
        trailing = if (items.isEmpty()) null else "${Tr.number(items.sumOf { it.kcal }, 0)} kcal",
        marker = { StarMarker(mealColor, mealColor.copy(alpha = 0.4f)) }, onClick = onClick,
    )
}

/**
 * A meal's entry (meal_new, edit_meal, end_meal): start and end, what was eaten (items with kcal, × removes), the total,
 * "Katalogdan ekle", "Katalogda yok", a note, Save, Delete. A new meal ([sessionId] 0) is stored when the page opens
 * and removed again if it is left without items or saving.
 */
@Composable
fun MealEntryPage(trackerId: Long, sessionId: Long, onBack: () -> Unit, onPick: (Long) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    // the meal's id outlives a visit to the catalog and back (the page leaves the composition meanwhile)
    var id by rememberSaveable { mutableStateOf(sessionId) }
    var created by rememberSaveable { mutableStateOf(false) }
    val now = remember { LocalDateTime.now().withSecond(0).withNano(0) }
    var start by remember { mutableStateOf(now.minusMinutes(repo.config.meal.defaultMinutes.toLong())) }
    var end by remember { mutableStateOf(now) }
    var note by remember { mutableStateOf("") }
    var openField by remember { mutableStateOf<String?>(null) }
    var offCatalog by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var whisper by remember { mutableStateOf<String?>(null) }
    var editingItem by remember { mutableStateOf<MealItem?>(null) }
    // the item's food: from the catalog (the user's edits and hidden foods included); an item eaten off the catalog has none
    val itemFood by produceState<Food?>(null, editingItem) {
        val i = editingItem
        value = if (i == null) null else repo.foods(includeHidden = true).firstOrNull { f -> (i.foodKey != null && f.key == i.foodKey) || (i.foodKey == null && i.userFoodId != null && f.userFoodId == i.userFoodId) }
        if (i != null && value == null) { whisper = "Bu kalem katalogda değil: silip yeniden ekleyebilirsin"; editingItem = null }
    }
    LaunchedEffect(Unit) {
        if (id == 0L) { id = repo.addPastSession(trackerId, start, end); created = true }
        else repo.getSleeps(trackerId).firstOrNull { it.id == id }?.let { s -> s.bedAt?.let { start = it }; s.wakeAt?.let { end = it }; note = s.note }
    }
    // null until the items first arrive, so a meal that has items never draws its empty state
    val loadedItems by (if (id == 0L) flowOf(emptyList()) else repo.observeMealItems(id)).collectAsState(initial = null)
    val items = loadedItems.orEmpty()
    // leaving a new meal without items or saving removes it
    val leave = {
        if (created && !saved && items.isEmpty()) scope.launch { repo.deleteSession(id) }
        onBack()
    }
    BackHandler { leave() }
    val days = remember { (0 until 30).map { now.toLocalDate().minusDays(29L - it) } }
    Page(
        title = if (sessionId == 0L) "Yemek ekle" else "Yemek", subtitle = if (sessionId == 0L) "Yendikten sonra da girilebilir" else Tr.dayMonth(start.toLocalDate()),
        onBack = leave,
        overlay = {
            OffCatalogSheet(offCatalog, id, onClose = { offCatalog = false }, onMessage = { whisper = it })
            FoodItemSheet(itemFood, id, onClose = { editingItem = null }, onAdded = { whisper = "Kalem güncellendi"; editingItem = null }, editing = editingItem, onRejected = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            DateTimeField("Başlangıç", start, { start = it }, days, openField == "start") { openField = if (openField == "start") null else "start" }
            DateTimeField("Bitiş", end, { end = it }, days, openField == "end") { openField = if (openField == "end") null else "end" }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Ne yendi", Modifier.weight(1f))
                Text("${items.size} kalem", style = style("rowMeta", IzColor.textFaint))
            }
            if (loadedItems?.isEmpty() == true) Text("Henüz kalem yok.", style = style("note", IzColor.textDim), modifier = Modifier.padding(vertical = 12.dp))
            for (i in items) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        RecordRow(title = i.name, meta = itemLine(i, repo.catalog::unitName), trailing = "${Tr.number(i.kcal, 0)} kcal",
                            marker = { StarMarker(mealColor, mealColor.copy(alpha = 0.4f)) }, onClick = { feedback.moment("open"); editingItem = i })
                    }
                    IconTap(onClick = { scope.launch { repo.deleteMealItem(i.id); feedback.moment("delete") } }, description = "${i.name} kalemini sil") { Text("×", style = style("rowTitle", IzColor.textDim)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("Toplam", style = style("rowTitle"), modifier = Modifier.weight(1f))
                Text("≈ ${Tr.number(items.sumOf { it.kcal }, 0)} kcal", style = style("rowTitle"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                Pill("Katalogdan ekle", main = true, color = mealColor, onClick = { feedback.moment("open"); if (id != 0L) onPick(id) })
                Pill("Katalogda yok", onClick = { feedback.moment("open"); offCatalog = true })
            }
            NoteField(note, { note = it }, multiline = true, maxChars = repo.config.bridgeNoteMaxChars)
            Spacer(Modifier.height(16.dp))
            WideButton("Kaydet", color = mealColor, onClick = {
                if (!end.isAfter(start)) { feedback.moment("reject"); whisper = "Bitiş başlangıçtan sonra olmalı."; return@WideButton }
                scope.launch {
                    repo.updateSession(id, start, end, note)
                    saved = true; feedback.moment("save"); onBack()
                }
            })
            if (sessionId != 0L) {
                Spacer(Modifier.height(8.dp))
                WideButton("Sil", kind = ButtonKind.Danger, onClick = { scope.launch { repo.deleteSession(id); feedback.moment("delete"); onBack() } })
            }
        }
    }
}

/** "Katalogda olmayan yemek" (off_catalog): name, unit, quantity, the user's kcal estimate; optionally into the user's catalog. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.OffCatalogSheet(visible: Boolean, sessionId: Long, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    var name by remember(visible) { mutableStateOf("") }
    var unit by remember(visible) { mutableStateOf("tabak") }
    var qty by remember(visible) { mutableDoubleStateOf(1.0) }
    var kcal by remember(visible) { mutableStateOf("") }
    var keep by remember(visible) { mutableStateOf(false) }
    IzSheet(visible, onDismiss = onClose, title = "Katalogda olmayan yemek") {
        Text("Kalori senin tahminin", style = style("rowMeta", IzColor.textDim))
        NumberlessField(name, { name = it }, "Ad", "örnek: teyzemin sarması")
        Text("Birim", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in listOf("tabak", "kase", "su_bardagi", "buyuk_tabak", "adet", "dilim", "yemek_kasigi")) Chip(repo.catalog.unitName(k).lowercase(), k == unit) { unit = k }
        }
        Stepper(qty) { qty = it }
        Text("Tahmini kalori (bu miktarın)", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        NumberBox(kcal, { kcal = it }, "Tahmini kalori", "kcal", Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Kataloğuma da ekle", style = style("rowTitle"), modifier = Modifier.weight(1f))
            IzSwitch(keep, { keep = it }, "Kataloğuma da ekle")
        }
        Spacer(Modifier.height(16.dp))
        WideButton("Ekle", color = mealColor, onClick = {
            val k = parseNumber(kcal)
            if (name.isBlank() || k == null || k <= 0 || sessionId == 0L) { feedback.moment("reject"); onMessage("Ad ve kalori gerekli"); return@WideButton }
            scope.launch {
                val perUnit = k / qty
                val units = listOf(FoodUnit(unit, null, perUnit, true))
                val food = if (keep) {
                    repo.saveUserFood(null, name, "benim", null, emptyList(), units)
                    repo.foods().firstOrNull { it.key == null && it.name == name.trim() }
                } else null
                val f = food ?: Food(null, null, name.trim(), emptyList(), "benim", null, units, true, null, false, false)
                val added = repo.addMealItem(sessionId, f, unit, qty)
                if (added == null) { feedback.moment("reject"); onMessage("Değerlerden biri aralık dışında") }
                else { feedback.moment("save"); onMessage("${f.name} eklendi"); onClose() }
            }
        })
    }
}

/** Quantity −/+ in steps of 0,25 and +1 (0,25-20; tracking.md section 1 "Yemek"). */
@Composable
internal fun Stepper(value: Double, onChange: (Double) -> Unit) {
    val feedback = LocalFeedback.current
    Text("Miktar", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconTap(onClick = { feedback.moment("tick"); onChange((value - 0.25).coerceAtLeast(0.25)) }, description = "Miktar, azalt") { Text("−", style = style("heroValue")) }
        Text(quantityText(value), style = style("heroValue"))
        IconTap(onClick = { feedback.moment("tick"); onChange((value + 0.25).coerceAtMost(20.0)) }, description = "Miktar, artır") { Text("+", style = style("heroValue")) }
        IconTap(onClick = { feedback.moment("tick"); onChange((value + 1).coerceAtMost(20.0)) }, description = "Miktar, bir artır") { Text("+1", style = style("rowTitle")) }
    }
}

/**
 * Choosing from the catalog (food_pick, food_search): a search that ignores Turkish letters and knows synonyms,
 * the favourites while it is empty, then every food; a food opens its unit and quantity (food_item).
 */
@Composable
fun FoodPickPage(sessionId: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    var query by remember { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf<Food?>(null) }
    var whisper by remember { mutableStateOf<String?>(null) }
    val found by produceState(emptyList<Food>(), query) { value = repo.searchFoods(query, LocalDateTime.now()) }
    val all by produceState(emptyList<Food>(), Unit) { value = repo.foods() }
    val names = remember { repo.catalog.categories.associate { it.key to it.name } }
    val order = remember { repo.catalog.categories.associate { it.key to it.order } }
    val shown: (Food) -> Boolean = { inCategory(it, category) }
    Page(
        title = "Katalog", subtitle = "Örnek değerler", onBack = onBack,
        overlay = {
            FoodItemSheet(picked, sessionId, onClose = { picked = null }, onAdded = { whisper = "$it eklendi"; picked = null }, onRejected = { whisper = it })
            Whisper(whisper, onDismiss = { whisper = null })
        },
    ) {
        Column {
            NumberlessField(query, { query = it }, "Yemek ara", "Yemek ara: makarna, çay, spagetti…")
            Spacer(Modifier.height(10.dp))
            CategoryChips(category) { category = it }
            LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                if (query.isBlank()) {
                    val fav = found.filter(shown)
                    if (fav.isNotEmpty()) item("fav") { DayHeader("Sık kullanılanlar") }
                    items(fav, key = { "f" + (it.key ?: "u${it.userFoodId}") }) { f -> FoodRow(f, names, repo.catalog::unitName) { picked = f } }
                    item("all") { DayHeader("Bütün yemekler") }
                    items(all.filter(shown).sortedWith(catalogOrder(order)), key = { "a" + (it.key ?: "u${it.userFoodId}") }) { f ->
                        FoodRow(f, names, repo.catalog::unitName) { picked = f }
                    }
                } else items(found.filter(shown), key = { "s" + (it.key ?: "u${it.userFoodId}") }) { f ->
                    // why a food matched: its synonym, when the name itself does not contain the query
                    val q = FoodSearch.fold(query)
                    val alias = f.aliases.firstOrNull { a -> FoodSearch.fold(a).contains(q) }?.takeIf { !FoodSearch.fold(f.name).contains(q) }
                    FoodRow(f, names, repo.catalog::unitName, alias) { picked = f }
                }
            }
        }
    }
}

@Composable
private fun FoodRow(f: Food, names: Map<String, String>, unitName: (String) -> String, alias: String? = null, onClick: () -> Unit) {
    RecordRow(
        title = f.name + if (f.edited) "  düzenlendi" else "",
        meta = foodLine(f, names[f.category] ?: f.category, unitName) + (alias?.let { " · eşanlam: $it" } ?: ""),
        trailing = null, marker = { StarMarker(mealColor, mealColor.copy(alpha = 0.4f)) }, onClick = onClick,
    )
}

/** Unit and quantity of a food (food_item): units, −/+, grams if weighed, "1,25 tabak makarna = 400 g = 632 kcal", Ekle. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.FoodItemSheet(food: Food?, sessionId: Long, onClose: () -> Unit, onAdded: (String) -> Unit, editing: MealItem? = null, onRejected: (String) -> Unit = {}) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    // an item being corrected starts from its own unit, quantity and written grams
    var unit by remember(food, editing) { mutableStateOf(editing?.unit ?: food?.defaultUnit?.unit ?: "") }
    var qty by remember(food, editing) { mutableDoubleStateOf(editing?.quantity ?: 1.0) }
    var grams by remember(food, editing) { mutableStateOf(editing?.takeIf { it.gramsEdited }?.grams?.let { Tr.number(it, 0) }.orEmpty()) }
    LaunchedEffect(food) { if (food != null && editing == null) { val (u, q) = repo.proposedQuantity(food); unit = u; qty = q } }
    IzSheet(food != null, onDismiss = onClose, title = if (editing != null) "Kalemi düzenle" else food?.name) {
        val f = food ?: return@IzSheet
        Text(listOfNotNull(repo.catalog.categories.firstOrNull { it.key == f.category }?.name, if (f.edited) "senin düzenlemen" else null, if (f.estimated) "tahmini değer" else "örnek değer").joinToString(" · "), style = style("rowMeta", IzColor.textDim))
        Text("Birim", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (u in f.units) Chip(repo.catalog.unitName(u.unit).lowercase(), u.unit == unit) { unit = u.unit }
        }
        Stepper(qty) { qty = it }
        Text("Gram (isteğe bağlı, tartıldıysa)", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        NumberBox(grams, { grams = it }, "Gram", "boş: birimden hesaplanır", Modifier.fillMaxWidth())
        val line = MealCalc.line(f, unit, qty, parseNumber(grams))
        Text(
            when (line) {
                is MealCalc.Ok -> "${quantityText(qty)} ${repo.catalog.unitName(unit).lowercase()} ${f.name.lowercase()}" +
                    (line.line.grams?.let { " = ${Tr.number(it, 0)} g" } ?: "") + " = ${Tr.number(line.line.kcal, 0)} kcal"
                is MealCalc.Invalid -> line.reason
            },
            style = style("rowTitle"), modifier = Modifier.padding(vertical = 14.dp),
        )
        WideButton(if (editing != null) "Kaydet" else "Ekle", color = mealColor, onClick = {
            scope.launch {
                val done = if (editing != null) repo.updateMealItem(editing.id, unit, qty, parseNumber(grams)) else repo.addMealItem(sessionId, f, unit, qty, parseNumber(grams))
                if (done == null) { feedback.moment("reject"); onRejected("Değerlerden biri aralık dışında") } else { feedback.moment("save"); onAdded(f.name) }
            }
        })
    }
}
