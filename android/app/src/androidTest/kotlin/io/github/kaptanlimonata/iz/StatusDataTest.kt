package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.data.status.StatusData
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.Level
import io.github.kaptanlimonata.iz.domain.MeasureState
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.SleepStage
import io.github.kaptanlimonata.iz.domain.StatusConfig
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.tracking.SleepServiceLog
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * The daily series of the Durum measures from the database (status.md section 2's table), in a +03:00 zone so a value
 * computed in UTC shows (the emulator runs in GMT): the awake day, main sleeps only, naps and recovery sleeps out,
 * sabahlama missing, the watch's sleep, latency, night motion, mood, water, sport from the field's day, steps.
 */
@RunWith(AndroidJUnit4::class)
class StatusDataTest {
    private val saved = TimeZone.getDefault()
    private lateinit var zone: ZoneId
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private lateinit var data: StatusData
    private val cfg = StatusConfig()
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private fun ms(day: Int, h: Int, m: Int = 0) = t(day, h, m).atZone(zone).toInstant().toEpochMilli()
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private suspend fun field(key: String) = repo.allTrackers().first { it.builtinKey == key }

    @Before fun open(): Unit = runBlocking {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+03:00"))
        zone = ZoneId.systemDefault()
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty(); repo.ensureBuiltins(); repo.ensurePassiveTrackers(); repo.ensureHealthTrackers()
        data = StatusData(repo, zone)
        // nights ending on 1, 2, 4, 5 (23:00 to 07:00); 3 is sabahlama; a nap on 4; a recovery sleep on 7 after a 26 h gap
        val sleep = field(BuiltinKey.SLEEP).id
        for (day in listOf(1, 2, 4, 5)) repo.addSleep(sleep, t(day, 23).minusDays(1), t(day, 7))
        repo.addSleep(sleep, t(4, 14), t(4, 15))
        repo.addSleep(sleep, t(6, 9), t(6, 17))
    }

    @After fun close() { db.close(); TimeZone.setDefault(saved) }

    @Test fun sleepTimesTakeMainSleepsOnTheirWakeDayInLocalTime(): Unit = runBlocking {
        val s = data.series(d(1), d(7), cfg)
        assertEquals(mapOf(d(1) to 420.0, d(2) to 420.0, d(5) to 420.0), s["waketime"])
        assertEquals("23:00 is 660 minutes after noon", mapOf(d(1) to 660.0, d(2) to 660.0, d(5) to 660.0), s["bedtime"])
        assertNull("sabahlama is a missing day, not 0", s["waketime"]!![d(3)])
        assertNull("the night after the sabahlama comes 40 h after the last sleep: a recovery sleep, out", s["waketime"]!![d(4)])
        assertNull("a recovery sleep is out of wake and bed time", s["waketime"]!![d(6)])
        assertEquals("no watch record: sleep duration missing, never time in bed", emptyMap<LocalDate, Double>(), s["sleep_duration"])
    }

    @Test fun watchSleepLatencyAndMotionOfTheNightWithoutHeartRate(): Unit = runBlocking {
        val stages = listOf(SleepStage(ms(1, 23), ms(1, 23, 20), SleepStage.AWAKE_IN_BED), SleepStage(ms(1, 23, 20), ms(2, 6, 50), SleepStage.LIGHT))
        repo.storeHealth(emptyList(), listOf(WatchSleep("w2", ms(1, 23), ms(2, 6, 50), stages)), emptyList())
        // an earlier version's heart rate samples in the night (they stay in the database)
        val heart = db.trackerDao().insert(io.github.kaptanlimonata.iz.data.db.Tracker(name = "Nabız", type = io.github.kaptanlimonata.iz.domain.TrackerType.PASSIVE, color = 0xFFFFD6DCL, icon = "heart", builtinKey = "heart_rate"))
        db.passiveDao().insertAll((0 until 7).map { PassiveSample(trackerId = heart, startUtc = ms(2, 1) + it * 600_000L, endUtc = ms(2, 1) + it * 600_000L, zoneOffsetMin = 180, value = 50.0 + it, kind = "heart_rate", externalId = "h2@$it") })
        val sleep = field(BuiltinKey.SLEEP).id
        fun sample(kind: String, at: Long) = PassiveSample(trackerId = sleep, startUtc = at, endUtc = at, zoneOffsetMin = 180, value = 1.0, kind = kind)
        repo.addPassiveSample(sample(SleepServiceLog.SOURCES, ms(1, 23)))
        for (h in 1..4) repo.addPassiveSample(sample(SleepServiceLog.MOTION, ms(2, h)))
        repo.addPassiveSample(sample(SleepServiceLog.MOTION, ms(4, 2)))                  // night 4: no listened source
        val s = data.series(d(1), d(7), cfg)
        assertEquals(mapOf(d(2) to 450.0), s["sleep_duration"])
        assertEquals(mapOf(d(2) to 20.0), s["sleep_latency"])
        // (g) heart rate is not a status measure (status.md section 2), whatever the database holds
        assertNull(s["sleep_heart_rate"])
        assertEquals("4 events in 8 hours", mapOf(d(2) to 0.5), s["night_motion"])
    }

    @Test fun moodWaterSportAndStepsOnTheirDays(): Unit = runBlocking {
        val mood = field(BuiltinKey.MOOD).id
        repo.addMood(mood, MoodPoint(0.5f, 0.2f), t(2, 12), "")
        repo.addMood(mood, MoodPoint(-0.1f, 0.4f), t(2, 18), "")
        repo.addWater(t(2, 9), 250.0); repo.addWater(t(2, 23, 30), 500.0)
        val sport = field(BuiltinKey.SPORT)
        repo.updateTracker(sport.copy(createdAt = ms(1, 10)))
        repo.addPastSession(sport.id, t(2, 18), t(2, 19))
        repo.storeHealth(listOf(StepRecord("s1", ms(2, 0, 30), ms(2, 1), 1200, StepDevice.WATCH)), emptyList(), emptyList())
        val s = data.series(d(1), d(3), cfg)
        assertEquals(0.2, s["mood_valence"]!![d(2)]!!, 1e-6)
        assertEquals(0.3, s["mood_arousal"]!![d(2)]!!, 1e-6)
        assertEquals(mapOf(d(2) to 750.0), s["water"])
        assertEquals("sport starts on the field's day; a day without a session is 0", mapOf(d(1) to 0.0, d(2) to 60.0, d(3) to 0.0), s["sport_minutes"])
        assertEquals("00:30 local is still the 2nd", mapOf(d(2) to 1200.0), s["steps"])
    }

    @Test fun aMissingPermissionIsNoDataAndTheStatusIsComputedEveryTime(): Unit = runBlocking {
        val none = StatusAccess(usage = false, notifications = false, health = emptySet())
        assertEquals(setOf("screen_time", "notifications", "steps", "sleep_duration", "sleep_latency"), none.noData().keys)
        assertEquals(emptyMap<String, String>(), StatusAccess(true, true, HealthType.entries.toSet()).noData())
        val r = data.status(d(7), cfg, none)
        assertEquals(Level.LEARNING, r.level)
        assertEquals("usage_access", r.measures.first { it.key == "screen_time" }.noDataReason)
        assertEquals(MeasureState.LEARNING, r.measures.first { it.key == "waketime" }.state)
        assertEquals(d(7), r.measures.first { it.key == "waketime" }.evalDay)
        assertEquals(d(6), r.measures.first { it.key == "water" }.evalDay)
        assertFalse(r.dimensions.isEmpty())
    }

    /** A screen or notification day covered less than minCoverageHours is missing; a fully covered day counts. */
    @Test fun aPartlyCollectedDayIsMissingForScreenAndNotifications(): Unit = runBlocking {
        for (key in listOf(BuiltinKey.SCREEN, BuiltinKey.NOTIFICATIONS)) {
            val t = field(key).id
            val kind = if (key == BuiltinKey.SCREEN) io.github.kaptanlimonata.iz.domain.ScreenTime.SCREEN_ON else io.github.kaptanlimonata.iz.domain.NotificationRule.KIND
            fun row(a: Long, b: Long, k: String, v: Double?) = PassiveSample(trackerId = t, startUtc = a, endUtc = b, zoneOffsetMin = 180, value = v, kind = k)
            repo.addPassiveSample(row(ms(2, 10), ms(2, 10, 30), kind, 30.0))                                       // the 2nd: one hour collected
            repo.addPassiveSample(row(ms(2, 10), ms(2, 11), io.github.kaptanlimonata.iz.domain.PassiveValue.COVERAGE, null))
            repo.addPassiveSample(row(ms(3, 10), ms(3, 10, 30), kind, 30.0))                                       // the 3rd: the whole day
            repo.addPassiveSample(row(ms(3, 0), ms(4, 0), io.github.kaptanlimonata.iz.domain.PassiveValue.COVERAGE, null))
        }
        val s = data.series(d(1), d(4), cfg)
        assertEquals(mapOf(d(3) to 30.0), s["screen_time"])
        assertEquals(mapOf(d(3) to 30.0), s["notifications"])
    }
}
