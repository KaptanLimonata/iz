package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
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
import java.time.LocalDateTime

/**
 * The user's own food is edited with saveUserFood's checks and hidden, never
 * deleted (past items keep their name and calories); water and weight records are read as they change, edited
 * within their ranges and deleted.
 */
@RunWith(AndroidJUnit4::class)
class UserFoodInstantEditTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val slice = listOf(FoodUnit("dilim", 120.0, null, true))

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(ctx.assets.open("foods.json").bufferedReader().readText()))
        repo.seedIfEmpty(); repo.ensureBuiltins()
    }

    @After fun close() = db.close()

    private suspend fun own() = repo.foods(includeHidden = true).single { it.name == "Annemin böreği" || it.name == "Annemin ıspanaklı böreği" }

    @Test fun ownFoodIsEditedWithTheSameChecks(): Unit = runBlocking {
        val id = repo.saveUserFood(null, "Annemin böreği", "hamur_isi", 280.0, listOf("börek"), slice)!!
        val changed = repo.updateUserFood(id, "Annemin ıspanaklı böreği", "hamur_isi", 250.0, listOf("börek", "ıspanaklı"), slice)!!
        assertEquals("Annemin ıspanaklı böreği", changed.name); assertEquals(250.0, changed.kcalPer100g!!, 0.0)
        assertEquals(250.0, own().kcalPer100g!!, 0.0)
        assertNull("kcal outside 0-900", repo.updateUserFood(id, "X", "hamur_isi", 1000.0, emptyList(), slice))
        assertNull("no default unit", repo.updateUserFood(id, "X", "hamur_isi", 250.0, emptyList(), listOf(FoodUnit("dilim", 120.0, null, false))))
        assertNull("blank name", repo.updateUserFood(id, " ", "hamur_isi", 250.0, emptyList(), slice))
        assertEquals("unchanged after refusals", "Annemin ıspanaklı böreği", own().name)
        assertNull("no such food", repo.updateUserFood(99_999, "X", "hamur_isi", 250.0, emptyList(), slice))
    }

    @Test fun ownFoodIsHiddenNotDeletedAndPastItemsKeepTheirValues(): Unit = runBlocking {
        val id = repo.saveUserFood(null, "Annemin böreği", "hamur_isi", 280.0, emptyList(), slice)!!
        val meal = repo.addPastSession(repo.allTrackers().single { it.builtinKey == "meal" }.id, LocalDateTime.of(2026, 12, 17, 12, 0), LocalDateTime.of(2026, 12, 17, 12, 20))
        val item = repo.addMealItem(meal, own(), "dilim", 2.0)!!
        assertTrue(repo.hideUserFood(id, true))
        assertTrue(repo.foods().none { it.userFoodId == id })
        assertTrue("kept, only hidden", repo.foods(includeHidden = true).any { it.userFoodId == id })
        assertEquals(item, repo.mealItems(meal).single())
        assertEquals("Annemin böreği", item.name); assertEquals(672.0, item.kcal, 1e-9)
        assertTrue(repo.hideUserFood(id, false))
        assertTrue(repo.foods().any { it.userFoodId == id })
        assertFalse(repo.hideUserFood(99_999, true))
    }

    @Test fun waterAndWeightRecordsAreReadEditedWithinRangeAndDeleted(): Unit = runBlocking {
        val water = repo.allTrackers().single { it.builtinKey == "water" }.id
        val weight = repo.allTrackers().single { it.builtinKey == "weight" }.id
        val w = repo.addWater(LocalDateTime.of(2026, 12, 17, 9, 0), 250.0)!!
        val k = repo.addWeight(LocalDateTime.of(2026, 12, 17, 8, 0), 80.0)!!
        assertEquals(listOf(w), repo.observeInstants(water).first().map { it.id })
        val moved = repo.updateInstant(w, LocalDateTime.of(2026, 12, 17, 10, 0), 500.0)!!
        assertEquals(500.0, moved.value!!, 0.0)
        assertEquals(LocalDateTime.of(2026, 12, 17, 10, 0), repo.observeInstants(water).first().single().at.toLocalDateTimeFromMinutes())
        assertNull("water 1-3000 ml", repo.updateInstant(w, LocalDateTime.of(2026, 12, 17, 10, 0), 5000.0))
        assertEquals(80.5, repo.updateInstant(k, LocalDateTime.of(2026, 12, 17, 8, 0), 80.5)!!.value!!, 0.0)
        assertNull("weight 20-300 kg in steps of 0.1", repo.updateInstant(k, LocalDateTime.of(2026, 12, 17, 8, 0), 80.55))
        assertNull(repo.updateInstant(99_999, LocalDateTime.of(2026, 12, 17, 8, 0), 1.0))
        assertEquals(80.5, repo.observeInstants(weight).first().single().value!!, 0.0)
        assertTrue(repo.deleteInstant(w)); assertFalse(repo.deleteInstant(w))
        assertTrue(repo.observeInstants(water).first().isEmpty())
    }
}
