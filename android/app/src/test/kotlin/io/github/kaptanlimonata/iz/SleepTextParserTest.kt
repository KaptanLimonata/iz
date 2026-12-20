package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.data.importer.SleepTextParser
import io.github.kaptanlimonata.iz.data.importer.TurkishText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The sleep diary parser on an invented sample file (sleep_2026.txt) built to hold every case the rules handle. */
class SleepTextParserTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).readText()
    private val sample by lazy { SleepTextParser.parse(res("sleep_2026.txt")) }

    @Test fun `month names tolerate typos`() {
        assertEquals(8, TurkishText.monthIndex("Ağsutos"))
        assertEquals(6, TurkishText.monthIndex("Haxiran"))
        assertEquals(9, TurkishText.monthIndex("Eylûl"))
        assertEquals(1, TurkishText.monthIndex("ocak"))
        assertNull(TurkishText.monthIndex("Pazartesi"))
        assertEquals(LocalDate.of(2026, 8, 3), TurkishText.parseDate("3 Ağsutos 2026"))
    }

    @Test fun `sample 2026 diary parses without problems`() {
        assertEquals(0, sample.problems.size)
        assertEquals(257, sample.blocks.size)   // 7 and 10 Nisan have a second block for the night
        assertEquals(LocalDate.of(2026, 1, 1), sample.blocks.first().date)
        assertEquals(LocalDate.of(2026, 9, 13), sample.blocks.last().date)
    }

    @Test fun `sample diary yields 254 complete sessions and 2 half sessions`() {
        assertEquals(254, sample.completeCount)
        assertEquals(2, sample.flaggedCount)
        val open = sample.sessions.filter { it.bedAt != null && it.wakeAt == null && !it.flagged }
        assertEquals(0, open.size) // the diary ends with a wake-up, so nothing is left open
        assertEquals(256, sample.sessions.size)
        assertEquals(1, sample.notes.size) // first record is a wake-up without a bedtime
        assertEquals(LocalDateTime.of(2026, 9, 13, 10, 35), sample.sessions.last().wakeAt)
    }

    @Test fun `repairs match the known inconsistencies`() {
        assertEquals(2, sample.repairs.size)
        assertTrue(sample.repairs.any { it.startsWith("11 Haziran") && "kaldırıldı" in it })
        assertTrue(sample.repairs.any { it.startsWith("18 Şubat") && "ertesi güne" in it })
    }

    @Test fun `half sessions sit at the two April naps`() {
        val flagged = sample.sessions.filter { it.flagged }
        assertEquals(listOf(LocalDateTime.of(2026, 4, 7, 17, 20), LocalDateTime.of(2026, 4, 10, 16, 45)), flagged.map { it.bedAt })
        assertTrue(flagged.all { it.wakeAt == null && it.reason == "kalkış girilmemiş" })
        assertEquals(2, sample.anomalies.size)
        assertTrue(sample.anomalies[0].startsWith("7 Nisan 17:20"))
    }

    @Test fun `an all-nighter followed by an unannotated bedtime resolves by session logic`() {
        // 17 Şubat: Kalkma 20.40 / Yatma (ertesi gün: 18.55); 18 Şubat: Kalkma (ertesi gün: 02.20) / Yatma 13.05
        fun find(bed: LocalDateTime) = sample.sessions.firstOrNull { it.bedAt == bed }
        assertEquals(LocalDateTime.of(2026, 2, 19, 2, 20), find(LocalDateTime.of(2026, 2, 18, 18, 55))?.wakeAt)
        assertEquals(LocalDateTime.of(2026, 2, 19, 14, 0), find(LocalDateTime.of(2026, 2, 19, 13, 5))?.wakeAt)
    }

    @Test fun `specific sessions are reconstructed`() {
        fun find(bed: LocalDateTime) = sample.sessions.firstOrNull { it.bedAt == bed }
        assertEquals(LocalDateTime.of(2026, 1, 2, 6, 44), find(LocalDateTime.of(2026, 1, 1, 22, 26))?.wakeAt)
        // "11 Haziran: Kalkma 08.10, Yatma (ertesi gün: 23.20)" -> the next wake-up comes first, so bedtime is the same day
        assertEquals(LocalDateTime.of(2026, 6, 12, 9, 22), find(LocalDateTime.of(2026, 6, 11, 23, 20))?.wakeAt)
        // "24 Ağustos: Yatma (ertesi günden sonraki gün: 03.40)" -> 26 August 03:40; there is no 25 August block
        assertNotNull(find(LocalDateTime.of(2026, 8, 26, 3, 40)))
        assertEquals(LocalDateTime.of(2026, 8, 26, 12, 15), find(LocalDateTime.of(2026, 8, 26, 3, 40))?.wakeAt)
        // 6-7 Ocak: two wake-ups on 6 January (01:10 and, written under 7 Ocak as "önceki gün", 23:25)
        assertEquals(LocalDateTime.of(2026, 1, 6, 1, 10), find(LocalDateTime.of(2026, 1, 5, 16, 40))?.wakeAt)
        assertEquals(LocalDateTime.of(2026, 1, 6, 23, 25), find(LocalDateTime.of(2026, 1, 6, 15, 55))?.wakeAt)
        assertEquals(LocalDateTime.of(2026, 1, 7, 22, 40), find(LocalDateTime.of(2026, 1, 7, 14, 30))?.wakeAt)
    }

    @Test fun `typos in labels and separators are tolerated`() {
        val text = """
            4 Mart 2026
            Kalkma: 09 15
            Yqama: (ertesi gün: 01.05)

            5 Mart 2026
            Kalma 08.50
            Yatnma: 23.40
        """.trimIndent()
        val r = SleepTextParser.parse(text)
        assertEquals(0, r.problems.size)
        assertEquals(LocalDateTime.of(2026, 3, 4, 9, 15), r.blocks[0].wake)
        assertEquals(LocalDateTime.of(2026, 3, 5, 1, 5), r.blocks[0].bed)
        assertEquals(LocalDateTime.of(2026, 3, 5, 8, 50), r.blocks[1].wake)
        assertEquals(LocalDateTime.of(2026, 3, 5, 23, 40), r.blocks[1].bed)
        assertEquals(1, r.completeCount)
    }

    @Test fun `unreadable lines are reported not swallowed`() {
        val text = "5 Mart 2026\nKalkma: 09.00\nYatma: bilinmiyor\n\n6 Xyzq 2026\nKalkma: 08.00\n"
        val r = SleepTextParser.parse(text)
        assertEquals(listOf("saat yok", "tarih okunamadı", "tarihsiz satır"), r.problems.map { it.reason })
    }
}
