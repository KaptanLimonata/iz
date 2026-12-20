package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.data.importer.TimelineParser
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.StayRow
import io.github.kaptanlimonata.iz.domain.StayRules
import io.github.kaptanlimonata.iz.domain.TimelineActivity
import io.github.kaptanlimonata.iz.domain.TimelineData
import io.github.kaptanlimonata.iz.domain.TimelinePoint
import io.github.kaptanlimonata.iz.domain.TimelineVisit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * The Timeline file and the stay rule (architecture/tracking.md section 1, "Kalış kuralı"). The sample is synthetic in
 * the file's real shape (the export's field names, values invented: public district centres); no personal
 * coordinate is in the repository.
 */
class TimelineStaysTest {
    private val a = Place("P1", "İl 1", "D1", "İlçe A"); private val b = Place("P1", "İl 1", "D2", "İlçe B"); private val c = Place("P2", "İl 2", "D3", "İlçe C")
    /** Test geography: latitude 1.x is A, 2.x B, 3.x C, anything else abroad. */
    private val locate: (Double, Double) -> Place? = { lat, _ -> when (lat.toInt()) { 1 -> a; 2 -> b; 3 -> c; else -> null } }
    private fun ms(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()
    private fun visit(from: String, to: String, lat: Double, level: Int = 0) = TimelineVisit(ms(from), ms(to), 180, lat, 30.0, level)

    @Test fun `the parser reads visits, activities and path points in the export's shape and skips raw signals`() {
        val json = """{"semanticSegments":[
          {"startTime":"2026-12-10T08:00:00.000+03:00","endTime":"2026-12-10T12:00:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,"endTimeTimezoneUtcOffsetMinutes":180,
           "visit":{"hierarchyLevel":0,"probability":0.9,"topCandidate":{"placeId":"x","semanticType":"UNKNOWN","probability":0.8,"placeLocation":{"latLng":"39.9050°, 41.2650°"}}}},
          {"startTime":"2026-12-10T12:00:00.000+03:00","endTime":"2026-12-10T12:30:00.000+03:00","startTimeTimezoneUtcOffsetMinutes":180,"endTimeTimezoneUtcOffsetMinutes":180,
           "activity":{"start":{"latLng":"39.9050°, 41.2650°"},"end":{"latLng":"38.4950°, 43.3800°"},"distanceMeters":300000.0,"probability":0.9,"topCandidate":{"type":"IN_PASSENGER_VEHICLE","probability":0.9}}},
          {"startTime":"2026-12-10T10:00:00.000+03:00","endTime":"2026-12-10T12:00:00.000+03:00",
           "timelinePath":[{"point":"39.9050°, 41.2650°","time":"2026-12-10T10:01:00.000+03:00"},{"point":"-33.5°, -70.25°","time":"2026-12-10T11:00:00.000+03:00"}]},
          {"startTime":"2026-12-10T13:00:00.000+03:00","endTime":"2026-12-10T14:00:00.000+03:00","timelineMemory":{"trip":{"distanceFromOriginKms":3,"destinations":[]}}}],
          "rawSignals":[{"position":{"LatLng":"1.0°, 2.0°"}}],"userLocationProfile":{"frequentPlaces":[]}}"""
        val d = TimelineParser.parse(json.byteInputStream())
        assertEquals(1, d.visits.size); assertEquals(1, d.activities.size); assertEquals(2, d.points.size)
        val v = d.visits.single()
        assertEquals(ms("2026-12-10T05:00:00Z"), v.startMs); assertEquals(180, v.offsetMin); assertEquals(39.9050, v.lat, 1e-9); assertEquals(41.2650, v.lng, 1e-9)
        assertEquals(38.4950, d.activities.single().endLat, 1e-9)
        assertEquals(-33.5, d.points[1].lat, 1e-9); assertEquals(-70.25, d.points[1].lng, 1e-9)
    }

    @Test fun `a visit is a stay, a nested visit adds nothing, an activity is a trip through the districts of its points`() {
        val data = TimelineData(
            listOf(visit("2026-12-10T08:00+03:00", "2026-12-10T12:00+03:00", 1.5), visit("2026-12-10T09:00+03:00", "2026-12-10T10:00+03:00", 1.5, level = 1),
                visit("2026-12-10T12:30+03:00", "2026-12-10T18:00+03:00", 3.5)),
            listOf(TimelineActivity(ms("2026-12-10T12:00+03:00"), ms("2026-12-10T12:30+03:00"), 180, 1.5, 30.0, 3.5, 30.0)),
            listOf(TimelinePoint(ms("2026-12-10T12:10+03:00"), 2.5, 30.0), TimelinePoint(ms("2026-12-10T12:20+03:00"), 2.6, 30.0), TimelinePoint(ms("2026-12-10T15:00+03:00"), 9.0, 30.0)),
        )
        val rows = StayRules.rows(data, locate, mergeHours = 6)
        assertEquals(listOf(StayRow.STAY, StayRow.TRAVEL, StayRow.STAY), rows.map { it.kind })
        assertEquals(listOf(a, null, c), rows.map { it.place })
        assertEquals(listOf("D1", "D2", "D3"), rows[1].passed)
        assertEquals("stay:${ms("2026-12-10T08:00+03:00")}:${ms("2026-12-10T12:00+03:00")}", rows[0].externalId)
    }

    @Test fun `two stays in one district merge across a gap under stayMergeHours, not across a trip or a longer gap`() {
        val v1 = visit("2026-12-10T08:00+03:00", "2026-12-10T12:00+03:00", 1.5)
        val v2 = visit("2026-12-10T13:00+03:00", "2026-12-10T17:00+03:00", 1.2)
        val merged = StayRules.rows(TimelineData(listOf(v1, v2), emptyList(), emptyList()), locate, 6)
        assertEquals(1, merged.size)
        assertEquals(ms("2026-12-10T08:00+03:00") to ms("2026-12-10T17:00+03:00"), merged.single().startMs to merged.single().endMs)
        val trip = TimelineActivity(ms("2026-12-10T12:10+03:00"), ms("2026-12-10T12:40+03:00"), 180, 1.5, 30.0, 1.2, 30.0)
        assertEquals(3, StayRules.rows(TimelineData(listOf(v1, v2), listOf(trip), emptyList()), locate, 6).size)
        val late = visit("2026-12-10T19:00+03:00", "2026-12-10T20:00+03:00", 1.2)
        assertEquals("a 7 h gap does not merge", 2, StayRules.rows(TimelineData(listOf(v1, late), emptyList(), emptyList()), locate, 6).size)
        assertEquals("0 merges nothing", 2, StayRules.rows(TimelineData(listOf(v1, v2), emptyList(), emptyList()), locate, 0).size)
    }

    @Test fun `abroad is a stay without a district and an unrecorded stretch is no stay`() {
        val rows = StayRules.rows(TimelineData(listOf(visit("2026-12-10T08:00+03:00", "2026-12-10T10:00+03:00", 9.5),
            visit("2026-12-11T08:00+03:00", "2026-12-11T10:00+03:00", 1.5)), emptyList(), emptyList()), locate, 6)
        assertEquals(2, rows.size); assertNull(rows[0].place)
        val days = StayRules.byDay(rows, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11))
        assertEquals(mapOf<Place?, Long>(null to 120L), days[LocalDate.of(2026, 12, 10)]!!.minutes)
        assertEquals(120L, days[LocalDate.of(2026, 12, 11)]!!.minutes[a])
    }

