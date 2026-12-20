package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.domain.FoodUnit
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Slice 2 through the repository (architecture/tracking.md sections 1 and 2): the built-in session fields, the
 * exclusivity rule with concurrent sessions, meals entered afterwards, meal items and the user's catalog rows, the
 * last-quantity default and favourites from stored items, the profile and weight.
 */
@RunWith(AndroidJUnit4::class)
class SessionFlowTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val catalogText by lazy { ctx.assets.open("foods.json").bufferedReader().readText() }
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(catalogText))
        repo.seedIfEmpty()
        repo.ensureBuiltins()
    }

    @After fun close() = db.close()

    private suspend fun id(key: String) = repo.allTrackers().single { it.builtinKey == key }.id
    private suspend fun running(at: LocalDateTime) = repo.runningSessions(at).map { it.first.builtinKey }.toSet()

    @Test fun builtinsAreAddedOncePerMissingKey(): Unit = runBlocking {
        val keys = repo.allTrackers().mapNotNull { it.builtinKey }
        assertTrue(keys.containsAll(listOf("sleep", "location", "reading", "meal", "sport", "work", "shower", "chores", "weight")))
        assertEquals(keys.size, keys.toSet().size)
        repo.ensureBuiltins()
        assertEquals(keys, repo.allTrackers().mapNotNull { it.builtinKey })
        val reading = repo.allTrackers().single { it.builtinKey == "reading" }
        assertEquals("Kitap", reading.name); assertEquals(io.github.kaptanlimonata.iz.domain.TrackerType.SESSION, reading.type)
        assertEquals(io.github.kaptanlimonata.iz.domain.TrackerType.INSTANT, repo.allTrackers().single { it.builtinKey == "weight" }.type)
    }

    @Test fun workAndReadingRunTogetherAndBedEndsThem(): Unit = runBlocking {
        assertEquals(StartDecision.Allow(emptyList()), repo.startSession(id("work"), t(17, 18)))
        assertEquals(StartDecision.Allow(emptyList()), repo.startSession(id("reading"), t(17, 19)))
        assertEquals(setOf("work", "reading"), running(t(17, 20)))
        // "Yattım" ends both at the bed time
        assertEquals(StartDecision.Allow(listOf("reading", "work")), repo.startSession(id("sleep"), t(17, 23)))
        assertEquals(setOf("sleep"), running(t(17, 23, 30)))
        assertEquals(t(17, 23).toEpochMinutes(), db.sessionDao().getAll(id("work")).single().endAt)
        assertEquals(t(17, 23).toEpochMinutes(), db.sessionDao().getAll(id("reading")).single().endAt)
    }

    @Test fun nothingStartsWhileSleepRuns(): Unit = runBlocking {
        repo.startSession(id("sleep"), t(17, 23))
        assertEquals(StartDecision.Reject("sleep"), repo.startSession(id("shower"), t(17, 23, 30)))
        assertEquals(StartDecision.Reject("sleep"), repo.startSession(id("meal"), t(17, 23, 40)))
        assertTrue(db.sessionDao().getAll(id("shower")).isEmpty())
        repo.endSession(id("sleep"), t(18, 7))
        assertEquals(StartDecision.Allow(emptyList()), repo.startSession(id("shower"), t(18, 7, 10)))
    }

    @Test fun startingAgainRestartsAndTheMisTapRuleHolds(): Unit = runBlocking {
        repo.startSession(id("sport"), t(17, 18))
        assertEquals(StartDecision.Restart, repo.startSession(id("sport"), t(17, 18, 20)))
        assertEquals(t(17, 18, 20).toEpochMinutes(), db.sessionDao().getAll(id("sport")).single().startAt)
        repo.endSession(id("sport"), t(17, 18, 20))   // same minute: a mis-tap, deleted
        assertTrue(db.sessionDao().getAll(id("sport")).isEmpty())
    }

    @Test fun aMealAddedAfterwardsLastsTheDefaultMinutes(): Unit = runBlocking {
        val s = repo.addPastSession(id("meal"), t(17, 12, 30), null)
        val row = db.sessionDao().get(s)!!
        assertEquals(t(17, 12, 30).toEpochMinutes(), row.startAt); assertEquals(t(17, 12, 50).toEpochMinutes(), row.endAt)
        // added afterwards while sleep runs: no exclusivity, no mis-tap rule
        repo.startSession(id("sleep"), t(17, 23))
        assertNotNull(repo.addPastSession(id("chores"), t(17, 20), t(17, 21)))
    }

    @Test fun mealItemsKeepTheirValuesWhenTheCatalogOrTheUserChangesIt(): Unit = runBlocking {
        val s = repo.addPastSession(id("meal"), t(17, 12, 30), null)
        val pasta = repo.foods().single { it.key == "makarna" }
        val item = repo.addMealItem(s, pasta, "tabak", 3.0)!!
        assertEquals(471.0, item.grams!!, 0.0); assertEquals(744.2, item.kcal, 0.0); assertEquals(1, item.catalogVersion)
        // the user edits the food: the old item does not change, the next item uses the user's values
        repo.saveUserFood(baseKey = "makarna", name = "Makarna", category = "pilav_makarna", kcalPer100g = 160.0, aliases = listOf("kuskus"), units = listOf(FoodUnit("tabak", 200.0, null, true)))
        val edited = repo.foods().single { it.key == "makarna" }
        assertEquals(160.0, edited.kcalPer100g!!, 0.0)
        val item2 = repo.addMealItem(s, edited, "tabak", 1.0)!!
        assertEquals(320.0, item2.kcal, 0.0); assertEquals(edited.userFoodId, item2.userFoodId)
        assertEquals(744.2, db.mealItemDao().forSession(s)[0].kcal, 0.0)
        // a new foods.json (version 2, other pasta calories) keeps the user's edit and the old items
        val v2 = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(catalogText.replaceFirst("\"version\": 1", "\"version\": 2").replace("\"kcalPer100g\": 158.0", "\"kcalPer100g\": 150.0")))
        assertEquals(160.0, v2.foods().single { it.key == "makarna" }.kcalPer100g!!, 0.0)
        assertEquals(listOf(744.2, 320.0), db.mealItemDao().forSession(s).map { it.kcal })
        // back to the default: the row goes, the food shows foods.json's value, old items stay
        v2.revertFood("makarna")
        assertEquals(150.0, v2.foods().single { it.key == "makarna" }.kcalPer100g!!, 0.0)
        assertEquals(listOf(744.2, 320.0), db.mealItemDao().forSession(s).map { it.kcal })
        assertTrue(db.userFoodDao().getAll().isEmpty())
    }

    @Test fun userAddsAndHidesFoodsAndOutOfRangeValuesAreRefused(): Unit = runBlocking {
        val soup = repo.saveUserFood(baseKey = null, name = "Annemin çorbası", category = "corbalar", kcalPer100g = null, aliases = listOf("ev çorbası"), units = listOf(FoodUnit("kase", null, 180.0, true)))!!
        assertEquals("Annemin çorbası", repo.searchFoods("ev corb", t(17, 12)).first().name)
        assertNull(repo.saveUserFood(baseKey = null, name = "Taş", category = "corbalar", kcalPer100g = 950.0, aliases = emptyList(), units = listOf(FoodUnit("kase", 200.0, null, true))))
        assertNull(repo.saveUserFood(baseKey = null, name = "Taş", category = "corbalar", kcalPer100g = 100.0, aliases = emptyList(), units = listOf(FoodUnit("kase", 200.0, null, false))))
        repo.hideFood("ayran", true)
        assertTrue(repo.foods().none { it.key == "ayran" })
        assertTrue(repo.searchFoods("ayran", t(17, 12)).none { it.key == "ayran" })
        repo.hideFood("ayran", false)
        assertTrue(repo.foods().any { it.key == "ayran" })
        assertEquals(soup, repo.foods().single { it.name == "Annemin çorbası" }.userFoodId)
    }

    @Test fun lastQuantityAndFavouritesComeFromStoredItems(): Unit = runBlocking {
        val pasta = repo.foods().single { it.key == "makarna" }
        assertEquals("tabak" to 1.0, repo.proposedQuantity(pasta))
        repo.addMealItem(repo.addPastSession(id("meal"), t(10, 13), null), pasta, "tabak", 2.0)
        repo.addMealItem(repo.addPastSession(id("meal"), t(16, 13), null), pasta, "tabak", 3.0)
        repo.addMealItem(repo.addPastSession(id("meal"), t(12, 13), null), pasta, "kase", 1.0)
        assertEquals("tabak" to 3.0, repo.proposedQuantity(pasta))   // the latest session, not the latest insert
        val ayran = repo.foods().single { it.key == "ayran" }
        repo.addMealItem(repo.addPastSession(id("meal"), t(17, 8), null), ayran, "su_bardagi", 1.0)
        assertEquals(listOf("Makarna", "Ayran"), repo.searchFoods("", t(17, 12)).map { it.name })
    }

    @Test fun profileAndWeight(): Unit = runBlocking {
        assertNull(repo.profile())
        assertNull(repo.setProfile(LocalDate.of(2000, 5, 3), 176.5, LocalDate.of(2026, 12, 17)))
        assertEquals(176.5, repo.profile()!!.heightCm!!, 0.0)
        assertNotNull(repo.setProfile(null, 251.0, LocalDate.of(2026, 12, 17)))
        assertEquals(176.5, repo.profile()!!.heightCm!!, 0.0)
        assertNotNull(repo.addWeight(t(17, 8), 68.6))
        assertNull(repo.addWeight(t(17, 8), 19.0))
        assertEquals(listOf(68.6), db.instantDao().getAll(id(BuiltinKey.WEIGHT)).map { it.value })
    }

    @Test fun aForgottenSessionOfANewFieldIsHalfAndDoesNotRun(): Unit = runBlocking {
        repo.startSession(id("reading"), t(17, 9))
        // 6 hours later (openLimitHours.default) it is no longer running: it neither blocks nor gets closed
        assertTrue("reading" !in running(t(17, 15)))
        assertEquals(StartDecision.Allow(emptyList()), repo.startSession(id("work"), t(17, 15)))
        repo.endSession(id("reading"), t(17, 15, 30))
        val rows = db.sessionDao().getAll(id("reading"))
        assertEquals(2, rows.size)
        assertTrue("the forgotten one is a half session", rows.single { it.startAt == t(17, 9).toEpochMinutes() }.let { it.flagged && it.endAt == null })
        assertTrue("ending without a running one records the end alone", rows.single { it.startAt == null }.let { it.flagged && it.endAt == t(17, 15, 30).toEpochMinutes() })
    }

    @Test fun onlyTheSleepFieldRunsAlone(): Unit = runBlocking {
        // a v0.2 sleep field without a key is "tracker:<id>" in the exclusivity rule
        val nap = db.trackerDao().insert(io.github.kaptanlimonata.iz.data.db.Tracker(name = "Şekerleme", type = io.github.kaptanlimonata.iz.domain.TrackerType.SLEEP, color = 0, icon = "moon"))
        repo.startSession(id("reading"), t(17, 14))
        assertEquals(StartDecision.Allow(emptyList()), repo.startSession(nap, t(17, 15)))
        assertEquals(setOf("reading", null), running(t(17, 15, 30)))
        assertEquals(StartDecision.Allow(emptyList()), repo.startSession(id("work"), t(17, 15, 40)))
    }
}
