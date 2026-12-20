package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Reading, changing and deleting meal items and the day's calories (architecture/tracking.md section 1, "Yemek",
 * "Hesap kuralı"): a change goes through the same calorie rule as adding.
 */
@RunWith(AndroidJUnit4::class)
class MealItemEditTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(ctx.assets.open("foods.json").bufferedReader().readText()))
        repo.seedIfEmpty(); repo.ensureBuiltins()
    }

    @After fun close() = db.close()

    private suspend fun meal(start: LocalDateTime): Long =
        repo.addPastSession(repo.allTrackers().single { it.builtinKey == "meal" }.id, start, start.plusMinutes(20))
    private suspend fun food(key: String) = repo.foods().single { it.key == key }

    @Test fun anItemIsChangedWithTheCalorieRuleAndAnOutOfRangeChangeIsRefused(): Unit = runBlocking {
        val m = meal(LocalDateTime.of(2026, 12, 17, 12, 30))
        val item = repo.addMealItem(m, food("makarna"), "tabak", 3.0)!!
        assertEquals(listOf(item), repo.mealItems(m))
        assertEquals(listOf(item), repo.observeMealItems(m).first())
        val changed = repo.updateMealItem(item.id, "tabak", 2.0)!!
        assertEquals("2 tabak = 314 g, 158 kcal/100 g", 496.1, changed.kcal, 1e-9)
        assertEquals(314.0, changed.grams!!, 1e-9)
        assertEquals(changed, repo.mealItems(m).single())
        assertNull("quantity outside 0,25-20", repo.updateMealItem(item.id, "tabak", 25.0))
        assertNull("not a unit of the food", repo.updateMealItem(item.id, "kepçe_yok", 1.0))
        assertEquals("unchanged after a refusal", changed, repo.mealItems(m).single())
        val written = repo.updateMealItem(item.id, "tabak", 1.0, grams = 200.0)!!
        assertTrue(written.gramsEdited); assertEquals(316.0, written.kcal, 1e-9)
        assertNull(repo.updateMealItem(9999, "tabak", 1.0))
    }

    @Test fun anItemIsDeleted(): Unit = runBlocking {
        val m = meal(LocalDateTime.of(2026, 12, 17, 12, 30))
        val a = repo.addMealItem(m, food("makarna"), "tabak", 1.0)!!
        val b = repo.addMealItem(m, food("ayran"), "su_bardagi", 1.0)!!
        assertTrue(repo.deleteMealItem(a.id))
        assertEquals(listOf(b.id), repo.mealItems(m).map { it.id })
        assertFalse(repo.deleteMealItem(a.id))
    }

    @Test fun theDaysCaloriesAddUpItsMealsAndADayWithoutAMealIsAbsent(): Unit = runBlocking {
        val lunch = meal(LocalDateTime.of(2026, 12, 17, 12, 30))
        val dinner = meal(LocalDateTime.of(2026, 12, 17, 19, 0))
        val next = meal(LocalDateTime.of(2026, 12, 18, 9, 0))
        repo.addMealItem(lunch, food("makarna"), "tabak", 3.0)       // 744.2
        repo.addMealItem(dinner, food("ayran"), "su_bardagi", 1.0)   // 207 g · 30.5 / 100 = 63.1
        repo.addMealItem(next, food("makarna"), "tabak", 1.0)        // 248.1
        val days = repo.mealKcalByDay(LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 18))
        assertEquals(setOf(LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18)), days.keys)
        assertEquals(807.3, days[LocalDate.of(2026, 12, 17)]!!, 1e-9)
        assertEquals(248.1, days[LocalDate.of(2026, 12, 18)]!!, 1e-9)
        assertEquals(setOf(LocalDate.of(2026, 12, 18)), repo.mealKcalByDay(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 20)).keys)
    }
}
