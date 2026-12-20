package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.ui.design.Placement
import io.github.kaptanlimonata.iz.ui.design.PlacedStar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** design/iz2/README.md "Yeni yıldızın yeri": hex grid in the band, distance, boxes and link gap; farthest from its nearest star. */
class PlacementTest {
    private val fixed = listOf(
        PlacedStar("sleep", "Uyku", 128f, 252f),
        PlacedStar("mood", "Ruh hali", 292f, 190f, labelBottom = 98f),
        PlacedStar("location", "Konum", 262f, 604f),
    )
    private val links = listOf("sleep" to "mood")

    private fun segDist(px: Float, py: Float, a: PlacedStar, b: PlacedStar): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val t = (((px - a.x) * dx + (py - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
        return hypot(px - (a.x + t * dx), py - (a.y + t * dy))
    }

    @Test fun `a new star keeps its distances and lands on the grid inside the band`() {
        val r = Placement.place(fixed, links, listOf("kahve" to "Kahve"))
        val p = r.placed.single()
        assertTrue(p.x in 44f..363f && p.y in 196f..584f)
        assertEquals(0f, (p.y - 196f) % 58f, 1e-3f)
        for (s in fixed) assertTrue("${s.key} too close", hypot(p.x - s.x, p.y - s.y) >= 70f)
        assertTrue(segDist(p.x, p.y, fixed[0], fixed[1]) >= 40f)
        assertEquals(0f, r.extensionDp)
    }

    @Test fun `the same input gives the same place, and stars placed in turn do not collide`() {
        val names = (1..8).map { "f$it" to "Alan $it" }
        val a = Placement.place(fixed, links, names)
        val b = Placement.place(fixed, links, names)
        assertEquals(a, b)
        val all = fixed + a.placed
        for (i in all.indices) for (j in i + 1 until all.size)
            assertTrue("${all[i].key}/${all[j].key}", hypot(all[i].x - all[j].x, all[i].y - all[j].y) >= 70f)
    }

    @Test fun `a full band grows by one row at a time`() {
        val r = Placement.place(fixed, links, (1..25).map { "f$it" to "Uzun bir alan adı $it" })
        assertEquals(25, r.placed.size)
        assertTrue(r.extensionDp > 0f)
        assertEquals(0f, r.extensionDp % 58f, 1e-3f)
    }
}
