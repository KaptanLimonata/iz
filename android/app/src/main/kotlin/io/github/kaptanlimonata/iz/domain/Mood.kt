package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate
import java.time.LocalDateTime

/** Morning / evening measurement slot. */
enum class MoodSlot(val id: Int, val label: String) {
    MORNING(0, "Sabah"), EVENING(1, "Akşam");

    companion object {
        fun of(id: Int) = if (id == 1) EVENING else MORNING
        /** The slot a measurement taken at [at] most likely belongs to. */
        fun forTime(at: LocalDateTime): MoodSlot = if (at.hour < 15) MORNING else EVENING
    }
}

/** A point on the valence × arousal grid, both in −1..1 (x: unpleasant→pleasant, y: calm→energetic). */
data class MoodPoint(val valence: Float, val arousal: Float) {
    fun clamped() = MoodPoint(valence.coerceIn(-1f, 1f), arousal.coerceIn(-1f, 1f))
}

data class Hsv(val hue: Float, val sat: Float, val value: Float)

/**
 * Palette "C", fixed for the life of the app (changing it would silently re-colour history):
 * hue follows valence from red (−1) through amber (0) to green (+1), brightness follows arousal.
 */
object MoodPalette {
    const val HUE_MIN = 0f
    const val HUE_MAX = 135f
    const val SAT = 0.85f
    const val VAL_MIN = 0.40f
    const val VAL_MAX = 1.00f

    fun toHsv(p: MoodPoint): Hsv {
        val c = p.clamped()
        val hue = HUE_MIN + (HUE_MAX - HUE_MIN) * (c.valence + 1f) / 2f
        val value = VAL_MIN + (VAL_MAX - VAL_MIN) * (c.arousal + 1f) / 2f
        return Hsv(hue, SAT, value)
    }

    fun toPoint(h: Hsv): MoodPoint = MoodPoint(
        valence = ((h.hue - HUE_MIN) / (HUE_MAX - HUE_MIN)) * 2f - 1f,
        arousal = ((h.value - VAL_MIN) / (VAL_MAX - VAL_MIN)) * 2f - 1f,
    ).clamped()

    /** ARGB colour for a grid point. */
    fun argb(p: MoodPoint): Int = hsvToArgb(toHsv(p))

    fun hsvToArgb(h: Hsv): Int {
        val hh = ((h.hue % 360f) + 360f) % 360f / 60f
        val i = hh.toInt() % 6
        val f = hh - hh.toInt()
        val v = h.value; val s = h.sat
        val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (i) {
            0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t)
            3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q)
        }
        fun c(x: Float) = (x.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    fun hex(p: MoodPoint): String = String.format(java.util.Locale.ROOT, "#%06X", argb(p) and 0xFFFFFF)
}

/** One mood measurement. */
data class MoodRecord(
    val id: Long,
    val date: LocalDate,
    val slot: MoodSlot,
    val at: LocalDateTime,
    val point: MoodPoint,
    val note: String = "",
    /** The stored slot as it is: 0 morning, 1 evening (records from before schema 3); 10 + rhythm position from schema 3 on. */
    val slotId: Int = slot.id,
) {
    val argb: Int get() = MoodPalette.argb(point)
}

data class MoodDay(val date: LocalDate, val morning: MoodRecord?, val evening: MoodRecord?)

object MoodStats {
    fun byDay(records: List<MoodRecord>, from: LocalDate, to: LocalDate): List<MoodDay> {
        val m = records.filter { it.date in from..to }.groupBy { it.date }
        val out = ArrayList<MoodDay>()
        var d = from
        while (!d.isAfter(to)) {
            val r = m[d].orEmpty()
            out.add(MoodDay(d, r.firstOrNull { it.slot == MoodSlot.MORNING }, r.firstOrNull { it.slot == MoodSlot.EVENING }))
            d = d.plusDays(1)
        }
        return out
    }

    /** Mean grid point of the given records, or null when empty. Averaging in grid space keeps the colour mapping consistent. */
    fun mean(records: List<MoodRecord>): MoodPoint? {
        if (records.isEmpty()) return null
        return MoodPoint(records.map { it.point.valence }.average().toFloat(), records.map { it.point.arousal }.average().toFloat())
    }

    /** Evening minus morning for days that have both. */
    fun deltas(days: List<MoodDay>): List<Pair<LocalDate, MoodPoint>> =
        days.filter { it.morning != null && it.evening != null }.map { d ->
            d.date to MoodPoint(d.evening!!.point.valence - d.morning!!.point.valence, d.evening.point.arousal - d.morning.point.arousal)
        }

    fun meanDelta(days: List<MoodDay>): MoodPoint? {
        val ds = deltas(days)
        if (ds.isEmpty()) return null
        return MoodPoint(ds.map { it.second.valence }.average().toFloat(), ds.map { it.second.arousal }.average().toFloat())
    }
}
