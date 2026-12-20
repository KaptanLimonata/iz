package io.github.kaptanlimonata.iz.ui.meal

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.D
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.style
import kotlinx.coroutines.launch

/** The meal field's colour (tokens: meal). */
internal val mealColor get() = IzFields.all.getValue("meal").color

/** "Çorbalar · 1 kase = 250 g = 140 kcal" or "… · 58 kcal/100 g": a food's line in a list. */
internal fun foodLine(food: Food, categoryName: String, unitName: (String) -> String): String {
    val u = food.defaultUnit
    val portion = when {
        u.grams != null && food.kcalPer100g != null -> "1 ${unitName(u.unit).lowercase()} = ${Tr.number(u.grams, 0)} g = ${Tr.number(u.grams * food.kcalPer100g / 100, 0)} kcal"
        u.kcalPerUnit != null -> "1 ${unitName(u.unit).lowercase()} = ${Tr.number(u.kcalPerUnit, 0)} kcal"
        else -> null
    }
    return listOfNotNull(categoryName, portion ?: food.kcalPer100g?.let { "${Tr.number(it, 0)} kcal/100 g" }).joinToString(" · ")
}

/** Whether [f] is in the chip [category]: "" every food, "mine" the user's own and edited foods, else a catalog category. */
internal fun inCategory(f: Food, category: String): Boolean = when (category) {
    "" -> true
    "mine" -> f.key == null || f.edited
    else -> f.category == category
}

/** By the catalog's category order (by [order], unknown categories last), then by name. */
internal fun catalogOrder(order: Map<String, Int>): Comparator<Food> = compareBy({ order[it.category] ?: Int.MAX_VALUE }, { it.name })

/** The category chips of the catalog: "Tümü", "Benim" (the user's own foods), then the catalog's categories in order. */
@Composable
internal fun CategoryChips(selected: String, onSelect: (String) -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val all = listOf("" to "Tümü", "mine" to "Benim") + repo.catalog.categories.map { it.key to it.name }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((key, name) in all) Chip(name, key == selected) { onSelect(key) }
    }
}

@Composable
internal fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val feedback = LocalFeedback.current
    val shape = D.shape("chip")
    Box(
        Modifier.heightIn(min = D.touch("chip")).clip(shape)
            .then(if (on) Modifier.border(1.dp, IzColor.accent, shape) else Modifier.border(1.dp, IzColor.hairline, shape))
            // the chosen chip says so to accessibility (and to a test reading the state, not a timing)
            .selectable(selected = on, role = Role.Tab) { feedback.moment("tick"); onClick() }.padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = style("chip", if (on) IzColor.text else IzColor.textDim)) }
}

/** Settings › Yemek kataloğu (catalog): the foods by category, the user's edits marked; a row opens it, + adds one. */
@Composable
fun CatalogPage(onBack: () -> Unit, onFood: (Food) -> Unit, onNew: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    // the chosen category survives a visit to a food's page and back
    var category by rememberSaveable { mutableStateOf("") }
    // read again each time the page comes back (after an edit)
    var reload by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { reload++; onPauseOrDispose { } }
    val foods by produceState(emptyList<Food>(), reload) { value = repo.foods(includeHidden = true) }
    val names = remember { repo.catalog.categories.associate { it.key to it.name } }
    Page(
        title = "Yemek kataloğu", subtitle = "Örnek katalog · senin eklediklerin ve düzenlediklerin", onBack = onBack,
        actions = { IconTap(onClick = { feedback.moment("open"); onNew() }, description = "Yemek ekle") { Icon(Icons.Filled.Add, null, tint = IzColor.text) } },
    ) {
        Column {
            CategoryChips(category) { category = it }
            val order = remember { repo.catalog.categories.associate { it.key to it.order } }
            val shown = foods.filter { inCategory(it, category) }.sortedWith(catalogOrder(order))
            LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                items(shown, key = { it.key ?: "u${it.userFoodId}" }) { f ->
                    val marks = listOfNotNull(if (f.edited) "düzenlendi" else null, if (f.hidden) "gizli" else null, if (f.key == null) "senin" else null)
                    RecordRow(
                        title = f.name + if (marks.isNotEmpty()) "  ${marks.joinToString(" · ")}" else "",
                        meta = foodLine(f, names[f.category] ?: f.category, repo.catalog::unitName),
                        trailing = null, marker = { StarMarker(mealColor, mealColor.copy(alpha = 0.4f), open = f.hidden) },
                        onClick = { feedback.moment("open"); onFood(f) },
                    )
                }
            }
        }
    }
}

/** One editable unit row: the unit's name and its grams (or kcal per unit). */
private class UnitDraft(val unit: String, value: String, default: Boolean) {
    var value by mutableStateOf(value)
    var default by mutableStateOf(default)
}

/** A small number field labelled for accessibility by [description]. */
@Composable
internal fun NumberBox(value: String, onChange: (String) -> Unit, description: String, placeholder: String, modifier: Modifier = Modifier) {
    val shape = D.shape("input")
    Box(modifier.heightIn(min = 48.dp).clip(shape).border(1.dp, IzColor.hairline, shape).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(placeholder, style = style("input", IzColor.textFaint))
        BasicTextField(
            value, { v -> onChange(v.filter { it.isDigit() || it == ',' || it == '.' }) }, singleLine = true, textStyle = style("input"),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), cursorBrush = SolidColor(IzColor.accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        )
    }
}

/** A typed number with a decimal comma or point; null when it is not one. */
internal fun parseNumber(s: String): Double? = s.replace(',', '.').toDoubleOrNull()

