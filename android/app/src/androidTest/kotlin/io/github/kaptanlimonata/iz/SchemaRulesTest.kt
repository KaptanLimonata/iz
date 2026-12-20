package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.PassiveOverride
import io.github.kaptanlimonata.iz.data.db.Profile
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Rules of schema 4 the table definitions cannot hold (tracking.md section 7): one profile row, one correction
 * per passive target even though SQLite's unique index lets NULLs repeat.
 */
@RunWith(AndroidJUnit4::class)
class SchemaRulesTest {
    private lateinit var db: IzDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
    }

    @After fun close() = db.close()

    @Test fun profileHasOneRow(): Unit = runBlocking {
        db.profileDao().put(Profile(id = 7, birthDate = 9000, heightCm = 180.0, updatedAt = 1))
        db.profileDao().put(Profile(id = 2, birthDate = null, heightCm = 176.5, updatedAt = 2))
        val rows = db.query("SELECT id, heightCm FROM profile", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getDouble(1)) } }
        assertEquals(listOf(1L to 176.5), rows)
        assertEquals(176.5, db.profileDao().get()!!.heightCm!!, 0.0)
    }

    @Test fun oneCorrectionPerTarget(): Unit = runBlocking {
        val t = db.trackerDao().insert(Tracker(name = "Adım", type = TrackerType.PASSIVE, color = 0, icon = "steps"))
        // a daily total: externalId is NULL
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t, kind = "steps", epochDay = 20439, value = 5000.0))
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t, kind = "steps", epochDay = 20439, value = 6000.0))
        // a heart rate sample: epochDay is NULL
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t, kind = "heart_rate", externalId = "hr-1", value = 70.0))
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t, kind = "heart_rate", externalId = "hr-1", hidden = true))
        // another day and another sample are separate targets
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t, kind = "steps", epochDay = 20440, value = 100.0))
        db.passiveOverrideDao().put(PassiveOverride(trackerId = t, kind = "heart_rate", externalId = "hr-2", value = 80.0))

        val all = db.passiveOverrideDao().getAll(t)
        assertEquals(4, all.size)
        assertEquals(6000.0, all.single { it.epochDay == 20439 }.value!!, 0.0)
        assertEquals(true, all.single { it.externalId == "hr-1" }.hidden)
    }
}
