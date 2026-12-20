package io.github.kaptanlimonata.iz.data.repo

import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.data.db.UserFood
import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.FoodSearch
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.LastItem
import io.github.kaptanlimonata.iz.domain.MealCalc
import io.github.kaptanlimonata.iz.domain.PastItem
import io.github.kaptanlimonata.iz.domain.UserFoodSpec
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalDateTime

/** The food catalog with the user's rows, and meal items. [IzRepository] exposes these; see its KDoc for the rules. */
internal class FoodRecords(private val db: IzDatabase, private val config: TrackingConfig, private val catalog: FoodCatalog) {

    private suspend fun userFoodSpecs(): List<UserFoodSpec> = db.userFoodDao().getAll().map { it.toSpec() }

    suspend fun foods(includeHidden: Boolean): List<Food> = catalog.merged(userFoodSpecs(), includeHidden)

    suspend fun searchFoods(query: String, now: LocalDateTime): List<Food> {
        val cfg = config.meal
        val n = now.toEpochMinutes()
        val items = db.mealItemDao().withStartSince(n - cfg.favoriteWindowDays * MINUTES_PER_DAY)
            .map { PastItem(it.item.foodKey, it.item.userFoodId, it.sessionStart) }
        val scores = FoodSearch.scores(items, n, cfg)
        val all = foods(includeHidden = false)
        return if (query.isBlank()) FoodSearch.favourites(all, scores, cfg) else FoodSearch.search(all, query, scores, cfg.searchResults)
    }

    suspend fun proposedQuantity(food: Food): Pair<String, Double> {
        val last = db.mealItemDao().latestOf(food.key, if (food.key == null) food.userFoodId else null)?.item
        return FoodSearch.lastQuantity(food, last?.let { LastItem(it.unit, it.quantity, it.gramsEdited) })
    }

    suspend fun addMealItem(sessionId: Long, food: Food, unit: String, quantity: Double, grams: Double?, addedBy: String): MealItem? {
        val line = (MealCalc.line(food, unit, quantity, grams) as? MealCalc.Ok)?.line ?: return null
        val item = MealItem(
            sessionId = sessionId, position = db.mealItemDao().forSession(sessionId).size, foodKey = food.key, userFoodId = food.userFoodId,
            name = food.name, unit = line.unit, quantity = line.quantity, grams = line.grams, kcal = line.kcal, kcalPer100g = line.kcalPer100g,
            gramsEdited = line.gramsEdited, catalogVersion = if (food.key != null) catalog.version else null, addedBy = addedBy,
        )
        return item.copy(id = db.mealItemDao().insert(item))
    }

    suspend fun updateMealItem(id: Long, unit: String, quantity: Double, grams: Double?): MealItem? {
        val old = db.mealItemDao().get(id) ?: return null
        val food = foods(includeHidden = true).firstOrNull { f ->
            (old.foodKey != null && f.key == old.foodKey) || (old.foodKey == null && old.userFoodId != null && f.userFoodId == old.userFoodId)
        } ?: return null
        val line = (MealCalc.line(food, unit, quantity, grams) as? MealCalc.Ok)?.line ?: return null
        val item = old.copy(unit = line.unit, quantity = line.quantity, grams = line.grams, kcal = line.kcal, kcalPer100g = line.kcalPer100g,
            gramsEdited = line.gramsEdited, catalogVersion = if (food.key != null) catalog.version else old.catalogVersion, updatedAt = System.currentTimeMillis())
        db.mealItemDao().update(item)
        return item
    }

    fun observeMealItems(sessionId: Long): Flow<List<MealItem>> = db.mealItemDao().observeForSession(sessionId)

    suspend fun mealItems(sessionId: Long): List<MealItem> = db.mealItemDao().forSession(sessionId)

    suspend fun deleteMealItem(id: Long): Boolean = db.mealItemDao().get(id)?.let { db.mealItemDao().delete(it); true } ?: false

