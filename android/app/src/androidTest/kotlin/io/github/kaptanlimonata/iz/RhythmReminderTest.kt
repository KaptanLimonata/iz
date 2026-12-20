package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.reminders.MoodRhythmReminder
import io.github.kaptanlimonata.iz.reminders.ReminderSettings
import io.github.kaptanlimonata.iz.reminders.RhythmAlarms
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The mood rhythm's alarms follow the current wake-up (architecture/tracking.md section 4): every sleep
 * change, by any path, cancels them and sets them again from the valid last main sleep, or from the fallback wake
 * time; while a sleep runs there are none; a resync alarm covers a day that changes without a record.
 */
@RunWith(AndroidJUnit4::class)
class RhythmReminderTest {
    /** What the app would hold in AlarmManager: one alarm per rhythm index, and the resync alarm. */
    private class FakeAlarms : RhythmAlarms {
        val at = sortedMapOf<Int, LocalDateTime>()
        var resyncAt: LocalDateTime? = null
        override fun set(index: Int, at: LocalDateTime) { this.at[index] = at }
        override fun cancel(index: Int) { at.remove(index) }
        override fun setResync(at: LocalDateTime) { resyncAt = at }
        override fun cancelResync() { resyncAt = null }
        fun times() = at.values.toList()
    }

    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val alarms = FakeAlarms()
    private var now: LocalDateTime = LocalDateTime.of(2026, 12, 17, 8, 0)
    private var settings = ReminderSettings()
    private var sleepId = 0L

    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private fun rhythm(w: LocalDateTime) = (0 until 4).map { w.plusMinutes(90 + 240L * it) }

