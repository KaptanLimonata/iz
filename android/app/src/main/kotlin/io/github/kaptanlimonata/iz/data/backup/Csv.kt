package io.github.kaptanlimonata.iz.data.backup

import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.MoodPalette
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.PassiveValue
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.toLocalDateFromEpochDay
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.domain.unpackList
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** CSV export: one file per tracker, semicolon-separated with decimal commas (opens correctly in Turkish Excel). */
object Csv {
    private const val SEP = ";"
    private fun q(s: String): String = if (s.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    private fun num(v: Double?, decimals: Int): String = v?.let { Tr.number(it, decimals) } ?: ""
    private fun date(epochDay: Int) = epochDay.toLocalDateFromEpochDay().toString()
    private fun dt(min: Long?): Pair<String, String> = min?.toLocalDateTimeFromMinutes()?.let { it.toLocalDate().toString() to Tr.time(it) } ?: ("" to "")

    suspend fun export(db: IzDatabase, t: Tracker, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder("\uFEFF")   // byte order mark: Excel reads the file as UTF-8
        fun row(vararg cells: String) { sb.append(cells.joinToString(SEP) { q(it) }).append("\r\n") }
        when (t.type) {
            TrackerType.SLEEP -> {
                row("yatis_tarih", "yatis_saat", "kalkis_tarih", "kalkis_saat", "sure_dk", "durum", "not", "ekleyen")
                for (s in db.sessionDao().getAll(t.id)) {
                    val (bd, bt) = dt(s.startAt); val (wd, wt) = dt(s.endAt)
                    val dur = if (s.startAt != null && s.endAt != null) (s.endAt - s.startAt).toString() else ""
                    val status = when { s.startAt != null && s.endAt != null -> "tam"; s.flagged -> "yarim"; else -> "acik" }
                    row(bd, bt, wd, wt, dur, status, s.note, s.addedBy)
                }
            }
            TrackerType.SESSION -> if (t.builtinKey == BuiltinKey.MEAL) {
                // one row per meal item; a meal without items is one row with empty food columns
                row("baslangic_tarih", "baslangic_saat", "bitis_tarih", "bitis_saat", "yemek", "birim", "miktar", "gram", "kcal", "ekleyen")
                for (s in db.sessionDao().getAll(t.id)) {
                    val (sd, st) = dt(s.startAt); val (ed, et) = dt(s.endAt)
                    val items = db.mealItemDao().forSession(s.id)
                    if (items.isEmpty()) row(sd, st, ed, et, "", "", "", "", "", s.addedBy)
                    for (m in items) row(sd, st, ed, et, m.name, m.unit, num(m.quantity, 2), num(m.grams, 0), num(m.kcal, 1), m.addedBy)
                }
            } else {
                row("baslangic_tarih", "baslangic_saat", "bitis_tarih", "bitis_saat", "sure_dk", "yarim", "not", "ekleyen")
                for (s in db.sessionDao().getAll(t.id)) {
                    val (sd, st) = dt(s.startAt); val (ed, et) = dt(s.endAt)
                    val dur = if (s.startAt != null && s.endAt != null) (s.endAt - s.startAt).toString() else ""
                    row(sd, st, ed, et, dur, if (s.flagged) "evet" else "hayir", s.note, s.addedBy)
                }
            }
            TrackerType.INSTANT -> {
                row("tarih", "saat", "deger", "not", "ekleyen")
                for (e in db.instantDao().getAll(t.id)) { val (d, tm) = dt(e.at); row(d, tm, num(e.value, t.decimals), e.note, e.addedBy) }
            }
            TrackerType.PASSIVE -> {
                // a row per day and kind: the source's total (charging: the day's last state), the correction and who made it
                row("tarih", "tur", "kaynak_degeri", "duzeltilmis_deger", "ekleyen")
                val overrides = db.passiveOverrideDao().getAll(t.id).filter { it.externalId == null && it.epochDay != null }.associateBy { it.kind to it.epochDay }
                val byDay = db.passiveDao().getAll(t.id).filter { it.kind != PassiveValue.COVERAGE }
                    .groupBy { Instant.ofEpochMilli(it.startUtc).atZone(zone).toLocalDate() to it.kind }
                for ((key, samples) in byDay.toSortedMap(compareBy<Pair<LocalDate, String>> { it.first }.thenBy { it.second })) {
                    val (d, kind) = key
                    val source = if (kind == PassiveValue.PLUGGED) samples.maxBy { it.startUtc }.value else samples.sumOf { it.value ?: 0.0 }
                    val o = overrides[kind to d.toEpochDay().toInt()]
                    row(d.toString(), kind, num(source, 1), num(o?.value, 1), o?.addedBy ?: "")
                }
            }
            TrackerType.MOOD -> {
                row("tarih", "yuva", "saat", "valans", "uyarilma", "hue", "sat", "value", "renk", "not", "ekleyen")
                for (m in db.moodDao().getAll(t.id)) {
                    val (_, tm) = dt(m.at)
                    val p = MoodPoint(m.valence, m.arousal)
                    row(date(m.epochDay), if (m.slot == 0) "sabah" else "aksam", tm, num(m.valence.toDouble(), 3), num(m.arousal.toDouble(), 3),
                        num(m.hue.toDouble(), 1), num(m.sat.toDouble(), 2), num(m.value.toDouble(), 3), MoodPalette.hex(p), m.note, m.addedBy)
                }
            }
            TrackerType.LOCATION -> {
                row("tarih", "yerler", "yolculuk", "not", "ekleyen")
                for (d in db.locationDao().getAll(t.id)) {
                    val places = d.placesPacked.unpackList()
                    row(date(d.epochDay), places.joinToString(" > "), if (places.size > 1) "evet" else "hayir", d.note, d.addedBy)
                }
            }
            TrackerType.NUMBER, TrackerType.DURATION, TrackerType.BOOLEAN, TrackerType.RATING, TrackerType.CHOICE -> {
                val header = when (t.type) { TrackerType.DURATION -> "dakika"; TrackerType.BOOLEAN -> "yapildi"; TrackerType.CHOICE -> "secim"; else -> "deger" }
                row("tarih", header, "not", "ekleyen")
                for (e in db.dayEntryDao().getAll(t.id)) {
                    val v = when (t.type) {
                        TrackerType.BOOLEAN -> if ((e.value ?: 0.0) >= 1.0) "evet" else "hayir"
                        TrackerType.CHOICE -> e.text.unpackList().joinToString(", ")
                        TrackerType.DURATION -> num(e.value, 0)
                        else -> num(e.value, t.decimals)
                    }
                    row(date(e.epochDay), v, e.note, e.addedBy)
                }
            }
        }
        return sb.toString()
    }

    fun fileName(t: Tracker, today: LocalDate): String {
        val slug = t.name.lowercase().map { c ->
            when (c) { 'ç' -> 'c'; 'ğ' -> 'g'; 'ı' -> 'i'; 'ö' -> 'o'; 'ş' -> 's'; 'ü' -> 'u'; ' ' -> '-'; else -> if (c.isLetterOrDigit()) c else '-' }
        }.joinToString("")
        return "iz-$slug-$today.csv"
    }
}
