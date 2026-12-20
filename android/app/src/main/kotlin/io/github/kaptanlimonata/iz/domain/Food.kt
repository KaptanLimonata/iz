package io.github.kaptanlimonata.iz.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.Period
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/** Meal numbers of tracking.json (`meal`), architecture/tracking.md section 1 "Yemek". */
data class MealConfig(
    /** A meal added afterwards ends this many minutes after its start (1-180). */
    val defaultMinutes: Int = 20,
    /** Most foods a search returns (5-100). */
    val searchResults: Int = 30,
    /** Items younger than this count for favourites (days, 7-365). */
    val favoriteWindowDays: Int = 90,
    /** An item this old counts half (days, 1-90). */
    val favoriteHalfLifeDays: Int = 14,
    /** Favourites listed while the search is empty (0-50). */
    val favoriteCount: Int = 12,
)

/** One unit of a food: grams per unit (null for a food the user entered with kcal per unit) or kcal per unit. */
data class FoodUnit(val unit: String, val grams: Double?, val kcalPerUnit: Double?, val default: Boolean)

/**
 * A food as the meal entry sees it: a ready catalog food ([key]), possibly edited by the user ([userFoodId] its row), or a
 * food the user added ([key] null). [basis] is the calorie source rule of a ready food (fdc:, ciqual:, recipe:).
 */
data class Food(
    val key: String?,
    val userFoodId: Long?,
    val name: String,
    val aliases: List<String>,
    val category: String,
    val kcalPer100g: Double?,
    val units: List<FoodUnit>,
    val estimated: Boolean,
    val basis: String?,
    val hidden: Boolean,
    val edited: Boolean,
) {
    val defaultUnit: FoodUnit get() = units.firstOrNull { it.default } ?: units.first()
}

/** The user's catalog row (user_foods), an edit of a ready food ([baseKey]) or a food the user added. */
data class UserFoodSpec(
    val id: Long,
    val baseKey: String?,
    val hidden: Boolean,
    val name: String,
    val category: String,
    val kcalPer100g: Double?,
    val aliases: List<String>,
    val units: List<FoodUnit>,
)

data class FoodCategory(val key: String, val name: String, val order: Int)

@Serializable private data class CatalogFile(
    val version: Int,
    val units: Map<String, CatalogUnit>,
    val categories: List<CatalogCategory>,
    val foods: List<CatalogFood>,
)
@Serializable private data class CatalogUnit(val name: String, val kind: String, val ml: Double? = null)
@Serializable private data class CatalogCategory(val key: String, val name: String, val order: Int)
@Serializable private data class CatalogFood(
    val key: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val category: String,
    val kcalPer100g: Double,
    val kcalBasis: String,
    val estimated: Boolean = false,
    val units: List<CatalogFoodUnit>,
)
@Serializable private data class CatalogFoodUnit(val unit: String, val grams: Double, val gramsBasis: String, val default: Boolean = false)
@Serializable private data class UnitRow(val unit: String, val grams: Double? = null, val kcalPerUnit: Double? = null, val default: Boolean = false)

/**
 * The ready catalog (assets/foods.json, written by tools/catalog) and its audit. Ranges (tracking.md section 1):
 * kcal/100 g 0-900, unit grams 1-2000, container volume 1-1000 ml; every food names its calorie rule (fdc:, ciqual:,
 * recipe:) and every unit its gram rule (fdc_portion:, container:, estimate:); exactly one default unit; known
 * units and categories; no two foods with the same folded name. A food that fails is left out and reported in [problems].
 */
