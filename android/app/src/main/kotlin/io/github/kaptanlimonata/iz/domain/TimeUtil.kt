package io.github.kaptanlimonata.iz.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Wall-clock times are stored as "naive" local date-times: the LocalDateTime is
 * encoded as if it were UTC. This keeps "I went to bed at 23:12" stable regardless
 * of the device time zone.
 */
fun LocalDateTime.toEpochMinutes(): Long = toEpochSecond(ZoneOffset.UTC) / 60
fun Long.toLocalDateTimeFromMinutes(): LocalDateTime = LocalDateTime.ofEpochSecond(this * 60, 0, ZoneOffset.UTC)
fun LocalDate.toEpochDayInt(): Int = toEpochDay().toInt()
fun Int.toLocalDateFromEpochDay(): LocalDate = LocalDate.ofEpochDay(this.toLong())

fun minutesBetween(a: LocalDateTime, b: LocalDateTime): Long = Duration.between(a, b).toMinutes()

/** The mean of the times-of-day as unit vectors on the 24 h circle: (x, y). */
private fun meanVector(times: List<LocalTime>): Pair<Double, Double> {
    var x = 0.0; var y = 0.0
    for (t in times) {
        val a = 2 * Math.PI * (t.hour * 60 + t.minute) / 1440.0
        x += cos(a); y += sin(a)
    }
    return x / times.size to y / times.size
}

/** Mean of times-of-day on a 24h circle (so 23:30 and 00:30 average to 00:00, not 12:00). */
fun circularMeanOfDay(times: List<LocalTime>): LocalTime? {
    if (times.isEmpty()) return null
    val (x, y) = meanVector(times)
    var m = atan2(y, x) / (2 * Math.PI) * 1440.0
    if (m < 0) m += 1440.0
    val mins = m.roundToInt() % 1440
    return LocalTime.of(mins / 60, mins % 60)
}

/** Circular standard deviation (in minutes) of times-of-day; a regularity measure. */
fun circularStdDevMinutes(times: List<LocalTime>): Double? {
    if (times.size < 2) return null
    val (x, y) = meanVector(times)
    val r = Math.sqrt(x * x + y * y)
    if (r <= 0.0) return 1440.0 / 4
    val sd = Math.sqrt(-2.0 * Math.log(r))  // radians
    return sd / (2 * Math.PI) * 1440.0
}

/** Monday-first week start for a date (Turkish weeks start on Monday). */
fun LocalDate.startOfWeek(): LocalDate = minusDays(((dayOfWeek.value - DayOfWeek.MONDAY.value) + 7L) % 7)
