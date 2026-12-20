package io.github.kaptanlimonata.iz.data.repo

import androidx.room.withTransaction
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_SYSTEM
import io.github.kaptanlimonata.iz.data.db.ADDED_BY_USER
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.PlaceStay
import io.github.kaptanlimonata.iz.data.importer.TimelineParser
import io.github.kaptanlimonata.iz.data.repo.IzRepository.TimelineImport
import io.github.kaptanlimonata.iz.domain.Districts
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.StayDay
import io.github.kaptanlimonata.iz.domain.StayRow
import io.github.kaptanlimonata.iz.domain.StayRules
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Place stays and trips of the location field (`place_stays`). [IzRepository] exposes these; see its KDoc for the rules. */
internal class PlaceRecords(
    private val db: IzDatabase,
    private val config: TrackingConfig,
    private val locationTrackerId: suspend () -> Long,
) {
    private fun StayRow.toEntity(trackerId: Long, now: Long) = PlaceStay(
        trackerId = trackerId, startUtc = startMs, endUtc = endMs, zoneOffsetMin = offsetMin, kind = kind,
        provinceCode = place?.provinceCode, province = place?.province ?: if (kind == StayRow.STAY) StayRow.ABROAD else null,
        districtCode = place?.districtCode, district = place?.district,
        passedDistricts = passed.takeIf { it.isNotEmpty() }?.joinToString(","), source = SOURCE_TIMELINE, externalId = externalId,
        addedBy = ADDED_BY_SYSTEM, updatedAt = now,
    )

    suspend fun importTimeline(input: InputStream, districts: Districts): TimelineImport {
        val data = TimelineParser.parse(input)
        val rows = StayRules.rows(data, { lat, lng -> districts.locate(lat, lng, config.maxSnapMeters) }, config.stayMergeHours)
        val trackerId = locationTrackerId()
        val from = rows.minOfOrNull { it.startMs }; val to = rows.maxOfOrNull { it.endMs }
        val now = System.currentTimeMillis()
        db.withTransaction {
            if (from != null && to != null) db.placeStayDao().deleteTimelineOverlapping(trackerId, from, to)
            db.placeStayDao().insertAll(rows.map { it.toEntity(trackerId, now) })
        }
        val stays = rows.filter { it.kind == StayRow.STAY }
        val places = stays.mapNotNull { it.place }
        return TimelineImport(
            stays = stays.size, trips = rows.size - stays.size, abroadStays = stays.count { it.place == null },
            provinces = places.map { it.provinceCode }.toSet().size, districts = places.map { it.districtCode }.toSet().size,
            travelMinutes = rows.filter { it.kind == StayRow.TRAVEL }.sumOf { (it.endMs - it.startMs) / 60_000 }, fromUtc = from, toUtc = to,
        )
    }

    suspend fun addPlaceStay(place: Place?, start: LocalDateTime, end: LocalDateTime, offset: ZoneOffset): Long? {
        if (!end.isAfter(start)) return null
        return db.placeStayDao().insert(PlaceStay(
            trackerId = locationTrackerId(), startUtc = start.toInstant(offset).toEpochMilli(), endUtc = end.toInstant(offset).toEpochMilli(),
            zoneOffsetMin = offset.totalSeconds / 60, kind = StayRow.STAY, provinceCode = place?.provinceCode, province = place?.province ?: StayRow.ABROAD,
            districtCode = place?.districtCode, district = place?.district, source = SOURCE_MANUAL, addedBy = ADDED_BY_USER,
        ))
    }

    suspend fun deletePlaceStay(id: Long): Boolean = db.placeStayDao().get(id)?.let { db.placeStayDao().delete(it); true } ?: false

    fun observePlaceStays(): Flow<List<PlaceStay>> = flow { emitAll(db.placeStayDao().observeAll(locationTrackerId())) }

    suspend fun placeDays(from: LocalDate, to: LocalDate): Map<LocalDate, StayDay> {
        val rows = db.placeStayDao().getAll(locationTrackerId()).map { p ->
            val place = p.districtCode?.let { Place(p.provinceCode ?: "", p.province ?: "", it, p.district ?: "") }
            StayRow(p.startUtc, p.endUtc, p.zoneOffsetMin ?: 0, p.kind, place, p.passedDistricts?.split(',').orEmpty())
        }
        return StayRules.byDay(rows, from, to)
    }

    private companion object {
        /** `place_stays.source` values. */
        const val SOURCE_TIMELINE = "timeline"
        const val SOURCE_MANUAL = "manual"
    }
}
