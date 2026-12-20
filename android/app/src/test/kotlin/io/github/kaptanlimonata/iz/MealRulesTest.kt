package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.FoodSearch
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.LastItem
import io.github.kaptanlimonata.iz.domain.MealCalc
import io.github.kaptanlimonata.iz.domain.MealLine
import io.github.kaptanlimonata.iz.domain.PastItem
import io.github.kaptanlimonata.iz.domain.ProfileRules
import io.github.kaptanlimonata.iz.domain.UserFoodSpec
import io.github.kaptanlimonata.iz.domain.MealConfig
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Meal entry rules of architecture/tracking.md section 1 "Yemek": the calorie rule, search (folding, synonyms,
 * ranking), favourites, the last-quantity default, and the profile and weight ranges.
 */
class MealRulesTest {
    private val catalog = FoodCatalog.parse(File("src/main/assets/foods.json").readText())
    private val foods = catalog.merged(emptyList())
    private fun food(key: String) = foods.single { it.key == key }
    private val cfg = MealConfig()

    // ---------- calorie rule ----------
    @Test fun `grams are quantity times unit grams and kcal follows kcal per 100 g`() {
        // Makarna: 1 tabak = 157 g, 158 kcal/100 g
        assertEquals(MealCalc.Ok(MealLine("tabak", 3.0, 471.0, 744.2, 158.0, false)), MealCalc.line(food("makarna"), "tabak", 3.0))
        assertEquals(MealCalc.Ok(MealLine("tabak", 0.25, 39.25, 62.0, 158.0, false)), MealCalc.line(food("makarna"), "tabak", 0.25))
    }

    @Test fun `written grams replace the unit and mark the item`() {
        assertEquals(MealCalc.Ok(MealLine("tabak", 1.0, 300.0, 474.0, 158.0, true)), MealCalc.line(food("makarna"), "tabak", 1.0, grams = 300.0))
    }

    @Test fun `a food with kcal per unit needs no grams`() {
        val soup = Food(key = null, userFoodId = 2, name = "Annemin çorbası", aliases = emptyList(), category = "corbalar", kcalPer100g = null,
            units = listOf(FoodUnit("kase", null, 180.0, true)), estimated = false, basis = null, hidden = false, edited = false)
        assertEquals(MealCalc.Ok(MealLine("kase", 1.5, null, 270.0, null, false)), MealCalc.line(soup, "kase", 1.5))
    }

    @Test fun `out of range quantity, grams and foreign units are refused`() {
        val pasta = food("makarna")
        for (q in listOf(0.0, 0.2, 0.3, 20.25, -1.0)) assertTrue("q=$q", MealCalc.line(pasta, "tabak", q) is MealCalc.Invalid)
        assertTrue(MealCalc.line(pasta, "tabak", 20.0) is MealCalc.Ok)
        for (g in listOf(0.5, 3000.5)) assertTrue("g=$g", MealCalc.line(pasta, "tabak", 1.0, grams = g) is MealCalc.Invalid)
        assertTrue(MealCalc.line(pasta, "su_bardagi", 1.0) is MealCalc.Invalid)
    }

    // ---------- search ----------
    @Test fun `folding makes corba, çorba and ÇORBA the same`() {
        assertEquals("corba", FoodSearch.fold("ÇORBA"))
        assertEquals("ic pilav", FoodSearch.fold("  İÇ   Pilav "))
        assertEquals("isik", FoodSearch.fold("IŞIK"))
        val a = FoodSearch.search(foods, "corba", emptyMap(), 30).map { it.name }
        assertEquals(a, FoodSearch.search(foods, "çorba", emptyMap(), 30).map { it.name })
        assertEquals(a, FoodSearch.search(foods, "ÇORBA", emptyMap(), 30).map { it.name })
        assertTrue(a.isNotEmpty())
    }

    @Test fun `a synonym finds its food`() {
        assertEquals("Makarna", FoodSearch.search(foods, "spagetti", emptyMap(), 30).first().name)
        assertEquals("Makarna", FoodSearch.search(foods, "kusk", emptyMap(), 30).first().name)
    }

    @Test fun `every query word must start a word, exact names first, then name prefixes, then word prefixes`() {
        // no food is named "mercimek"; a name or synonym starting with it comes before a later word starting with it
        assertEquals(
            listOf("Mercimek çorbası", "Yeşil mercimek yemeği", "Haşlanmış mercimek", "Kıymalı mercimek yemeği"),
            FoodSearch.search(foods, "mercimek", emptyMap(), 30).map { it.name },
        )
        assertEquals("Makarna", FoodSearch.search(foods, "makarna", emptyMap(), 30).first().name)
        assertTrue(FoodSearch.search(foods, "orba", emptyMap(), 30).isEmpty())   // inside a word is not a match
        assertEquals(listOf("Mercimek çorbası"), FoodSearch.search(foods, "corba merc", emptyMap(), 30).map { it.name })
        assertEquals(emptyList<String>(), FoodSearch.search(foods, "corba makarna", emptyMap(), 30).map { it.name })
    }