    @Test fun `a day's total splits stays and trips at local midnight`() {
        val rows = StayRules.rows(TimelineData(
            listOf(visit("2026-12-10T22:00+03:00", "2026-12-11T02:00+03:00", 1.5), visit("2026-12-11T02:30+03:00", "2026-12-11T05:00+03:00", 3.5)),
            listOf(TimelineActivity(ms("2026-12-11T02:00+03:00"), ms("2026-12-11T02:30+03:00"), 180, 1.5, 30.0, 3.5, 30.0)), emptyList()), locate, 6)
        val days = StayRules.byDay(rows, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11))
        assertEquals(120L, days[LocalDate.of(2026, 12, 10)]!!.minutes[a])
        assertEquals(120L, days[LocalDate.of(2026, 12, 11)]!!.minutes[a])
        assertEquals(150L, days[LocalDate.of(2026, 12, 11)]!!.minutes[c])
        assertEquals(30L, days[LocalDate.of(2026, 12, 11)]!!.travelMinutes)
        assertTrue(days[LocalDate.of(2026, 12, 10)]!!.travelMinutes == 0L)
    }

    @Test fun `the location numbers come from tracking json with their ranges`() {
        val shipped = io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse(java.io.File("src/main/assets/tracking.json").readText()) { throw AssertionError(it) }
        assertEquals(Triple(50, 1500, 6), Triple(shipped.simplifyMeters, shipped.maxSnapMeters, shipped.stayMergeHours))
        val log = ArrayList<String>()
        val bad = io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse("""{"location":{"simplifyMeters":9,"maxSnapMeters":5001,"stayMergeHours":25}}""") { log += it }
        assertEquals(Triple(50, 1500, 6), Triple(bad.simplifyMeters, bad.maxSnapMeters, bad.stayMergeHours))
        assertEquals(3, log.size)
        val edge = io.github.kaptanlimonata.iz.tracking.TrackingConfig.parse("""{"location":{"simplifyMeters":500,"maxSnapMeters":0,"stayMergeHours":0}}""") { throw AssertionError(it) }
        assertEquals(Triple(500, 0, 0), Triple(edge.simplifyMeters, edge.maxSnapMeters, edge.stayMergeHours))
    }
}
