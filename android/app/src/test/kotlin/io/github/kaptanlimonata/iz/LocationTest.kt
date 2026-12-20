package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.data.importer.LocationTextParser
import io.github.kaptanlimonata.iz.domain.LocDay
import io.github.kaptanlimonata.iz.domain.LocationStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The location diary on an invented sample file (location_2026.txt): two homes, a holiday place and the towns between. */
class LocationTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).readText()
    private val today = LocalDate.of(2026, 9, 11)
    private val sample by lazy { LocationTextParser.parse(res("location_2026.txt"), today) }
    private val timeline by lazy { LocationStats.timeline(sample.days.map { LocDay(it.key, it.value) }, today) }

    @Test fun `sample file parses into blocks and explicit days`() {
        assertEquals(0, sample.problems.size)
        assertEquals(24, sample.blocks.size)
        assertEquals(23, sample.days.size) // 19 Haziran appears twice and is merged
        assertEquals(listOf("İzmir", "Manisa", "Uşak", "Konya"), sample.days[LocalDate.of(2026, 6, 19)])
        assertEquals(listOf("Konya"), sample.days[LocalDate.of(2026, 8, 31)])
        val open = sample.blocks.last()
        assertEquals(LocalDate.of(2026, 8, 31), open.start)
        assertEquals(today, open.end)
    }

    @Test fun `timeline carries the last place forward`() {
        assertEquals(254, timeline.size)
        assertEquals(LocalDate.of(2026, 1, 1), timeline.first().date)
        assertEquals(today, timeline.last().date)
        val feb1 = timeline.first { it.date == LocalDate.of(2026, 2, 1) }
        assertEquals(listOf("İzmir"), feb1.places)
        assertTrue(!feb1.explicit)
        assertEquals(23, timeline.count { it.explicit })
    }

    @Test fun `stays and counts match the diary`() {
        val stays = LocationStats.stays(timeline)
        assertEquals(12, stays.size)
        val cur = LocationStats.currentStay(timeline)!!
        assertEquals("Konya", cur.place)
        assertEquals(LocalDate.of(2026, 8, 30), cur.start)
        assertEquals(13, cur.days)
        val longest = LocationStats.longestStay(timeline)!!
        assertEquals("İzmir", longest.place)
        assertEquals(48, longest.days)
        assertEquals(listOf("İzmir" to 188, "Konya" to 56, "Muğla" to 10), LocationStats.daysPerPlace(timeline))
        assertEquals(11, LocationStats.journeyDays(timeline).size)
        val transit = LocationStats.transitCounts(timeline).toMap()
        assertEquals(7, transit["Manisa"]); assertEquals(7, transit["Uşak"])
        assertEquals(4, transit["Aydın"])
        assertEquals(null, transit["İzmir"]); assertEquals(null, transit["Konya"]); assertEquals(null, transit["Muğla"])
    }

    @Test fun `known places are ordered by frequency`() {
        val places = LocationStats.knownPlaces(sample.days.map { LocDay(it.key, it.value) })
        assertEquals(listOf("İzmir", "Konya", "Manisa", "Uşak", "Muğla", "Aydın"), places)
    }

    @Test fun `range end before start is clamped and open range uses today`() {
        val r = LocationTextParser.parse("5 Mart 2026 - 3 Mart 2026\nSivas\n\n10 Mart 2026 -\nTokat\n", today)
        assertEquals(LocalDate.of(2026, 3, 5), r.blocks[0].end)
        assertEquals(today, r.blocks[1].end)
    }
}
