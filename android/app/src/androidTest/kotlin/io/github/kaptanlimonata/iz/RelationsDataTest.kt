package io.github.kaptanlimonata.iz

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.relations.RelationsData
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.MoodPalette
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.NightState
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.SleepStage
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.tracking.SleepServiceLog
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * The relations' data (architecture/tracking.md section 8): each awake day with the merged night that opens it, the
 * watch's sleep and latency, the day's mood, steps and stays, the screen before falling asleep; the bridge's
 * get_day carries the day's relation rows with mood only as a colour. In +03:00 so a UTC slip shows.
 */
@RunWith(AndroidJUnit4::class)
class RelationsDataTest {
    private val saved = TimeZone.getDefault()
    private lateinit var zone: ZoneId
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private fun ms(day: Int, h: Int, m: Int = 0) = t(day, h, m).atZone(zone).toInstant().toEpochMilli()
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private suspend fun field(key: String) = repo.allTrackers().first { it.builtinKey == key }.id
    private val all = StatusAccess(true, true, io.github.kaptanlimonata.iz.domain.HealthType.entries.toSet())

    @Before fun open(): Unit = runBlocking {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+03:00"))
        zone = ZoneId.systemDefault()
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty(); repo.ensureBuiltins(); repo.ensurePassiveTrackers(); repo.ensureHealthTrackers()
        val sleep = field(BuiltinKey.SLEEP)
        repo.addSleep(sleep, t(9, 23), t(10, 7))
        // the night opening the 11th, split: 23:00-03:00 and 03:10-07:30
        repo.addSleep(sleep, t(10, 23), t(11, 3)); repo.addSleep(sleep, t(11, 3, 10), t(11, 7, 30))
        // the watch: asleep 23:20-07:20 (480 min)
        val stages = listOf(SleepStage(ms(10, 23), ms(10, 23, 20), SleepStage.AWAKE_IN_BED), SleepStage(ms(10, 23, 20), ms(11, 7, 20), SleepStage.LIGHT))
        repo.storeHealth(listOf(StepRecord("s1", ms(11, 10), ms(11, 11), 6400, StepDevice.WATCH)), listOf(WatchSleep("w", ms(10, 23), ms(11, 7, 30), stages)), emptyList())
        // the screen: on 22:50-23:10 (crossing bedtime), covered all evening
        val screen = field(BuiltinKey.SCREEN)
        fun row(a: Long, b: Long, kind: String) = PassiveSample(trackerId = screen, startUtc = a, endUtc = b, zoneOffsetMin = 180, value = (b - a) / 60_000.0, kind = kind)
        repo.addPassiveSample(row(ms(10, 22, 50), ms(10, 23, 10), "screen_on"))
        repo.addPassiveSample(row(ms(10, 18), ms(11, 9), "coverage"))
        // mood on the 11th: first at 09:00, then 13:00
        val mood = field(BuiltinKey.MOOD)
        repo.addMood(mood, MoodPoint(0.5f, 0.2f), t(11, 9), ""); repo.addMood(mood, MoodPoint(-0.2f, 0.4f), t(11, 13), "")
        repo.addPlaceStay(Place("TUR.034", "İstanbul", "TUR.034.023", "Kadiköy"), t(11, 8), t(11, 20), ZoneOffset.ofHours(3))
    }

    @After fun close() { db.close(); TimeZone.setDefault(saved) }

    @Test fun eachAwakeDayCarriesTheMergedNightAndTheDaysRecords(): Unit = runBlocking {
        val r = RelationsData(repo, zone).compute(d(10), d(12), all)
        val m = r.morning.rows.associateBy { it.date }
        assertEquals(NightState.NIGHT, m[d(11)]!!.state)
        assertEquals("the merged night's bedtime", t(10, 23).toEpochMinutes(), m[d(11)]!!.bedMin)
        assertEquals(480.0, m[d(11)]!!.sleepMinutes!!, 1e-9)
        assertEquals(20L, m[d(11)]!!.latency)
        assertEquals(MoodPoint(0.5f, 0.2f), m[d(11)]!!.firstMood)
        assertEquals("no wake-up on the 12th", NightState.SABAHLAMA, m[d(12)]!!.state)
        val screen = r.screen.rows.single { it.date == d(11) }
        assertEquals("23:00-23:10 on the screen after bedtime", 10L, screen.a); assertEquals("screen off 23:10, asleep 23:20", 10L, screen.k)
        val place = r.places.rows.single { it.date == d(11) }
        assertEquals(6400.0, place.steps!!, 0.0); assertEquals("TUR.034.023", place.places.single().first!!.districtCode); assertEquals(720L, place.places.single().second)
        assertEquals(4, r.rhythm.rows.single { it.date == d(11) }.positions.size)
    }

    @Test fun withoutUsageAccessTheScreenRelationSaysSo(): Unit = runBlocking {
        val r = RelationsData(repo, zone).compute(d(11), d(11), all.copy(usage = false))
        assertEquals("no_access", r.screen.rows.single().why)
    }

    @Test fun theBridgesDayCarriesItsRelationRowsWithMoodOnlyAsColour(): Unit = runBlocking {
        val api = BridgeApi(db, repo, nowLocal = { t(12, 12) }, relations = { RelationsData(repo, zone) to all })
        val day = Json.parseToJsonElement(api.read(Uri.parse("content://x/day?day=${d(11).toEpochDay()}"))).jsonObject
        val rel = day["relations"]!!.jsonObject
        assertEquals(MoodPalette.hex(MoodPoint(0.5f, 0.2f)), rel["morningColor"]!!.jsonPrimitive.content)
        assertEquals(480.0, rel["night"]!!.jsonObject["sleepMinutes"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(10L, rel["screen"]!!.jsonObject["afterBedMinutes"]!!.jsonPrimitive.content.toLong())
        assertTrue("no heart rate relation on the bridge (test (h))", "heart" !in rel)
        val text = rel.toString()
        assertFalse("no valence or arousal number", text.contains("valence") || text.contains("arousal") || text.contains("0.5"))
        assertTrue(rel["rhythmColors"]!!.jsonArray.size == 4)
        assertNull(Json.parseToJsonElement(BridgeApi(db, repo, nowLocal = { t(12, 12) }).read(Uri.parse("content://x/day?day=${d(11).toEpochDay()}"))).jsonObject["relations"])
    }
}