class FoodCatalog(
    val version: Int,
    val foods: List<Food>,
    val categories: List<FoodCategory>,
    val problems: List<String>,
    private val unitNames: Map<String, String> = emptyMap(),
) {
    private val byKey = foods.associateBy { it.key }

    /** The Turkish name of a unit key; the key itself for a unit the catalog does not know. */
    fun unitName(unit: String): String = unitNames[unit] ?: unit

    /** The ready food as foods.json has it, before the user's edits (the edit screen's "varsayılan"). */
    fun ready(key: String): Food? = byKey[key]

    /**
     * The catalog the meal entry offers: a row whose [UserFoodSpec.baseKey] is a ready food replaces it (an edit);
     * a row without one, or whose ready food is gone, is the user's own food. Hidden foods are left out unless asked.
     */
    fun merged(rows: List<UserFoodSpec>, includeHidden: Boolean = false): List<Food> {
        val edits = rows.filter { it.baseKey != null && it.baseKey in byKey }.associateBy { it.baseKey }
        val ready = foods.map { f ->
            val e = edits[f.key] ?: return@map f
            f.copy(userFoodId = e.id, name = e.name, aliases = e.aliases, category = e.category, kcalPer100g = e.kcalPer100g,
                units = e.units, hidden = e.hidden, edited = true)
        }
        val own = rows.filter { it.baseKey == null || it.baseKey !in byKey }.map { r ->
            Food(key = null, userFoodId = r.id, name = r.name, aliases = r.aliases, category = r.category, kcalPer100g = r.kcalPer100g,
                units = r.units, estimated = true, basis = null, hidden = r.hidden, edited = false)
        }
        return (ready + own).filter { includeHidden || !it.hidden }.filter { it.units.isNotEmpty() }
    }

    companion object {
        /** No catalog (tests that do not need one). */
        val EMPTY = FoodCatalog(0, emptyList(), emptyList(), emptyList())
        val KCAL_RANGE = 0.0..900.0
        val GRAMS_RANGE = 1.0..2000.0
        val ML_RANGE = 1.0..1000.0
        val KCAL_PER_UNIT_RANGE = 0.0..5000.0
        private val KCAL_RULES = listOf("fdc:", "ciqual:", "recipe:")
        private val GRAMS_RULES = listOf("fdc_portion:", "container:", "estimate:")
        private val json = Json { ignoreUnknownKeys = true }
        private val unitJson = Json { encodeDefaults = false; explicitNulls = false }

        fun parse(text: String): FoodCatalog {
            val file = try {
                json.decodeFromString(CatalogFile.serializer(), text)
            } catch (e: Exception) {
                return FoodCatalog(0, emptyList(), emptyList(), listOf("foods.json unreadable: ${e.message?.take(120)}"))
            }
            val problems = ArrayList<String>()
            val units = file.units.filter { (k, u) ->
                val ok = u.kind == "piece" || (u.kind == "container" && u.ml != null && u.ml in ML_RANGE)
                if (!ok) problems += "unit $k: kind ${u.kind}, ml ${u.ml}"
                ok
            }
            val categories = file.categories.map { FoodCategory(it.key, it.name, it.order) }.sortedBy { it.order }
            val categoryKeys = categories.map { it.key }.toSet()
            val seenNames = HashMap<String, String>()
            val foods = ArrayList<Food>()
            for (f in file.foods) {
                val why = audit(f, units.keys, categoryKeys)
                    ?: seenNames[FoodSearch.fold(f.name)]?.let { "same folded name as $it" }
                if (why != null) { problems += "food ${f.key}: $why"; continue }
                seenNames[FoodSearch.fold(f.name)] = f.key
                foods += Food(
                    key = f.key, userFoodId = null, name = f.name, aliases = f.aliases, category = f.category, kcalPer100g = f.kcalPer100g,
                    units = f.units.map { FoodUnit(it.unit, it.grams, null, it.default) }, estimated = f.estimated, basis = f.kcalBasis,
                    hidden = false, edited = false,
                )
            }
            return FoodCatalog(file.version, foods, categories, problems, units.mapValues { it.value.name })
        }

        private fun audit(f: CatalogFood, units: Set<String>, categories: Set<String>): String? {
            if (f.key.isBlank()) return "empty key"
            if (f.name.isBlank()) return "empty name"
            if (f.category !in categories) return "unknown category ${f.category}"
            if (f.kcalPer100g !in KCAL_RANGE) return "kcal/100 g ${f.kcalPer100g} outside $KCAL_RANGE"
            if (KCAL_RULES.none { f.kcalBasis.startsWith(it) && f.kcalBasis.length > it.length }) return "calorie rule '${f.kcalBasis}'"
            if (f.units.isEmpty()) return "no units"
            if (f.units.count { it.default } != 1) return "${f.units.count { it.default }} default units"
            for (u in f.units) {
                if (u.unit !in units) return "unknown unit ${u.unit}"
                if (u.grams !in GRAMS_RANGE) return "unit ${u.unit}: grams ${u.grams} outside $GRAMS_RANGE"
                if (GRAMS_RULES.none { u.gramsBasis.startsWith(it) && u.gramsBasis.length > it.length }) return "unit ${u.unit}: gram rule '${u.gramsBasis}'"
            }
            if (f.units.map { it.unit }.toSet().size != f.units.size) return "a unit twice"
            return null
        }

        /** Units of a user_foods row (`unitsJson`); a row outside the ranges is dropped. */
        fun parseUnits(text: String): List<FoodUnit> {
            val rows = runCatching { Json.decodeFromString(ListSerializer(UnitRow.serializer()), text) }.getOrDefault(emptyList())
            return rows.filter { r ->
                r.unit.isNotBlank() && (r.grams == null || r.grams in GRAMS_RANGE) && (r.kcalPerUnit == null || r.kcalPerUnit in KCAL_PER_UNIT_RANGE) &&
                    (r.grams != null || r.kcalPerUnit != null)
            }.map { FoodUnit(it.unit, it.grams, it.kcalPerUnit, it.default) }
        }

        fun unitsJson(units: List<FoodUnit>): String =
            unitJson.encodeToString(ListSerializer(UnitRow.serializer()), units.map { UnitRow(it.unit, it.grams, it.kcalPerUnit, it.default) })
    }
}

