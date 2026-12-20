package io.github.kaptanlimonata.iz.data.importer

import java.time.LocalDate

/**
 * Parses the user's location diary:
 *
 *     4 Ocak 2026 - 20 Ocak 2026
 *     İzmir
 *
 *     21 Ocak 2026
 *     İzmir
 *     Manisa
 *     Uşak
 *
 *     31 Ağustos 2026 -
 *     Uşak
 *
 * A block is a date or a date range (open-ended = "until today") followed by one place per line;
 * several places on one day are a journey in that order.
 */
object LocationTextParser {

    data class Block(val start: LocalDate, val end: LocalDate, val places: List<String>, val line: Int)

    data class Result(
        val blocks: List<Block>,
        val problems: List<ParseProblem>,
        /** Only the first day of each block (later days of a range are "carry-forward"). Overlaps merged. */
        val days: Map<LocalDate, List<String>>,
    )

    private val YEAR = Regex("""\d{4}""")
    private val RANGE = Regex("""^\s*(\d{1,2}\s+\S+\s+\d{4})\s*-\s*(\d{1,2}\s+\S+\s+\d{4})?\s*$""")

    fun parse(text: String, today: LocalDate): Result {
        val blocks = ArrayList<Block>()
        val problems = ArrayList<ParseProblem>()
        var start: LocalDate? = null
        var end: LocalDate? = null
        var places = ArrayList<String>()
        var line0 = 0
        fun flush() {
            val s = start ?: return
            if (places.isEmpty()) problems.add(ParseProblem(line0, TurkishText.fold(s.toString()), "yer satırı yok"))
            else blocks.add(Block(s, end ?: s, places.toList(), line0))
            start = null; end = null; places = ArrayList()
        }
        text.lineSequence().forEachIndexed { idx, raw ->
            val ln = idx + 1
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            val r = RANGE.find(line)
            val single = if (r == null) TurkishText.parseDate(line) else null
            if (r != null || single != null) {
                flush()
                if (r != null) {
                    val s = TurkishText.parseDate(r.groupValues[1])
                    val eTxt = r.groupValues[2]
                    val e = if (eTxt.isEmpty()) today else TurkishText.parseDate(eTxt)
                    if (s == null || e == null) { problems.add(ParseProblem(ln, line, "tarih okunamadı")); return@forEachIndexed }
                    start = s; end = if (e < s) s else e
                } else {
                    start = single; end = single
                }
                line0 = ln
                return@forEachIndexed
            }
            if (start == null) { problems.add(ParseProblem(ln, line, "tarihsiz satır")); return@forEachIndexed }
            // a short line with a year is a date that did not parse, not a place
            if (YEAR.containsMatchIn(line) && line.length < 30) {
                problems.add(ParseProblem(ln, line, "tarih okunamadı")); return@forEachIndexed
            }
            places.add(line)
        }
        flush()

        val days = java.util.TreeMap<LocalDate, List<String>>()
        for (b in blocks) {
            val existing = days[b.start]
            if (existing == null) days[b.start] = b.places
            else {
                val merged = ArrayList(existing)
                for (p in b.places) if (merged.isEmpty() || merged.last() != p) merged.add(p)
                days[b.start] = merged
            }
        }
        return Result(blocks, problems, days)
    }
}