    @Before fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        MoodRhythmReminder(repo, { settings }, alarms) { now }.attach()
        repo.seedIfEmpty()
        sleepId = repo.allTrackers().first { it.builtinKey == "sleep" }.id
        repo.addSleep(sleepId, t(15, 23), t(16, 7))   // the night before, long past
        Unit
    }

    @After fun tearDown() = db.close()

    private suspend fun at(time: LocalDateTime, block: suspend () -> Unit) { now = time; block() }
    private suspend fun lastSessionId() = repo.latestSleep(sleepId)!!.id

    @Test fun wakeUpSetsTheFourAlarms(): Unit = runBlocking {
        at(t(16, 23)) { repo.goToBed(sleepId, now) }
        assertTrue("no alarm while the sleep runs", alarms.at.isEmpty())
        at(t(17, 8)) { repo.wakeUp(sleepId, now) }
        assertEquals(rhythm(t(17, 8)), alarms.times())
        assertEquals(t(18, 4), alarms.resyncAt)
    }

    /** The user's case: "Kalktım" pressed by mistake in the night, the record deleted; the alarms must not follow it. */
    @Test fun deletingAWrongWakeUpFallsBackToTheFallbackDay(): Unit = runBlocking {
        at(t(16, 23)) { repo.goToBed(sleepId, now) }
        at(t(17, 3)) { repo.wakeUp(sleepId, now) }
        assertEquals(rhythm(t(17, 3)), alarms.times())
        at(t(17, 3, 1)) { repo.deleteSleep(lastSessionId()) }
        // 16 Dec 07:00 is more than 20 h ago: the day runs from 07:30
        assertEquals(rhythm(t(17, 7, 30)), alarms.times())
        assertEquals(t(18, 0), alarms.resyncAt)
    }

    /** A split night: back to bed 17 minutes after waking; the alarms of 07:41 go, 11:26 sets them. */
    @Test fun aSecondBedtimeWithinTheMergeGapTakesTheAlarmsBackAndTheLastWakeUpSetsThem(): Unit = runBlocking {
        at(t(17, 0, 52)) { repo.goToBed(sleepId, now) }
        at(t(17, 7, 41)) { repo.wakeUp(sleepId, now) }
        assertEquals(rhythm(t(17, 7, 41)), alarms.times())
        at(t(17, 7, 58)) { repo.goToBed(sleepId, now) }
        assertTrue("the second part runs: no alarm", alarms.at.isEmpty())
        at(t(17, 11, 26)) { repo.wakeUp(sleepId, now) }
        assertEquals(rhythm(t(17, 11, 26)), alarms.times())
    }

    /** A short second part (under mainSleepMinutes) is no nap; its wake-up is the night's, the rhythm follows it. */
    @Test fun aShortSecondPartMovesTheRhythmToItsWakeUp(): Unit = runBlocking {
        at(t(17, 0, 52)) { repo.goToBed(sleepId, now) }
        at(t(17, 7, 41)) { repo.wakeUp(sleepId, now) }
        at(t(17, 7, 58)) { repo.goToBed(sleepId, now) }
        assertTrue(alarms.at.isEmpty())
        at(t(17, 9, 35)) { repo.wakeUp(sleepId, now) }                                  // 97 minutes: a nap on its own
        assertEquals(rhythm(t(17, 9, 35)), alarms.times())
    }

    @Test fun correctingTheWakeUpTimeMovesTheAlarms(): Unit = runBlocking {
        at(t(16, 23)) { repo.goToBed(sleepId, now) }
        at(t(17, 8)) { repo.wakeUp(sleepId, now) }
        at(t(17, 10, 5)) { repo.updateSleep(lastSessionId(), sleepId, t(16, 23), t(17, 10), "") }
        assertEquals(rhythm(t(17, 10)), alarms.times())
    }

    @Test fun aNapAndAWakeOnlyHalfSessionDoNotMoveTheAlarms(): Unit = runBlocking {
        at(t(17, 8, 10)) { repo.addSleep(sleepId, t(16, 23), t(17, 8)) }
        at(t(17, 15, 5)) { repo.addSleep(sleepId, t(17, 14), t(17, 15)) }               // a one-hour nap
        assertEquals(rhythm(t(17, 8)).drop(2), alarms.times())
        at(t(17, 16, 1)) { repo.wakeUp(sleepId, t(17, 16)) }                             // "Kalktım" without a bedtime
        assertEquals(listOf(t(17, 17, 30), t(17, 21, 30)), alarms.times())
    }

    @Test fun pastTimesAreNotSetAndLaterIndexesAreCleared(): Unit = runBlocking {
        at(t(17, 8, 10)) { repo.addSleep(sleepId, t(16, 23), t(17, 8)) }
        assertEquals(4, alarms.at.size)
        at(t(17, 14)) { MoodRhythmReminder(repo, { settings }, alarms) { now }.sync() }
        assertEquals(mapOf(2 to t(17, 17, 30), 3 to t(17, 21, 30)), alarms.at.toMap())
    }

    @Test fun clearingRestoringAndWipingFallBack(): Unit = runBlocking {
        at(t(17, 8)) { repo.wakeUp(sleepId, now) }
        at(t(17, 8, 1)) { repo.clearRecords(repo.getTracker(sleepId)!!) }
        assertEquals(rhythm(t(17, 7, 30)), alarms.times())
        at(t(17, 8, 2)) { repo.restoreBackup(Backup.parse("""{"app":"iz","version":3,"exportedAt":"","trackers":[],"tables":{}}""")) }
        assertEquals(rhythm(t(17, 7, 30)), alarms.times())
        at(t(17, 8, 3)) { repo.wipeAll() }
        assertEquals(rhythm(t(17, 7, 30)), alarms.times())
    }

    @Test fun importingASleepDiaryFollowsItsLastWakeUp(): Unit = runBlocking {
        at(t(17, 8, 1)) { repo.importSleepText(sleepId, "16 Aralık 2026\nYatma: 23.10\n\n17 Aralık 2026\nKalkma: 07.50\n", now, replace = true) }
        assertEquals(rhythm(t(17, 7, 50)), alarms.times())
    }

    @Test fun turningMoodRemindersOffCancelsEverything(): Unit = runBlocking {
        at(t(17, 8)) { repo.wakeUp(sleepId, now) }
        settings = settings.copy(morningEnabled = false, eveningEnabled = false)
        at(t(17, 8, 1)) { MoodRhythmReminder(repo, { settings }, alarms) { now }.sync() }
        assertTrue(alarms.at.isEmpty())
        assertNull(alarms.resyncAt)
    }
}