/** One meal item's stored values: the calorie rule applied (tracking.md section 1, "Hesap kuralı"). */
data class MealLine(val unit: String, val quantity: Double, val grams: Double?, val kcal: Double, val kcalPer100g: Double?, val gramsEdited: Boolean)

/**
 * Calorie rule: quantity q (0.25-20, steps of 0.25), unit grams g_u, kcal/100 g e → grams = q · g_u, kcal = grams · e / 100
 * (one decimal). Written grams (1-3000) replace q · g_u and mark the item. A food with kcal per unit: kcal = q · kcalPerUnit.
 */
object MealCalc {
    sealed interface Result
    data class Ok(val line: MealLine) : Result
    data class Invalid(val reason: String) : Result

    val QUANTITY_RANGE = 0.25..20.0
    const val QUANTITY_STEP = 0.25
    val WRITTEN_GRAMS_RANGE = 1.0..3000.0

    private fun round1(v: Double) = round(v * 10) / 10

    fun line(food: Food, unit: String, quantity: Double, grams: Double? = null): Result {
        if (quantity !in QUANTITY_RANGE || abs(quantity / QUANTITY_STEP - round(quantity / QUANTITY_STEP)) > 1e-9)
            return Invalid("miktar 0,25-20 arası, 0,25'lik adımlarla")
        val u = food.units.firstOrNull { it.unit == unit } ?: return Invalid("bu yemeğin birimi değil: $unit")
        if (grams != null && grams !in WRITTEN_GRAMS_RANGE) return Invalid("gram 1-3000 arası")
        val e = food.kcalPer100g
        return when {
            e != null && grams != null -> Ok(MealLine(unit, quantity, grams, round1(grams * e / 100), e, true))
            e != null && u.grams != null -> { val g = quantity * u.grams; Ok(MealLine(unit, quantity, g, round1(g * e / 100), e, false)) }
            u.kcalPerUnit != null -> Ok(MealLine(unit, quantity, grams ?: u.grams?.let { quantity * it }, round1(quantity * u.kcalPerUnit), null, grams != null))
            else -> Invalid("bu birimin kalorisi hesaplanamıyor")
        }
    }
}

/** A past meal item for favourites: its food and the start of its session (naive local epoch minutes). */
data class PastItem(val foodKey: String?, val userFoodId: Long?, val sessionStart: Long)

/** The latest item of a food, for the last-quantity default. */
data class LastItem(val unit: String, val quantity: Double, val gramsEdited: Boolean)

/** Search, favourites and the last-quantity default of the meal entry (tracking.md section 1, "Arama"). */
object FoodSearch {
    private val FOLD = mapOf('ç' to 'c', 'ğ' to 'g', 'ı' to 'i', 'ö' to 'o', 'ş' to 's', 'ü' to 'u', 'â' to 'a', 'î' to 'i', 'û' to 'u')
    private val SPACES = Regex("\\s+")

    /** Turkish lower case (I → ı, İ → i), then ç→c ğ→g ı→i ö→o ş→s ü→u â→a î→i û→u, single spaces. */
    fun fold(s: String): String {
        val lower = s.replace('I', 'ı').replace('İ', 'i').lowercase()
        return lower.map { FOLD[it] ?: it }.joinToString("").trim().replace(SPACES, " ")
    }

