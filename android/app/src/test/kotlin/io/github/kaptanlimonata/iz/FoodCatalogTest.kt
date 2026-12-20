package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.UserFoodSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The food catalog inside the app (architecture/tracking.md section 1 "Yemek"): the shipped foods.json passes the
 * audit and the count criterion; a broken entry is caught; the user's rows (user_foods) edit, hide and add foods.
 */
class FoodCatalogTest {
    private val shipped = File("src/main/assets/foods.json").readText()

    @Test fun `the shipped catalog passes the audit and the count criterion`() {
        val c = FoodCatalog.parse(shipped)
        assertEquals(emptyList<String>(), c.problems)
        assertEquals(1, c.version)
        assertEquals(343, c.foods.size)
        assertEquals(18, c.categories.size)
        assertTrue("at least 18 categories and 300 foods (tracking.md)", c.categories.size >= 18 && c.foods.size >= 300)
        assertEquals(mapOf("fdc" to 179, "ciqual" to 16, "recipe" to 148), c.foods.groupingBy { it.basis!!.substringBefore(':') }.eachCount())
        val pasta = c.foods.single { it.key == "makarna" }
        assertEquals(158.0, pasta.kcalPer100g!!, 0.0)
        assertEquals(FoodUnit("tabak", 157.0, null, true), pasta.units.first { it.default })
        assertTrue("kuskus" in pasta.aliases)
        assertEquals("Tabak", c.unitName("tabak"))
    }

    private fun broken(food: String) = shipped.replaceFirst("\"foods\": [", "\"foods\": [$food,")

    private fun problemsOf(food: String): List<String> = FoodCatalog.parse(broken(food)).problems

    private val good = """{"key":"x","name":"Deneme","aliases":[],"category":"corbalar","kcalPer100g":50.0,"kcalBasis":"fdc:1","estimated":false,
        "units":[{"unit":"kase","grams":200,"gramsBasis":"container:kase","default":true}]}"""

    @Test fun `a well formed extra food passes`() {
        val c = FoodCatalog.parse(broken(good))
        assertEquals(emptyList<String>(), c.problems)
        assertEquals(344, c.foods.size)
    }

    @Test fun `every broken value is caught and the food is left out`() {
        val cases = mapOf(
            "kcal out of 0-900" to good.replace("50.0", "950.0"),
            "no source rule" to good.replace("\"fdc:1\"", "\"usda\""),
            "grams out of 1-2000" to good.replace("\"grams\":200", "\"grams\":0"),
            "no grams rule" to good.replace("container:kase", "guess"),
            "unknown unit" to good.replace("\"unit\":\"kase\"", "\"unit\":\"kova\""),
            "unknown category" to good.replace("corbalar", "uzay"),
            "no default unit" to good.replace("\"default\":true", "\"default\":false"),
            "same folded name as another food" to good.replace("Deneme", "AYRAN"),
            "empty name" to good.replace("Deneme", " "),
        )
        for ((why, food) in cases) {
            val c = FoodCatalog.parse(broken(food))
            assertEquals(why, 1, c.problems.size)
            assertEquals(why, 343, c.foods.size)
        }
    }

    @Test fun `an unreadable file gives no foods and one problem`() {
        val c = FoodCatalog.parse("{")
        assertTrue(c.foods.isEmpty())
        assertEquals(1, c.problems.size)
    }

    private val catalog = FoodCatalog.parse(shipped)

    @Test fun `an edit row replaces the ready food with the user's values`() {
        val edit = UserFoodSpec(
            id = 5, baseKey = "makarna", hidden = false, name = "Makarna", category = "pilav_makarna", kcalPer100g = 160.0,
            aliases = listOf("kuskus", "erişte"), units = listOf(FoodUnit("tabak", 200.0, null, true)),
        )
        val merged = catalog.merged(listOf(edit))
        val pasta = merged.single { it.key == "makarna" }
        assertEquals(5L, pasta.userFoodId)
        assertEquals(160.0, pasta.kcalPer100g!!, 0.0)
        assertEquals(listOf(FoodUnit("tabak", 200.0, null, true)), pasta.units)
        assertTrue(pasta.edited)
        // the ready value is still known for the edit screen ("varsayılan")
        assertEquals(158.0, catalog.ready("makarna")!!.kcalPer100g!!, 0.0)
        assertEquals(343, merged.size)
    }

    @Test fun `a hidden food is left out, an added food joins, an edit of a removed food stays the user's own`() {
        val hide = UserFoodSpec(id = 1, baseKey = "ayran", hidden = true, name = "Ayran", category = "sut_urunleri", kcalPer100g = 30.5, aliases = emptyList(), units = listOf(FoodUnit("su_bardagi", 207.0, null, true)))
        val added = UserFoodSpec(id = 2, baseKey = null, hidden = false, name = "Annemin çorbası", category = "corbalar", kcalPer100g = null, aliases = listOf("ev çorbası"), units = listOf(FoodUnit("kase", null, 180.0, true)))
        val orphan = UserFoodSpec(id = 3, baseKey = "artik_yok", hidden = false, name = "Eski yemek", category = "corbalar", kcalPer100g = 100.0, aliases = emptyList(), units = listOf(FoodUnit("kase", 250.0, null, true)))
        val merged = catalog.merged(listOf(hide, added, orphan))
        assertNull(merged.firstOrNull { it.key == "ayran" })
        val soup = merged.single { it.userFoodId == 2L }
        assertNull(soup.key); assertFalse(soup.edited)
        assertEquals(180.0, soup.units.single().kcalPerUnit!!, 0.0)
        val old = merged.single { it.userFoodId == 3L }
        assertNull("its ready food is gone: it is the user's own food", old.key)
        assertEquals(343 - 1 + 2, merged.size)
        // hidden foods can be listed to be shown again
        assertEquals(listOf("ayran"), catalog.merged(listOf(hide), includeHidden = true).filter { it.hidden }.map { it.key })
    }

    @Test fun `unit rows of the user's foods are range checked`() {
        val f = FoodCatalog.parseUnits("""[{"unit":"kase","grams":250.0,"default":true},{"unit":"tabak","grams":2500.0},{"unit":"adet","kcalPerUnit":6000.0},{"unit":"dilim","kcalPerUnit":90.0}]""")
        assertEquals(listOf(FoodUnit("kase", 250.0, null, true), FoodUnit("dilim", null, 90.0, false)), f)
        assertEquals("""[{"unit":"kase","grams":250.0,"default":true},{"unit":"dilim","kcalPerUnit":90.0}]""", FoodCatalog.unitsJson(f))
    }

    @Suppress("unused") private fun Food.unit(u: String) = units.first { it.unit == u }
}
