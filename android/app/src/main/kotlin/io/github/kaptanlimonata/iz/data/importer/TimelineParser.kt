package io.github.kaptanlimonata.iz.data.importer

import io.github.kaptanlimonata.iz.domain.TimelineActivity
import io.github.kaptanlimonata.iz.domain.TimelineData
import io.github.kaptanlimonata.iz.domain.TimelinePoint
import io.github.kaptanlimonata.iz.domain.TimelineVisit
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream
import java.time.OffsetDateTime

/**
 * Google Maps Timeline's on-device export (architecture/tracking.md section 1, "Dosya biçimi"; field names read from
 * a real export): `semanticSegments` with `visit` (`topCandidate.placeLocation.latLng`, `hierarchyLevel`),
 * `activity` (`start.latLng`, `end.latLng`) and `timelinePath` (`point`, `time`); times are ISO 8601 with their offset,
 * coordinates text like `"38.4950°, 43.3800°"`. The file is read as a stream into these few fields only:
 * `rawSignals` and `userLocationProfile` are skipped, and no coordinate leaves the returned data (İz stores districts).
 */
object TimelineParser {
    @Serializable private class LatLng(val latLng: String? = null)
    @Serializable private class Candidate(val placeLocation: LatLng? = null)
    @Serializable private class Visit(val hierarchyLevel: Int = 0, val topCandidate: Candidate? = null)
    @Serializable private class Activity(val start: LatLng? = null, val end: LatLng? = null)
    @Serializable private class PathPoint(val point: String? = null, val time: String? = null)
    @Serializable private class Segment(
        val startTime: String? = null, val endTime: String? = null,
        val startTimeTimezoneUtcOffsetMinutes: Int? = null,
        val visit: Visit? = null, val activity: Activity? = null, val timelinePath: List<PathPoint>? = null,
    )
    @Serializable private class File(val semanticSegments: List<Segment> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    /** "38.4950°, 43.3800°" → (38.4950, 43.3800); null when it is not one. */
    fun latLng(s: String?): Pair<Double, Double>? {
        val parts = s?.replace("°", "")?.split(',')?.map { it.trim().toDoubleOrNull() } ?: return null
        if (parts.size != 2 || parts[0] == null || parts[1] == null) return null
        return parts[0]!! to parts[1]!!
    }

    private fun time(s: String?): OffsetDateTime? = s?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }

    @OptIn(ExperimentalSerializationApi::class)
    fun parse(input: InputStream): TimelineData {
        val file = json.decodeFromStream(File.serializer(), input)
        val visits = ArrayList<TimelineVisit>(); val activities = ArrayList<TimelineActivity>(); val points = ArrayList<TimelinePoint>()
        for (s in file.semanticSegments) {
            val start = time(s.startTime); val end = time(s.endTime)
            val offset = s.startTimeTimezoneUtcOffsetMinutes ?: start?.offset?.totalSeconds?.div(60) ?: 0
            if (start != null && end != null) {
                s.visit?.let { v ->
                    latLng(v.topCandidate?.placeLocation?.latLng)?.let { (lat, lng) ->
                        visits += TimelineVisit(start.toInstant().toEpochMilli(), end.toInstant().toEpochMilli(), offset, lat, lng, v.hierarchyLevel)
                    }
                }
                s.activity?.let { a ->
                    val from = latLng(a.start?.latLng); val to = latLng(a.end?.latLng)
                    if (from != null && to != null)
                        activities += TimelineActivity(start.toInstant().toEpochMilli(), end.toInstant().toEpochMilli(), offset, from.first, from.second, to.first, to.second)
                }
            }
            s.timelinePath?.forEach { p ->
                val t = time(p.time); val ll = latLng(p.point)
                if (t != null && ll != null) points += TimelinePoint(t.toInstant().toEpochMilli(), ll.first, ll.second)
            }
        }
        return TimelineData(visits, activities, points)
    }
}
