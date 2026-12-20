package io.github.kaptanlimonata.iz.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.location.DistrictsAsset
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.ui.field.InstantRecordsPage
import io.github.kaptanlimonata.iz.ui.field.LocationPage
import io.github.kaptanlimonata.iz.ui.field.OwnFieldPage
import io.github.kaptanlimonata.iz.ui.field.PlacePage
import io.github.kaptanlimonata.iz.ui.field.PlaceRecordsPage
import io.github.kaptanlimonata.iz.ui.field.SessionRecordsPage
import io.github.kaptanlimonata.iz.ui.field.SleepPage
import io.github.kaptanlimonata.iz.ui.meal.MealEntryPage
import io.github.kaptanlimonata.iz.ui.meal.MealPage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * A page with records never says it has none: until its data first arrives, a field page draws neither
 * "Henüz kayıt yok" nor any other empty state (a page's first frames are composed before its flows deliver). Each page
 * is opened with records of its own; its first frame (the clock held, so no data can have arrived) must not carry the
 * empty text, and its records then show.
 */
@RunWith(AndroidJUnit4::class)
class EmptyStateTest {
    @get:Rule val rule = createComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = ctx.appContainer.repository
    private val sessions = mutableListOf<Long>()
    private val weights = mutableListOf<Long>()
    private val stays = mutableListOf<Long>()
    private var own: Tracker? = null
    private var mealSession = 0L

    private fun id(key: String) = runBlocking { repo.allTrackers().first { it.builtinKey == key }.id }

    @Before fun setUp(): Unit = runBlocking {
        repo.ensureBuiltins()
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val today = LocalDate.now()
        sessions += repo.addSleep(id(BuiltinKey.SLEEP), today.minusDays(1).atTime(23, 20), today.atTime(6, 50))
        sessions += repo.addPastSession(id(BuiltinKey.READING), now.minusMinutes(97), now.minusMinutes(60))
        mealSession = repo.addPastSession(id(BuiltinKey.MEAL), now.minusMinutes(30), now.minusMinutes(10)); sessions += mealSession
        repo.addMealItem(mealSession, repo.foods().first { it.key == "makarna" }, "tabak", 1.0)
        repo.addWeight(now.minusMinutes(5), 71.3)?.let { weights += it }
        val talas = DistrictsAsset.get(ctx).places.first { it.district == "Talas" }
        repo.addPlaceStay(talas, now.minusHours(3), now.minusHours(1), ZoneId.systemDefault().rules.getOffset(now))?.let { stays += it }
        val t = Tracker(name = "IzTestSayı", type = TrackerType.NUMBER, color = 0xFFAABBCC, icon = "tag")
        own = repo.getTracker(repo.addTracker(t))
        repo.setValue(own!!.id, today, 3.0, note = "iz-test-sayi")
        repo.setLocation(id(BuiltinKey.LOCATION), today, listOf("IzTestKöy"))
    }

    @After fun tearDown(): Unit = runBlocking {
        for (s in sessions) repo.deleteSession(s)
        for (w in weights) repo.deleteInstant(w)
        for (p in stays) repo.deletePlaceStay(p)
        own?.let { repo.deleteTracker(it) }
        repo.setLocation(id(BuiltinKey.LOCATION), LocalDate.now(), emptyList())
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /**
     * With the clock held, the page is advanced one frame at a time from its first frame until [loaded] shows: no frame
     * carries [empty] (the page's flows arrive one by one, so a later frame can be the empty one too).
     */
    private fun opensWithoutEmptyState(empty: String, loaded: String, page: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { page() }
        val end = android.os.SystemClock.uptimeMillis() + 15_000
        var frame = 0
        while (!shows(loaded)) {
            if (shows(empty)) throw AssertionError("\"$empty\" in frame $frame of a page with records; tree: " +
                rule.onRoot(useUnmergedTree = false).printToString(maxDepth = 30).lines().filter { "Text" in it }.joinToString(" | "))
            if (android.os.SystemClock.uptimeMillis() > end) throw AssertionError("\"$loaded\" never showed in $frame frames")
            rule.mainClock.advanceTimeByFrame(); frame++
            Thread.sleep(2)
        }
        assertFalse("\"$empty\" next to the records", shows(empty))
        rule.mainClock.autoAdvance = true
    }

    @Test fun sleep() = opensWithoutEmptyState("Henüz kayıt yok", "Geceler") { SleepPage(id(BuiltinKey.SLEEP), onBack = {}, onRecords = {}) }

    @Test fun readingRecords() = opensWithoutEmptyState("Henüz kayıt yok", "37 dk") { SessionRecordsPage(id(BuiltinKey.READING), onBack = {}) }

    @Test fun meal() = opensWithoutEmptyState("Bugün yemek yok", "akarna") { MealPage(id(BuiltinKey.MEAL), onBack = {}, onEntry = {}, onRecords = {}) }

    @Test fun mealEntry() = opensWithoutEmptyState("Henüz kalem yok", "akarna") { MealEntryPage(id(BuiltinKey.MEAL), mealSession, onBack = {}, onPick = {}) }

    @Test fun weightRecords() = opensWithoutEmptyState("Henüz kayıt yok", "71,3") { InstantRecordsPage(id(BuiltinKey.WEIGHT), onBack = {}) }

    @Test fun place() = opensWithoutEmptyState("Bu aralıkta kalış yok", "Talas") { PlacePage(onBack = {}, onRecords = {}, onImport = {}) }

    @Test fun placeRecords() = opensWithoutEmptyState("Henüz kalış yok", "Talas, Kayseri") { PlaceRecordsPage(onBack = {}, onLegacy = {}) }

    @Test fun ownField() = opensWithoutEmptyState("Henüz kayıt yok", "iz-test-sayi") { OwnFieldPage(own!!.id, onBack = {}, onEdit = {}) }

    @Test fun legacyLocationDays() = opensWithoutEmptyState("Henüz kayıt yok", "IzTestKöy") { LocationPage(id(BuiltinKey.LOCATION), onBack = {}) }
}
