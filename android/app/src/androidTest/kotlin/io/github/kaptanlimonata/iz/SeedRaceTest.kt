package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The ready fields are added once even when the app start's callers race (without the shared transaction a fresh
 * install could get two sleep and two location fields). A file database, as in the app, so callers really overlap.
 */
@RunWith(AndroidJUnit4::class)
class SeedRaceTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "seed-race.db"
    private lateinit var db: IzDatabase

    @Before fun open() {
        ctx.deleteDatabase(name)
        db = Room.databaseBuilder(ctx, IzDatabase::class.java, name).build()
    }

    @After fun close() { db.close(); ctx.deleteDatabase(name) }

    @Test fun racingSeedersAddEachReadyFieldOnce(): Unit = runBlocking {
        repeat(5) { round ->
            db.trackerDao().getAll().forEach { db.trackerDao().delete(it) }
            // two repositories on one database, as the app and a receiver's process start can both have one
            val a = IzRepository(db, TrackingConfig.DEFAULT); val b = IzRepository(db, TrackingConfig.DEFAULT)
            (0 until 12).map { i ->
                async(Dispatchers.IO) {
                    val r = if (i % 2 == 0) a else b
                    when (i % 3) { 0 -> r.seedIfEmpty(); 1 -> r.ensureBuiltins(); else -> r.ensurePassiveTrackers() }
                }
            }.awaitAll()
            val keys = db.trackerDao().getAll().mapNotNull { it.builtinKey }
            assertEquals("round $round: $keys", keys.toSet().size, keys.size)
            assertEquals("round $round", setOf("sleep", "location"), keys.filter { it in setOf("sleep", "location") }.toSet())
        }
    }

    /** An upgraded v0.2 database already has its trackers: nothing is seeded over them, ready fields are added once. */
    @Test fun aDatabaseWithTrackersGetsNoSecondSleepOrLocation(): Unit = runBlocking {
        db.trackerDao().insert(Tracker(name = "Uyku", type = TrackerType.SLEEP, color = 0, icon = "moon", builtinKey = "sleep"))
        db.trackerDao().insert(Tracker(name = "Kilo", type = TrackerType.NUMBER, color = 0, icon = "scale"))
        val r = IzRepository(db, TrackingConfig.DEFAULT)
        (0 until 8).map { async(Dispatchers.IO) { if (it % 2 == 0) r.seedIfEmpty() else r.ensureBuiltins() } }.awaitAll()
        val all = db.trackerDao().getAll()
        assertEquals(1, all.count { it.type == TrackerType.SLEEP })
        assertEquals("a v0.2 database without a location field gets none from seeding", 0, all.count { it.builtinKey == "location" })
        assertEquals(all.mapNotNull { it.builtinKey }.toSet().size, all.mapNotNull { it.builtinKey }.size)
    }
}
