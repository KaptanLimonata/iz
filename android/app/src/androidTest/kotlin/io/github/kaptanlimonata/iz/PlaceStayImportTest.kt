package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Districts
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Slice 6's data side (architecture/tracking.md section 1 "Konum", section 7 `place_stays`): a Timeline file becomes
 * stays and trips with province and district only, a second import of the same or an overlapping export does not
 * duplicate, the user's own stays stay, and no coordinate is stored. The sample is synthetic (public district centres).
 */
@RunWith(AndroidJUnit4::class)
class PlaceStayImportTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val districts by lazy { Districts.read(ctx.assets.open("districts.bin").readBytes()) }

    private fun file(lastVisitEnd: String) = """{"semanticSegments":[
      {"startTime":"2026-12-10T08:00:00.000+03:00","endTime":"2026-12-10T12:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,
       "visit":{"hierarchyLevel":0,"topCandidate":{"placeLocation":{"latLng":"39.9050°, 41.2650°"}}}},
      {"startTime":"2026-12-10T09:00:00.000+03:00","endTime":"2026-12-10T10:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,
       "visit":{"hierarchyLevel":1,"topCandidate":{"placeLocation":{"latLng":"39.9050°, 41.2650°"}}}},
      {"startTime":"2026-12-10T12:00:00.000+03:00","endTime":"2026-12-10T17:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,
       "activity":{"start":{"latLng":"39.9050°, 41.2650°"},"end":{"latLng":"38.4950°, 43.3800°"}}},
      {"startTime":"2026-12-10T12:00:00.000+03:00","endTime":"2026-12-10T17:00:00.000+03:00",
       "timelinePath":[{"point":"39.7190°, 43.0510°","time":"2026-12-10T13:30:00.000+03:00"}]},
      {"startTime":"2026-12-10T17:00:00.000+03:00","endTime":"$lastVisitEnd","startTimeTimezoneUtcOffsetMinutes":180,
       "visit":{"hierarchyLevel":0,"topCandidate":{"placeLocation":{"latLng":"38.4950°, 43.3800°"}}}},
      {"startTime":"2026-12-12T10:00:00.000+02:00","endTime":"2026-12-12T18:00:00.000+02:00","startTimeTimezoneUtcOffsetMinutes":120,
       "visit":{"hierarchyLevel":0,"topCandidate":{"placeLocation":{"latLng":"44.4268°, 26.1025°"}}}}],
      "rawSignals":[]}"""

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty()
    }

    @After fun close() = db.close()

    private suspend fun rows() = db.placeStayDao().getAll(repo.allTrackers().single { it.builtinKey == "location" }.id)

    @Test fun aTimelineFileBecomesStaysAndTripsWithDistrictsOnly(): Unit = runBlocking {
        val r = repo.importTimeline(file("2026-12-10T23:00:00.000+03:00").byteInputStream(), districts)
        assertEquals(3, r.stays); assertEquals(1, r.trips); assertEquals(1, r.abroadStays); assertEquals(300L, r.travelMinutes)
        val all = rows()
        assertEquals(4, all.size)
        val yakutiye = all.first { it.kind == "stay" && it.districtCode == "TUR.025.020" }
        assertEquals("Erzurum", yakutiye.province); assertEquals(180, yakutiye.zoneOffsetMin); assertEquals("timeline", yakutiye.source); assertEquals("system", yakutiye.addedBy)
        val trip = all.single { it.kind == "travel" }
        assertNull(trip.districtCode)
        assertEquals(listOf("TUR.025.020", "TUR.065.009"), trip.passedDistricts!!.split(',').let { listOf(it.first(), it.last()) })
        val abroad = all.single { it.province == "yurt dışı" }
        assertNull(abroad.districtCode); assertEquals(120, abroad.zoneOffsetMin)
        val days = repo.placeDays(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12))
        assertEquals(240L, days[LocalDate.of(2026, 12, 10)]!!.minutes.entries.single { it.key?.districtCode == "TUR.025.020" }.value)
        assertEquals(300L, days[LocalDate.of(2026, 12, 10)]!!.travelMinutes)
    }

    @Test fun importingAgainOrAnOverlappingExportDoesNotDuplicateAndKeepsOwnStays(): Unit = runBlocking {
        repo.importTimeline(file("2026-12-10T23:00:00.000+03:00").byteInputStream(), districts)
        val own = repo.addPlaceStay(Place("TUR.065", "Van", "TUR.065.009", "İpekyolu"), LocalDateTime.of(2026, 12, 11, 9, 0), LocalDateTime.of(2026, 12, 11, 12, 0), ZoneOffset.ofHours(3))
        assertNotNull(own)
        repo.importTimeline(file("2026-12-10T23:00:00.000+03:00").byteInputStream(), districts)
        assertEquals("the same file again", 5, rows().size)
        repo.importTimeline(file("2026-12-11T07:30:00.000+03:00").byteInputStream(), districts)
        val all = rows()
        assertEquals("a newer export with a longer last visit", 5, all.size)
        assertEquals(1, all.count { it.source == "manual" })
        assertEquals("the visit's new end", 1, all.count { it.kind == "stay" && it.districtCode == "TUR.065.009" && it.source == "timeline" })
        assertNull("an end before the start is refused", repo.addPlaceStay(null, LocalDateTime.of(2026, 12, 11, 12, 0), LocalDateTime.of(2026, 12, 11, 9, 0), ZoneOffset.ofHours(3)))
        assertTrue(repo.deletePlaceStay(own!!)); assertFalse(repo.deletePlaceStay(own))
    }

    @Test fun noCoordinateIsStored(): Unit = runBlocking {
        repo.importTimeline(file("2026-12-10T23:00:00.000+03:00").byteInputStream(), districts)
        val columns = db.query(androidx.sqlite.db.SimpleSQLiteQuery("PRAGMA table_info(place_stays)"), null).use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
        assertTrue(columns.toString(), columns.none { it.contains("lat", ignoreCase = true) || it.contains("lng", ignoreCase = true) })
        val text = rows().joinToString { it.toString() }
        for (needle in listOf("39.90", "41.26", "38.49", "43.38", "39.71", "43.05", "44.42", "26.10", "°")) assertFalse(needle, needle in text)
    }
}
