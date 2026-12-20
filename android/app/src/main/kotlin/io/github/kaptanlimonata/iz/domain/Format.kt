package io.github.kaptanlimonata.iz.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Turkish month and weekday names, and the number/duration formats used across the app. */
object Tr {
    val months = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")
    val monthsShort = listOf("Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara")
    val weekdays = listOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")

    /** "11 Eylül 2026" */
    fun date(d: LocalDate): String = "${d.dayOfMonth} ${months[d.monthValue - 1]} ${d.year}"

    /** "11 Eylül" */
    fun dayMonth(d: LocalDate): String = "${d.dayOfMonth} ${months[d.monthValue - 1]}"

    /** "11 Eyl" */
    fun dayMonthShort(d: LocalDate): String = "${d.dayOfMonth} ${monthsShort[d.monthValue - 1]}"

    /** "11 Eylül 2026, Cuma" */
    fun dateWithWeekday(d: LocalDate): String = "${date(d)}, ${weekdays[d.dayOfWeek.value - 1]}"

    /** "Bugün", "Dün" or "11 Eylül" relative to [today]. */
    fun relativeDay(d: LocalDate, today: LocalDate): String = when (d) {
        today -> "Bugün"
        today.minusDays(1) -> "Dün"
        else -> if (d.year == today.year) dayMonth(d) else date(d)
    }

    /** "23:12" */
    fun time(t: LocalTime): String = String.format(Locale.ROOT, "%02d:%02d", t.hour, t.minute)
    fun time(dt: LocalDateTime): String = time(dt.toLocalTime())

    /** Minutes → "9 sa 57 dk", "45 dk", "12 sa". Negative values get a leading minus. */
    fun duration(minutes: Long): String {
        val neg = minutes < 0
        val m = abs(minutes)
        val h = m / 60
        val r = m % 60
        val body = when {
            h == 0L -> "$r dk"
            r == 0L -> "$h sa"
            else -> "$h sa $r dk"
        }
        return if (neg) "−$body" else body
    }

    fun duration(minutes: Double): String = duration(minutes.roundToLong())

    /** Decimal comma, trims trailing zeros: 78.40 → "78,4"; 12.0 → "12". */
    fun number(v: Double, decimals: Int = 1): String {
        val s = String.format(Locale.ROOT, "%.${decimals}f", v)
        val trimmed = if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
        return trimmed.replace('.', ',')
    }

    /** Signed number for deltas: "+0,4", "−0,6", "0". */
    fun signedNumber(v: Double, decimals: Int = 1): String {
        val n = number(abs(v), decimals)
        return if (n == "0") "0" else if (v > 0) "+$n" else "−$n"
    }

    /**
     * Ablative suffix ("-dan/-den/-tan/-ten") with apostrophe for a proper noun, following vowel
     * harmony and consonant hardening: Ağustos'tan, Eylül'den, Nisan'dan, Ocak'tan.
     */
    fun ablative(word: String): String {
        val w = word.trimEnd()
        val lastVowel = w.lastOrNull { it.lowercaseChar() in "aeıioöuü" }?.lowercaseChar() ?: 'a'
        val front = lastVowel in "eiöü"
        val hard = (w.lastOrNull()?.lowercaseChar() ?: 'a') in "çfhkpsşt"
        return w + "'" + (if (hard) "t" else "d") + (if (front) "en" else "an")
    }

    /** Ablative suffix for a spoken number 0..99 ("beş" → ten, "altı" → dan, "on" → dan, "yirmi" → den). */
    fun numberAblativeSuffix(n: Int): String {
        val v = ((n % 100) + 100) % 100
        val word = if (v % 10 != 0) v % 10 else v
        return when (word) {
            0 -> "dan"; 1 -> "den"; 2 -> "den"; 3 -> "ten"; 4 -> "ten"; 5 -> "ten"; 6 -> "dan"; 7 -> "den"; 8 -> "den"; 9 -> "dan"
            10 -> "dan"; 20 -> "den"; 30 -> "dan"; 40 -> "tan"; 50 -> "den"; 60 -> "tan"; 70 -> "ten"; 80 -> "den"; 90 -> "dan"
            else -> "dan"
        }
    }

    /** Locative: "14:15'te", "12:30'da" (t/d hardening follows the same spoken number). */
    fun atTime(t: LocalTime): String {
        val n = if (t.minute == 0) t.hour else t.minute
        val suf = numberAblativeSuffix(n)
        return "${time(t)}'" + (if (suf.startsWith("t")) "t" else "d") + (if (suf.endsWith("en")) "e" else "a")
    }
    fun atTime(dt: LocalDateTime): String = atTime(dt.toLocalTime())

    /** "02:55'ten beri", "23:00'dan beri" (suffix follows the minute, or the hour when minute is 0). */
    fun sinceTime(t: LocalTime): String {
        val n = if (t.minute == 0) t.hour else t.minute
        return "${time(t)}'${numberAblativeSuffix(n)} beri"
    }
    fun sinceTime(dt: LocalDateTime): String = sinceTime(dt.toLocalTime())

    /** "30 Ağustos'tan beri" */
    fun sinceDayMonth(d: LocalDate): String = "${d.dayOfMonth} ${ablative(months[d.monthValue - 1])} beri"

    fun days(n: Int): String = "$n gün"
}
