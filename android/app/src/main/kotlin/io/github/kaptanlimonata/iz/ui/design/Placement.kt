package io.github.kaptanlimonata.iz.ui.design

/** A star on the 407 × 904 dp sky; [labelBottom] is how far below the centre its label reaches (50; mood with its rhythm dots 98). */
data class PlacedStar(val key: String, val name: String, val x: Float, val y: Float, val labelBottom: Float = 50f)

data class PlacementResult(val placed: List<PlacedStar>, val extensionDp: Float)

/**
 * design/iz2/README.md "Yeni yıldızın yeri" (tokens placement): candidates on a hex grid in the band (rows 58 apart,
 * columns 74, odd rows shifted half a column); a candidate is free when it is at least 70 from every star, its star
 * box (±14) and label box (width max(46, 7.4 × name length + 14), 16 to labelBottom below) meet no other star's
 * boxes, and it is at least 40 from every link line. Of the free ones the farthest from its nearest star wins; ties
 * go up, then left. With none free the band grows by one row (the passive constellation moves down as much).
 */
object Placement {
    private const val X0 = 44f; private const val X1 = 363f; private const val Y0 = 196f; private const val Y1 = 584f
    private const val ROW = 58f; private const val COL = 74f; private const val MIN_DIST = 70f; private const val LINK_GAP = 40f

    private data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
        fun meets(o: Box) = l < o.r && o.l < r && t < o.b && o.t < b
    }

    private fun boxes(s: PlacedStar): List<Box> {
        val w = maxOf(46f, s.name.length * 7.4f + 14f)
        return listOf(Box(s.x - 14f, s.y - 14f, s.x + 14f, s.y + 14f), Box(s.x - w / 2, s.y + 16f, s.x + w / 2, s.y + s.labelBottom))
    }

    private fun dist(ax: Float, ay: Float, bx: Float, by: Float) = kotlin.math.hypot(ax - bx, ay - by)

    private fun segDist(px: Float, py: Float, a: PlacedStar, b: PlacedStar): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((px - a.x) * dx + (py - a.y) * dy) / len2).coerceIn(0f, 1f)
        return dist(px, py, a.x + t * dx, a.y + t * dy)
    }

    fun place(fixed: List<PlacedStar>, links: List<Pair<String, String>>, new: List<Pair<String, String>>): PlacementResult {
        val stars = fixed.toMutableList()
        val placed = mutableListOf<PlacedStar>()
        var extension = 0f
        for ((key, name) in new) {
            while (true) {
                val segments = links.mapNotNull { (a, b) -> stars.firstOrNull { it.key == a }?.let { sa -> stars.firstOrNull { it.key == b }?.let { sa to it } } }
                var best: PlacedStar? = null
                var bestD = -1f
                var row = 0
                var y = Y0
                while (y <= Y1 + extension) {
                    var x = X0 + if (row % 2 == 1) COL / 2 else 0f
                    while (x <= X1) {
                        val cand = PlacedStar(key, name, x, y)
                        val nearest = stars.minOfOrNull { dist(x, y, it.x, it.y) } ?: Float.MAX_VALUE
                        val free = nearest >= MIN_DIST &&
                            boxes(cand).none { c -> stars.any { s -> boxes(s).any { it.meets(c) } } } &&
                            segments.all { (a, b) -> segDist(x, y, a, b) >= LINK_GAP }
                        // ties go up, then left: candidates are visited top to bottom, left to right, so only a farther one replaces
                        if (free && nearest > bestD) { best = cand; bestD = nearest }
                        x += COL
                    }
                    y += ROW; row++
                }
                if (best != null) { stars += best; placed += best; break }
                extension += ROW
            }
        }
        return PlacementResult(placed, extension)
    }
}