    /** The identity favourites are counted by: the ready key, else "user:<id>". */
    fun ref(f: Food): String = f.key ?: "user:${f.userFoodId}"
    private fun ref(foodKey: String?, userFoodId: Long?): String? = foodKey ?: userFoodId?.let { "user:$it" }

    /**
     * Every query word must start a word of the name or of one synonym. Classes: 0 the name or a synonym equals the
     * query, 1 the name or a synonym starts with it, 2 a later word does; within a class the frequency score, then the name.
     */
    fun search(foods: List<Food>, query: String, scores: Map<String, Double>, limit: Int): List<Food> {
        val q = fold(query)
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ')
        return foods.asSequence().filter { !it.hidden }.mapNotNull { f ->
            val texts = (listOf(f.name) + f.aliases).map { fold(it) }
            val matching = texts.filter { t -> val tw = t.split(' '); words.all { w -> tw.any { it.startsWith(w) } } }
            if (matching.isEmpty()) null
            else f to when {
                matching.any { it == q } -> 0
                matching.any { it.startsWith(q) } -> 1
                else -> 2
            }
        }.sortedWith(compareBy<Pair<Food, Int>> { it.second }.thenByDescending { scores[ref(it.first)] ?: 0.0 }.thenBy { fold(it.first.name) })
            .take(limit).map { it.first }.toList()
    }

    /** Frequency score of each food: Σ 0.5^(age / half life) over its items of the last window days; not stored. */
    fun scores(items: List<PastItem>, now: Long, cfg: MealConfig): Map<String, Double> {
        val out = HashMap<String, Double>()
        for (i in items) {
            val ageDays = (now - i.sessionStart) / 1440.0
            if (ageDays < 0 || ageDays > cfg.favoriteWindowDays) continue
            val r = ref(i.foodKey, i.userFoodId) ?: continue
            out[r] = (out[r] ?: 0.0) + 0.5.pow(ageDays / cfg.favoriteHalfLifeDays)
        }
        return out
    }

    /** The foods listed while the search box is empty: the highest scores, hidden foods left out. */
    fun favourites(foods: List<Food>, scores: Map<String, Double>, cfg: MealConfig): List<Food> =
        foods.filter { !it.hidden && (scores[ref(it)] ?: 0.0) > 0.0 }
            .sortedWith(compareByDescending<Food> { scores[ref(it)] }.thenBy { fold(it.name) })
            .take(cfg.favoriteCount)

    /**
     * The proposed unit and quantity: the food's latest item; its default unit and 1 when there is none, when
     * its grams were written, or when its unit is no longer one of the food's units.
     */
    fun lastQuantity(food: Food, last: LastItem?): Pair<String, Double> =
        if (last == null || last.gramsEdited || food.units.none { it.unit == last.unit }) food.defaultUnit.unit to 1.0
        else last.unit to last.quantity
}

/** Ranges of "benim bilgilerim" and weight (tracking.md section 1, "Profil ve kilo"); null = valid, otherwise why not. */
object ProfileRules {
    private val EARLIEST = LocalDate.of(1900, 1, 1)
    val HEIGHT_RANGE = 50.0..250.0
    const val HEIGHT_STEP = 0.5
    val WEIGHT_RANGE = 20.0..300.0
    const val WEIGHT_STEP = 0.1

    private fun onStep(v: Double, step: Double) = abs(v / step - round(v / step)) < 1e-6

    fun birthDate(d: LocalDate, today: LocalDate): String? = if (d < EARLIEST || d > today) "doğum tarihi 1900-01-01 ile bugün arası" else null
    fun height(cm: Double): String? = if (cm !in HEIGHT_RANGE || !onStep(cm, HEIGHT_STEP)) "boy 50-250 cm, 0,5'lik adımlarla" else null
    fun weight(kg: Double): String? = if (kg !in WEIGHT_RANGE || !onStep(kg, WEIGHT_STEP)) "kilo 20-300 kg, 0,1'lik adımlarla" else null
    /** Age in whole years, computed on every display, never stored. */
    fun age(birth: LocalDate, today: LocalDate): Int = Period.between(birth, today).years
}