    @Test fun `within a class the frequency score orders, then the name, and the result count is capped`() {
        val soups = FoodSearch.search(foods, "corba", emptyMap(), 100)
        val pick = soups.last()
        val ranked = FoodSearch.search(foods, "corba", mapOf(FoodSearch.ref(pick) to 3.0), 100)
        assertEquals(pick.name, ranked.first().name)
        assertEquals(5, FoodSearch.search(foods, "corba", emptyMap(), 5).size)
    }

    // ---------- favourites ----------
    @Test fun `favourites weigh frequency and recency with the half life`() {
        val now = 30_000_000L
        val day = 1440L
        val items = listOf(
            PastItem("makarna", null, now - 1 * day), PastItem("makarna", null, now - 2 * day), PastItem("makarna", null, now - 60 * day),
            PastItem("ayran", null, now - 0 * day),
            PastItem(null, 7L, now - 14 * day),                  // one half life: 0.5
            PastItem("menemen", null, now - 100 * day),           // outside the 90-day window
        )
        val scores = FoodSearch.scores(items, now, cfg)
        assertEquals(1.0, scores["ayran"]!!, 1e-9)
        assertEquals(0.5, scores["user:7"]!!, 1e-9)
        assertEquals(Math.pow(0.5, 1 / 14.0) + Math.pow(0.5, 2 / 14.0) + Math.pow(0.5, 60 / 14.0), scores["makarna"]!!, 1e-9)
        assertNull(scores["menemen"])
        val user7 = Food(key = null, userFoodId = 7, name = "Benim tostum", aliases = emptyList(), category = "ayakustu", kcalPer100g = 250.0,
            units = listOf(FoodUnit("adet", 120.0, null, true)), estimated = false, basis = null, hidden = false, edited = false)
        val fav = FoodSearch.favourites(foods + user7, scores, cfg.copy(favoriteCount = 2))
        assertEquals(listOf("Makarna", "Ayran"), fav.map { it.name })
        assertEquals(listOf("Makarna", "Ayran", "Benim tostum"), FoodSearch.favourites(foods + user7, scores, cfg).map { it.name })
        assertTrue(FoodSearch.favourites(foods, scores, cfg.copy(favoriteCount = 0)).isEmpty())
    }

    @Test fun `a hidden food is not a favourite`() {
        val hidden = catalog.merged(listOf(UserFoodSpec(1, "ayran", true, "Ayran", "sut_urunleri", 30.5, emptyList(), listOf(FoodUnit("su_bardagi", 207.0, null, true)))))
        assertEquals(listOf("Makarna"), FoodSearch.favourites(hidden, mapOf("ayran" to 9.0, "makarna" to 1.0), cfg).map { it.name })
    }

    // ---------- last quantity ----------
    @Test fun `the last item's unit and quantity are proposed`() {
        val pasta = food("makarna")
        assertEquals("tabak" to 3.0, FoodSearch.lastQuantity(pasta, LastItem("tabak", 3.0, false)))
        assertEquals("kase" to 1.5, FoodSearch.lastQuantity(pasta, LastItem("kase", 1.5, false)))
    }

    @Test fun `without a usable last item the default unit and 1`() {
        val pasta = food("makarna")
        assertEquals("tabak" to 1.0, FoodSearch.lastQuantity(pasta, null))
        assertEquals("tabak" to 1.0, FoodSearch.lastQuantity(pasta, LastItem("tabak", 2.0, true)))       // grams were written
        assertEquals("tabak" to 1.0, FoodSearch.lastQuantity(pasta, LastItem("dilim", 2.0, false)))      // unit no longer offered
    }

    // ---------- meal numbers ----------
    @Test fun `meal numbers are read from tracking json with their ranges`() {
        val shipped = TrackingConfig.parse(File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(MealConfig(defaultMinutes = 20, searchResults = 30, favoriteWindowDays = 90, favoriteHalfLifeDays = 14, favoriteCount = 12), shipped.meal)
        val log = ArrayList<String>()
        val c = TrackingConfig.parse("""{"meal":{"defaultMinutes":0,"searchResults":101,"favoriteWindowDays":6,"favoriteHalfLifeDays":91,"favoriteCount":51}}""") { log += it }
        assertEquals(MealConfig(), c.meal)
        assertEquals(5, log.size)
    }

    // ---------- profile and weight ----------
    @Test fun `profile and weight ranges`() {
        val today = LocalDate.of(2026, 12, 17)
        assertNull(ProfileRules.birthDate(LocalDate.of(1900, 1, 1), today))
        assertNull(ProfileRules.birthDate(today, today))
        assertTrue(ProfileRules.birthDate(LocalDate.of(1899, 12, 31), today) != null)
        assertTrue(ProfileRules.birthDate(today.plusDays(1), today) != null)
        for (h in listOf(50.0, 180.5, 250.0)) assertNull("h=$h", ProfileRules.height(h))
        for (h in listOf(49.5, 250.5, 180.2)) assertTrue("h=$h", ProfileRules.height(h) != null)
        for (w in listOf(20.0, 68.6, 300.0)) assertNull("w=$w", ProfileRules.weight(w))
        for (w in listOf(19.9, 300.1, 68.65)) assertTrue("w=$w", ProfileRules.weight(w) != null)
        assertEquals(25, ProfileRules.age(LocalDate.of(2000, 12, 18), today))
        assertEquals(26, ProfileRules.age(LocalDate.of(2000, 12, 17), today))
    }
}
