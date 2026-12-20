package io.github.kaptanlimonata.iz.data.importer

import java.text.Normalizer
import java.time.LocalDate

/** Helpers for reading hand-typed Turkish text: diacritic folding, fuzzy month names. */
object TurkishText {
    private val MONTHS = listOf("ocak", "subat", "mart", "nisan", "mayis", "haziran", "temmuz", "agustos", "eylul", "ekim", "kasim", "aralik")

    /** Lower-case ASCII form: "Ağsutos" → "agsutos", "Eylûl" → "eylul". */
    fun fold(s: String): String {
        val pre = s.replace('ı', 'i').replace('İ', 'i').replace('ş', 's').replace('Ş', 's')
            .replace('ğ', 'g').replace('Ğ', 'g').replace('ü', 'u').replace('Ü', 'u')
            .replace('ö', 'o').replace('Ö', 'o').replace('ç', 'c').replace('Ç', 'c')
            .replace('û', 'u').replace('â', 'a').replace('î', 'i')
        val norm = Normalizer.normalize(pre, Normalizer.Form.NFKD)
        return norm.filter { it.code < 0x300 || it.code > 0x36F }.lowercase()
    }

    fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }

    /** 1..12 for a (possibly misspelled) Turkish month name; null if nothing is close enough. */
    fun monthIndex(word: String): Int? {
        val w = fold(word)
        if (w.isEmpty()) return null
        val exact = MONTHS.indexOf(w)
        if (exact >= 0) return exact + 1
        val best = MONTHS.indices.minByOrNull { levenshtein(MONTHS[it], w) } ?: return null
        return if (levenshtein(MONTHS[best], w) <= 2) best + 1 else null
    }

    private val DATE = Regex("""^\s*(\d{1,2})\s+(\S+)\s+(\d{4})\s*$""")

    /** Parses "3 Ağustos 2026" (tolerant to month typos). */
    fun parseDate(s: String): LocalDate? {
        val m = DATE.find(s) ?: return null
        val month = monthIndex(m.groupValues[2]) ?: return null
        return runCatching { LocalDate.of(m.groupValues[3].toInt(), month, m.groupValues[1].toInt()) }.getOrNull()
    }
}

data class ParseProblem(val line: Int, val text: String, val reason: String)
