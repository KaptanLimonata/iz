package io.github.kaptanlimonata.iz.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.hypot

/** A district of Türkiye with its province (COD-AB codes and names, as districts.bin carries them). */
data class Place(val provinceCode: String, val province: String, val districtCode: String, val district: String)

/**
 * Türkiye's districts from the embedded `assets/districts.bin` (architecture/tracking.md section 1, "Gömülü sınır
 * dosyası"; written by `tools/districts`) and the rule "Koordinattan il ve ilçe": the district whose polygon holds the
 * point (even-odd, holes count); if none (coast, border line, simplification margin) the district with the nearest
 * boundary within [locate]'s maxSnapMeters; else null, which the app shows as "yurt dışı" (the file covers Türkiye only).
 * Everything happens on the phone, without the internet.
 */
class Districts private constructor(
    val source: String,
    val license: String,
    val validFrom: String,
    val simplifyMeters: Int,
    private val shapes: List<Shape>,
) {
    /** Polygons as rings of microdegrees: lat at even, lng at odd positions; the outer ring first. */
    private class Shape(val place: Place, val minLat: Int, val minLng: Int, val maxLat: Int, val maxLng: Int, val polygons: List<List<IntArray>>)

    val places: List<Place> get() = shapes.map { it.place }

    fun locate(lat: Double, lng: Double, maxSnapMeters: Int): Place? {
        val y = Math.round(lat * 1e6).toInt(); val x = Math.round(lng * 1e6).toInt()
        for (s in shapes) {
            if (y < s.minLat || y > s.maxLat || x < s.minLng || x > s.maxLng) continue
            if (s.polygons.any { poly -> inside(y, x, poly[0]) && poly.drop(1).none { inside(y, x, it) } }) return s.place
        }
        if (maxSnapMeters <= 0) return null
        val ky = M_PER_DEG_LAT; val kx = M_PER_DEG_LAT * cos(Math.toRadians(lat))
        val padY = (maxSnapMeters / ky * 1e6).toInt() + 1; val padX = (maxSnapMeters / kx * 1e6).toInt() + 1
        var best: Place? = null; var bestD = maxSnapMeters.toDouble()
        for (s in shapes) {
            if (y < s.minLat - padY || y > s.maxLat + padY || x < s.minLng - padX || x > s.maxLng + padX) continue
            for (poly in s.polygons) for (ring in poly) {
                var i = 0
                while (i + 3 < ring.size) {
                    val d = segment((ring[i] - y) / 1e6 * ky, (ring[i + 1] - x) / 1e6 * kx, (ring[i + 2] - y) / 1e6 * ky, (ring[i + 3] - x) / 1e6 * kx)
                    if (d <= bestD) { bestD = d; best = s.place }
                    i += 2
                }
            }
        }
        return best
    }

    companion object {
        /** Meters per degree of latitude (the tool uses the same scale). */
        private const val M_PER_DEG_LAT = 110_574.0

        /** Even-odd ray casting on one ring (microdegrees). */
        private fun inside(y: Int, x: Int, ring: IntArray): Boolean {
            var c = false
            var i = 0
            while (i + 3 < ring.size) {
                val y1 = ring[i]; val x1 = ring[i + 1]; val y2 = ring[i + 2]; val x2 = ring[i + 3]
                if ((y1 > y) != (y2 > y) && x < (x2 - x1).toDouble() * (y - y1) / (y2 - y1) + x1) c = !c
                i += 2
            }
            return c
        }

        /** Distance in meters from the origin (the point) to the segment a-b, both given as (north, east) meters. */
        private fun segment(ay: Double, ax: Double, by: Double, bx: Double): Double {
            val dy = by - ay; val dx = bx - ax
            val l = dy * dy + dx * dx
            val t = if (l == 0.0) 0.0 else (-(ay * dy + ax * dx) / l).coerceIn(0.0, 1.0)
            return hypot(ay + t * dy, ax + t * dx)
        }

        /** Reads the tool's format (`tools/districts/src/lib.rs` documents it); throws on a file that is not one. */
        fun read(bytes: ByteArray): Districts {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4).also { b.get(it) }
            require(String(magic, Charsets.US_ASCII) == "IZDB") { "not a districts file" }
            val version = b.short.toInt() and 0xffff
            require(version == 1) { "districts file version $version" }
            fun str(): String { val n = b.short.toInt() and 0xffff; val a = ByteArray(n); b.get(a); return String(a, Charsets.UTF_8) }
            fun varint(): Long {
                var shift = 0; var z = 0L
                while (true) { val v = b.get().toInt() and 0xff; z = z or ((v and 0x7f).toLong() shl shift); if (v < 0x80) break; shift += 7 }
                return (z ushr 1) xor -(z and 1)
            }
            val source = str(); val license = str(); val validFrom = str()
            val simplify = b.int
            val count = b.short.toInt() and 0xffff
            val shapes = ArrayList<Shape>(count)
            repeat(count) {
                val place = Place(str(), str(), str(), str())
                val minLat = b.int; val minLng = b.int; val maxLat = b.int; val maxLng = b.int
                val polygons = List(b.short.toInt() and 0xffff) {
                    List(b.short.toInt() and 0xffff) {
                        val n = b.int
                        val ring = IntArray(n * 2)
                        var lat = 0L; var lng = 0L
                        for (i in 0 until n) { lat += varint(); lng += varint(); ring[2 * i] = lat.toInt(); ring[2 * i + 1] = lng.toInt() }
                        ring
                    }
                }
                shapes += Shape(place, minLat, minLng, maxLat, maxLng, polygons)
            }
            return Districts(source, license, validFrom, simplify, shapes)
        }
    }
}
