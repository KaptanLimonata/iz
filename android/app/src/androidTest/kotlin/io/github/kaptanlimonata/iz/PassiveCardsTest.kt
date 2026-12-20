package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.ScreenEvent
import io.github.kaptanlimonata.iz.domain.ScreenEventType
import io.github.kaptanlimonata.iz.tracking.AccessState
import io.github.kaptanlimonata.iz.tracking.BatterySource
import io.github.kaptanlimonata.iz.tracking.PassiveCollector
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import io.github.kaptanlimonata.iz.tracking.UsageSource
import io.github.kaptanlimonata.iz.ui.home.CardModel
import io.github.kaptanlimonata.iz.ui.home.GenericCard
import io.github.kaptanlimonata.iz.ui.home.HealthCard
import io.github.kaptanlimonata.iz.ui.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the home cards of the screen and notification fields show after the collector stored
 * today's rows. One condition each: rows stored today, nothing else.
 */
@RunWith(AndroidJUnit4::class)
class PassiveCardsTest {
    private val zone = ZoneId.systemDefault()
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty()
        repo.ensurePassiveTrackers()
    }

    @After fun close() = db.close()

    /** Today, always: a third and two thirds of the time since midnight. */
    private fun todayPoints(): Pair<Long, Long> {
        val now = System.currentTimeMillis()
        val start = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        return start + (now - start) / 3 to start + 2 * (now - start) / 3
    }

    private suspend fun shownToday(key: String): Double? {
        val vm = withContext(Dispatchers.Main) { HomeViewModel(repo) }
        val state = withTimeout(10_000) { vm.state.first { s -> s.loaded && s.cards.any { it.tracker.builtinKey == key } } }
        return when (val c: CardModel = state.cards.single { it.tracker.builtinKey == key }) {
            is GenericCard -> c.today?.value
            is HealthCard -> c.today
            else -> null
        }
    }

    @Test fun theScreenCardShowsTodaysCollectedScreenTime(): Unit = runBlocking {
        val (a, b) = todayPoints()
        val usage = object : UsageSource {
            override fun events(fromMs: Long, toMs: Long) =
                listOf(ScreenEvent(a, ScreenEventType.ON), ScreenEvent(b, ScreenEventType.OFF)).filter { it.atMs in (fromMs + 1)..toMs }
        }
        val access = object : AccessState { override fun usage() = true; override fun notifications() = false }
        val battery = object : BatterySource { override fun plugged(): Boolean? = null }
        PassiveCollector(repo, usage, battery, access).poll()
        val today = LocalDate.now(zone)
        val collected = repo.passiveDays("screen_on", today, today, zone).single().value
        assertEquals("the collector stored today's minutes", (b - a) / 60_000.0, collected!!, 0.02)
        assertEquals("the screen card shows them", collected, shownToday(BuiltinKey.SCREEN))
    }

    @Test fun theNotificationCardShowsTodaysCount(): Unit = runBlocking {
        val (a, b) = todayPoints()
        repo.listenerBound(a)
        repo.countNotification(a + 1); repo.countNotification(b)
        repo.extendListenerCoverage(b + 1)
        val today = LocalDate.now(zone)
        assertEquals("the listener stored today's count", 2.0, repo.passiveDays("notifications", today, today, zone).single().value!!, 0.0)
        assertEquals("the notification card shows it", 2.0, shownToday(BuiltinKey.NOTIFICATIONS))
    }
}