/**
 * Edit a ready food or add one (catalog_edited, catalog_new): name, category, kcal per 100 g or per unit, units
 * with their grams; a ready food shows its catalog values and goes back to them with "Varsayılana dön", or is hidden.
 * The change applies to later items only; earlier meals keep their kcal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodEditPage(food: Food?, onBack: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val ready = food?.key?.let { repo.catalog.ready(it) }
    var name by remember { mutableStateOf(food?.name.orEmpty()) }
    var category by remember { mutableStateOf(food?.category ?: repo.catalog.categories.first().key) }
    var perUnit by remember { mutableStateOf(food != null && food.kcalPer100g == null) }
    var kcal by remember { mutableStateOf(food?.kcalPer100g?.let { Tr.number(it, 0) }.orEmpty()) }
    val units = remember {
        mutableStateListOf<UnitDraft>().apply {
            food?.units?.forEach { u -> add(UnitDraft(u.unit, Tr.number((if (food.kcalPer100g == null) u.kcalPerUnit else u.grams) ?: 0.0, 0), u.default)) }
        }
    }
    var whisper by remember { mutableStateOf<String?>(null) }
    val ownEdit = food != null && food.key == null
    Page(
        title = if (food == null) "Yemek ekle" else food.name,
        subtitle = when { food == null || food.key == null -> "Senin yemeğin"; food.edited -> "Hazır yemek · senin düzenlemen"; else -> "Hazır yemek" },
        onBack = onBack, overlay = { Whisper(whisper, onDismiss = { whisper = null }) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            if (ready != null) {
                Text(
                    "Varsayılan: ${ready.kcalPer100g?.let { "${Tr.number(it, 0)} kcal/100 g" } ?: ""}" +
                        ready.units.joinToString("") { u -> " · ${repo.catalog.unitName(u.unit).lowercase()} ${u.grams?.let { "${Tr.number(it, 0)} g" } ?: ""}" },
                    style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            Label("Ad")
            NumberlessField(name, { name = it }, "Ad", "Yemeğin adı")
            Label("Kategori")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in repo.catalog.categories) Chip(c.name, c.key == category) { category = c.key }
            }
            Label("Kalori")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Chip("100 gramda", !perUnit) { perUnit = false }
                Chip("birim başına", perUnit) { perUnit = true }
            }
            if (!perUnit) NumberBox(kcal, { kcal = it }, "kcal / 100 g", "kcal / 100 g", Modifier.fillMaxWidth())
            Label("Birimler ve porsiyon")
            for (u in units) {
                val un = repo.catalog.unitName(u.unit)
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(un + if (u.default) " (varsayılan)" else "", style = style("rowTitle"), modifier = Modifier.width(150.dp).clickable { units.forEach { it.default = it === u } })
                    NumberBox(u.value, { u.value = it }, "${un.lowercase()} ${if (perUnit) "kcal" else "gram"}", if (perUnit) "kcal" else "gram", Modifier.weight(1f))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (key in listOf("tabak", "buyuk_tabak", "kase", "su_bardagi", "adet", "dilim", "yemek_kasigi").filter { k -> units.none { it.unit == k } }) {
                    Chip("+ ${repo.catalog.unitName(key).lowercase()}", false) { units.add(UnitDraft(key, "", units.isEmpty())) }
                }
            }
            Spacer(Modifier.height(16.dp))
            WideButton("Kaydet", color = mealColor, onClick = {
                val list = units.map { d ->
                    val v = parseNumber(d.value)
                    FoodUnit(d.unit, if (perUnit) null else v, if (perUnit) v else null, d.default)
                }
                scope.launch {
                    val kcal100 = if (perUnit) null else parseNumber(kcal)
                    // the user's own food is updated by its row; a ready food gets (or replaces) the user's edit row
                    val ok: Any? = if (ownEdit) repo.updateUserFood(food!!.userFoodId!!, name, category, kcal100, food.aliases, list)
                                   else repo.saveUserFood(food?.key, name, category, kcal100, food?.aliases.orEmpty(), list)
                    if (ok == null) { feedback.moment("reject"); whisper = "Değerlerden biri aralık dışında ya da eksik" }
                    else { feedback.moment("save"); onBack() }
                }
            })
            Text("Değişiklik yalnız bundan sonraki kayıtlara uygulanır; eski yemeklerin kalorisi değişmez.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp))
            if (food != null && food.key == null && food.userFoodId != null) {
                Spacer(Modifier.height(16.dp))
                WideButton(if (food.hidden) "Yeniden göster" else "Gizle", kind = ButtonKind.Ghost, onClick = { scope.launch { repo.hideUserFood(food.userFoodId, !food.hidden); feedback.moment("save"); onBack() } })
            }
            if (food?.key != null) {
                Spacer(Modifier.height(16.dp))
                if (food.edited) WideButton("Varsayılana dön", kind = ButtonKind.Ghost, onClick = { scope.launch { repo.revertFood(food.key); feedback.moment("back"); onBack() } })
                Spacer(Modifier.height(8.dp))
                WideButton(if (food.hidden) "Yeniden göster" else "Gizle", kind = ButtonKind.Ghost, onClick = { scope.launch { repo.hideFood(food.key, !food.hidden); feedback.moment("save"); onBack() } })
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))

/** A one-line text field labelled for accessibility by [description]. */
@Composable
internal fun NumberlessField(value: String, onChange: (String) -> Unit, description: String, placeholder: String) {
    val shape = D.shape("input")
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).border(1.dp, IzColor.hairline, shape).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(placeholder, style = style("input", IzColor.textFaint))
        BasicTextField(value, onChange, singleLine = true, textStyle = style("input"), cursorBrush = SolidColor(IzColor.accent), modifier = Modifier.fillMaxWidth().semantics { contentDescription = description })
    }
}