    suspend fun mealKcalByDay(from: LocalDate, to: LocalDate): Map<LocalDate, Double> =
        db.mealItemDao().withStartSince(from.atStartOfDay().toEpochMinutes()).groupBy { it.sessionStart.toLocalDateTimeFromMinutes().toLocalDate() }
            .filterKeys { !it.isAfter(to) }.mapValues { (_, v) -> Math.round(v.sumOf { it.item.kcal } * 10) / 10.0 }.toSortedMap()

    suspend fun saveUserFood(
        baseKey: String?, name: String, category: String, kcalPer100g: Double?, aliases: List<String>, units: List<FoodUnit>,
        hidden: Boolean, addedBy: String,
    ): Long? {
        if (!validUserFood(name, category, kcalPer100g, units)) return null
        val row = UserFood(baseKey = baseKey, hidden = hidden, name = name.trim(), category = category, kcalPer100g = kcalPer100g,
            aliases = cleanAliases(aliases).joinToString(","), unitsJson = FoodCatalog.unitsJson(units), addedBy = addedBy)
        val old = baseKey?.let { db.userFoodDao().forBase(it) }
        return if (old == null) db.userFoodDao().insert(row) else { db.userFoodDao().update(row.copy(id = old.id)); old.id }
    }

    suspend fun updateUserFood(id: Long, name: String, category: String, kcalPer100g: Double?, aliases: List<String>, units: List<FoodUnit>): UserFood? {
        val old = db.userFoodDao().get(id) ?: return null
        if (!validUserFood(name, category, kcalPer100g, units)) return null
        val row = old.copy(name = name.trim(), category = category, kcalPer100g = kcalPer100g, aliases = cleanAliases(aliases).joinToString(","),
            unitsJson = FoodCatalog.unitsJson(units), updatedAt = System.currentTimeMillis())
        db.userFoodDao().update(row)
        return row
    }

    suspend fun hideFood(key: String, hidden: Boolean) {
        val old = db.userFoodDao().forBase(key)
        if (old != null) { db.userFoodDao().update(old.copy(hidden = hidden, updatedAt = System.currentTimeMillis())); return }
        if (!hidden) return
        val f = catalog.ready(key) ?: return
        db.userFoodDao().insert(UserFood(baseKey = key, hidden = true, name = f.name, category = f.category, kcalPer100g = f.kcalPer100g,
            aliases = f.aliases.joinToString(","), unitsJson = FoodCatalog.unitsJson(f.units)))
    }

    suspend fun hideUserFood(id: Long, hidden: Boolean): Boolean {
        val old = db.userFoodDao().get(id) ?: return false
        db.userFoodDao().update(old.copy(hidden = hidden, updatedAt = System.currentTimeMillis()))
        return true
    }

    suspend fun revertFood(key: String) { db.userFoodDao().forBase(key)?.let { db.userFoodDao().delete(it) } }

    /** Commas separate aliases in the stored column, so an alias containing one is dropped. */
    private fun cleanAliases(aliases: List<String>) = aliases.map { it.trim() }.filter { it.isNotEmpty() && ',' !in it }

    /** Name and category, kcal/100 g range, exactly one default unit, every unit parseable and computable. */
    private fun validUserFood(name: String, category: String, kcalPer100g: Double?, units: List<FoodUnit>): Boolean =
        name.isNotBlank() && category.isNotBlank() &&
            (kcalPer100g == null || kcalPer100g in FoodCatalog.KCAL_RANGE) &&
            units.isNotEmpty() && units.count { it.default } == 1 &&
            FoodCatalog.parseUnits(FoodCatalog.unitsJson(units)).size == units.size &&
            units.all { (kcalPer100g != null && it.grams != null) || it.kcalPerUnit != null }

    private fun UserFood.toSpec() = UserFoodSpec(id, baseKey, hidden, name, category, kcalPer100g,
        aliases.split(',').map { it.trim() }.filter { it.isNotEmpty() }, FoodCatalog.parseUnits(unitsJson))

    private companion object {
        const val MINUTES_PER_DAY = 1440L
    }
}
