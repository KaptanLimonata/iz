package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.MoodEntry
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime

/** Slice 3 through the repository: mood records in the day's rhythm (tracking.md section 4) and water (section 1). */
@RunWith(AndroidJUnit4::class)
class MoodWaterFlowTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private var sleepId = 0L
    private var moodId = 0L
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private val p = MoodPoint(0.2f, -0.1f)

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty(); repo.ensureBuiltins()
        sleepId = repo.allTrackers().single { it.builtinKey == "sleep" }.id
        moodId = repo.allTrackers().single { it.builtinKey == "mood" }.id
    }

    @After fun close() = db.close()

    @Test fun moodAndWaterAreReadyFieldsAddedOnce(): Unit = runBlocking {
        val keys = repo.allTrackers().mapNotNull { it.builtinKey }
        assertEquals(1, keys.count { it == "mood" }); assertEquals(1, keys.count { it == "water" })
        assertEquals("ml", repo.allTrackers().single { it.builtinKey == "water" }.unit)
        repo.ensureBuiltins()
        assertEquals(keys, repo.allTrackers().mapNotNull { it.builtinKey })
    }

    @Test fun aRecordIsStoredOnItsWakeDayWithItsRhythmOrder(): Unit = runBlocking {
        repo.addSleep(sleepId, t(16, 23), t(17, 8))
        val a = repo.addMood(moodId, p, t(17, 13, 10), "")
        val late = repo.addMood(moodId, p, t(18, 1), "")
        val rows = db.moodDao().getAll(moodId).associateBy { it.id }
        assertEquals(LocalDate.of(2026, 12, 17).toEpochDay().toInt(), rows[a]!!.epochDay); assertEquals(11, rows[a]!!.slot)
        assertEquals(LocalDate.of(2026, 12, 17).toEpochDay().toInt(), rows[late]!!.epochDay); assertEquals(13, rows[late]!!.slot)
    }

    @Test fun theDayRowsComeFromTheRecordsAndFollowALaterSleep(): Unit = runBlocking {
        // v0.2 morning and evening of 15 Dec
        db.moodDao().upsertAll(listOf(
            MoodEntry(trackerId = moodId, epochDay = LocalDate.of(2026, 12, 15).toEpochDay().toInt(), slot = 0, at = t(15, 9).toEpochMinutes(), valence = 0f, arousal = 0f, hue = 0f, sat = 0f, value = 0f),
            MoodEntry(trackerId = moodId, epochDay = LocalDate.of(2026, 12, 15).toEpochDay().toInt(), slot = 1, at = t(15, 22).toEpochMinutes(), valence = 0f, arousal = 0f, hue = 0f, sat = 0f, value = 0f),
        ))
        val late = repo.addMood(moodId, p, t(18, 1), "")   // no sleep yet: its own day, 18 Dec
        var days = repo.moodRhythmDays(moodId, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 18))
        val v02 = days.single { it.date == LocalDate.of(2026, 12, 15) }
        assertNotNull(v02.positions[0]); assertNull(v02.positions[1]); assertNull(v02.positions[2]); assertNotNull(v02.positions[3])
        assertEquals(listOf(LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 18)), days.map { it.date })
        // the forgotten "Kalktım" of 17 Dec 08:00 is entered afterwards: the late record moves to 17 Dec, last position
        repo.addSleep(sleepId, t(16, 23), t(17, 8))
        days = repo.moodRhythmDays(moodId, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 18))
        val d17 = days.single { it.date == LocalDate.of(2026, 12, 17) }
        assertEquals(t(17, 8), d17.wake); assertEquals(late, d17.positions[3]!!.id)
        assertNull(days.firstOrNull { it.date == LocalDate.of(2026, 12, 18) })
    }

    @Test fun waterIsAddedInRangeAndSummedPerDay(): Unit = runBlocking {
        assertNotNull(repo.addWater(t(17, 9), 330.0))
        assertNotNull(repo.addWater(t(17, 23, 30), 200.0))
        assertNotNull(repo.addWater(t(18, 0, 10), 500.0))
        assertNull(repo.addWater(t(17, 10), 0.0)); assertNull(repo.addWater(t(17, 10), 3001.0))
        assertEquals(mapOf(LocalDate.of(2026, 12, 17) to 530.0, LocalDate.of(2026, 12, 18) to 500.0), repo.waterByDay(LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18)))
        assertEquals(listOf(200, 330, 500), repo.config.waterPresetsMl)
    }

    @Test fun aRecordIsReadEditedAndDeletedById(): Unit = runBlocking {
        repo.addSleep(sleepId, t(16, 23), t(17, 8))
        val id = repo.addMood(moodId, p, t(17, 13, 10), "öğle")
        val r = repo.getMoodById(id)!!
        assertEquals(11, r.slotId); assertEquals(LocalDate.of(2026, 12, 17), r.date); assertEquals("öğle", r.note)
        // moved to the evening: day and position are derived from the new time
        assertEquals(true, repo.updateMood(id, MoodPoint(-0.5f, 0.5f), t(17, 21, 40), "akşam"))
        val e = repo.getMoodById(id)!!
        assertEquals(13, e.slotId); assertEquals(t(17, 21, 40), e.at); assertEquals(-0.5f, e.point.valence); assertEquals("akşam", e.note)
        // a time past midnight stays on the wake-up's day
        repo.updateMood(id, p, t(18, 0, 30), "")
        assertEquals(LocalDate.of(2026, 12, 17), repo.getMoodById(id)!!.date)
        assertEquals(true, repo.deleteMood(id))
        assertNull(repo.getMoodById(id))
        assertEquals(false, repo.updateMood(id, p, t(17, 9), ""))
    }

    @Test fun aV02RecordKeepsItsMorningOrEveningWhenEdited(): Unit = runBlocking {
        val id = db.moodDao().upsert(MoodEntry(trackerId = moodId, epochDay = LocalDate.of(2026, 12, 15).toEpochDay().toInt(), slot = 1, at = t(15, 22).toEpochMinutes(), valence = 0f, arousal = 0f, hue = 0f, sat = 0f, value = 0f))
        repo.updateMood(id, p, t(15, 22, 30), "")
        val r = repo.getMoodById(id)!!
        assertEquals(1, r.slotId); assertEquals(LocalDate.of(2026, 12, 15), r.date)
    }
}
