package io.github.kaptanlimonata.iz.data.importer

import io.github.kaptanlimonata.iz.domain.Tr
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Parses the user's hand-written sleep diary:
 *
 *     3 Ağustos 2026
 *     Kalkma: 08.15
 *     Yatma: (ertesi gün: 00.30)
 *
 * Rules:
 *  - month names may be misspelled (Levenshtein ≤ 2), labels are matched by first letter (k/y);
 *  - time separators: '.', ':' or a space; stray parentheses are ignored;
 *  - day shift words: "ertesi" +1, "sonraki" +1 more, "önceki" −1;
 *  - a bedtime earlier than the same day's wake time is moved to the next day;
 *  - an "ertesi gün" bedtime that lands after the next block's wake time is a typo: the note is dropped.
 * Events are then sorted and paired bed→wake; unpaired ones become flagged, incomplete sessions.
 */
object SleepTextParser {

    data class Block(val date: LocalDate, val line: Int) {
        var wake: LocalDateTime? = null
        var bed: LocalDateTime? = null
        var bedOffset = 0
    }

    data class Session(val bedAt: LocalDateTime?, val wakeAt: LocalDateTime?, val flagged: Boolean, val reason: String = "")

    data class Result(
        val blocks: List<Block>,
        val problems: List<ParseProblem>,
        val repairs: List<String>,
        val sessions: List<Session>,
        val anomalies: List<String>,
        val notes: List<String>,
    ) {
        val completeCount get() = sessions.count { it.bedAt != null && it.wakeAt != null }
        val flaggedCount get() = sessions.count { it.flagged }
    }

    private val TIME = Regex("""(\d{1,2})[.: ](\d{2})(?!\d)""")

    fun parse(text: String): Result {
        val blocks = ArrayList<Block>()
        val problems = ArrayList<ParseProblem>()
        var cur: Block? = null
        text.lineSequence().forEachIndexed { idx, raw ->
            val ln = idx + 1
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            val date = TurkishText.parseDate(line)
            if (date != null) {
                cur = Block(date, ln).also { blocks.add(it) }
                return@forEachIndexed
            }
            if (looksLikeDate(line)) {
                problems.add(ParseProblem(ln, line, "tarih okunamadı"))
                cur = null
                return@forEachIndexed
            }
            val block = cur
            if (block == null) {
                problems.add(ParseProblem(ln, line, "tarihsiz satır")); return@forEachIndexed
            }
            val f = TurkishText.fold(line)
            val tm = TIME.find(line)
            if (tm == null) {
                problems.add(ParseProblem(ln, line, "saat yok")); return@forEachIndexed
            }
            val hh = tm.groupValues[1].toInt(); val mm = tm.groupValues[2].toInt()
            if (hh !in 0..23 || mm !in 0..59) {
                problems.add(ParseProblem(ln, line, "geçersiz saat")); return@forEachIndexed
            }
            var off = 0
            if ("ertesi" in f) off += 1
            if ("sonraki" in f) off += 1
            if ("onceki" in f) off -= 1
            val dt = block.date.plusDays(off.toLong()).atTime(hh, mm)
            when {
                f.startsWith("k") -> block.wake = dt
                f.startsWith("y") -> { block.bed = dt; block.bedOffset = off }
                else -> problems.add(ParseProblem(ln, line, "tanınmayan satır"))
            }
        }

        val repairs = ArrayList<String>()
        // Within a day block you go to bed after you get up: a bedtime at or before the wake time
        // means the day-shift note was left unwritten. Push it forward by whole days.
        for (b in blocks) {
            val w = b.wake; var bd = b.bed
            if (w != null && bd != null && bd <= w) {
                var n = 0
                while (bd!! <= w) { bd = bd.plusDays(1); n++ }
                b.bed = bd; b.bedOffset += n
                repairs.add("${Tr.dayMonth(b.date)}: yatış ${if (n == 1) "ertesi güne" else "$n gün ileri"} alındı (kalkıştan sonra olmalı)")
            }
        }
        // "ertesi gün" written by mistake: the next block's wake-up comes before this bedtime.
        for (i in 0 until blocks.size - 1) {
            val d = blocks[i]; val n = blocks[i + 1]
            val bd = d.bed; val nw = n.wake
            if (bd != null && d.bedOffset == 1 && nw != null && nw < bd) {
                val cand = bd.minusDays(1)
                val w = d.wake
                if ((w == null || cand > w) && cand < nw) {
                    d.bed = cand; d.bedOffset = 0
                    repairs.add("${Tr.dayMonth(d.date)}: yatıştaki fazladan 'ertesi gün' notu kaldırıldı")
                }
            }
        }

        // Collect distinct events, sort, pair.
        val events = java.util.TreeMap<LocalDateTime, Char>()
        val conflicts = ArrayList<String>()
        for (b in blocks) {
            b.wake?.let { if (events[it] == 'B') conflicts.add("${fmt(it)}: aynı an hem yatış hem kalkış yazılmış") else events[it] = 'W' }
            b.bed?.let { if (events[it] == 'W') conflicts.add("${fmt(it)}: aynı an hem yatış hem kalkış yazılmış") else events[it] = 'B' }
        }
        val sessions = ArrayList<Session>()
        val anomalies = ArrayList<String>(conflicts)
        val notes = ArrayList<String>()
        var openBed: LocalDateTime? = null
        var first = true
        for ((dt, kind) in events) {
            if (kind == 'B') {
                if (openBed != null) {
                    sessions.add(Session(openBed, null, true, "kalkış girilmemiş"))
                    anomalies.add("${fmt(openBed)} yatış → sonraki satır yine yatış (${fmt(dt)}); kalkışı boş yarım oturum olarak eklenecek")
                }
                openBed = dt
            } else {
                if (openBed == null) {
                    if (first) notes.add("İlk satır bir kalkış (${fmt(dt)}); öncesinde yatış olmadığı için oturum kurulmadı.")
                    else {
                        sessions.add(Session(null, dt, true, "yatış girilmemiş"))
                        anomalies.add("${fmt(dt)} kalkış → öncesinde yatış satırı yok; yatışı boş yarım oturum olarak eklenecek")
                    }
                } else {
                    sessions.add(Session(openBed, dt, false))
                    openBed = null
                }
            }
            first = false
        }
        if (openBed != null) sessions.add(Session(openBed, null, false, "açık"))
        return Result(blocks, problems, repairs, sessions, anomalies, notes)
    }

    private fun fmt(dt: LocalDateTime) = "${Tr.dayMonth(dt.toLocalDate())} ${Tr.time(dt)}"

    private val DATE_LIKE = Regex("""^\d{1,2}\s+\S+\s+\d{4}$""")
    private fun looksLikeDate(line: String) = DATE_LIKE.matches(line)
}
