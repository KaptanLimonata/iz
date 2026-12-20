package io.github.kaptanlimonata.iz.domain

/** One ready field İz adds by itself (architecture/tracking.md section 1, "Hazır alanlar"). */
data class BuiltinField(val key: String, val name: String, val type: TrackerType, val icon: TrackerIcon, val color: Long, val unit: String = "", val decimals: Int = 1)

/**
 * The ready session fields, weight, mood and water. Names and colours are the approved design's (`design/iz2/handoff/tokens.json`, `fields`); sleep and location are seeded with the first trackers.
 */
object Builtins {
    val SLICE_2 = listOf(
        BuiltinField(BuiltinKey.READING, "Kitap", TrackerType.SESSION, TrackerIcon.BOOK, 0xFFFFECCCL),
        BuiltinField(BuiltinKey.MEAL, "Yemek", TrackerType.SESSION, TrackerIcon.COFFEE, 0xFFFFD0C2L),
        BuiltinField(BuiltinKey.SPORT, "Spor", TrackerType.SESSION, TrackerIcon.RUN, 0xFFC4FFE2L),
        BuiltinField(BuiltinKey.WORK, "Çalışma", TrackerType.SESSION, TrackerIcon.CLOCK, 0xFFD3E6FFL),
        BuiltinField(BuiltinKey.SHOWER, "Duş", TrackerType.SESSION, TrackerIcon.WATER, 0xFFCFEAFFL),
        BuiltinField(BuiltinKey.HOBBY, "Hobiler", TrackerType.SESSION, TrackerIcon.STAR, 0xFFF4D4FFL),
        BuiltinField(BuiltinKey.CHORES, "Ev işi", TrackerType.SESSION, TrackerIcon.LEAF, 0xFFE6F0CCL),
        BuiltinField(BuiltinKey.WEIGHT, "Kilo", TrackerType.INSTANT, TrackerIcon.SCALE, 0xFFECE6FFL, unit = "kg", decimals = 1),
        // tracking.md section 4 and section 1 "İçilen su"; a mood tracker from before schema 3 already holds "mood", so it is not added again
        BuiltinField(BuiltinKey.MOOD, "Ruh hali", TrackerType.MOOD, TrackerIcon.SMILE, 0xFFE6E3FFL),
        BuiltinField(BuiltinKey.WATER, "Su", TrackerType.INSTANT, TrackerIcon.WATER, 0xFFA6E0FFL, unit = "ml", decimals = 0),
    )

    /** The passive fields; the collector adds them before its first write. Charging is an invisible helper (archived). */
    val PASSIVE = listOf(
        BuiltinField(BuiltinKey.SCREEN, "Ekran süresi", TrackerType.PASSIVE, TrackerIcon.CLOCK, 0xFFDCD8F5L, unit = "dk", decimals = 0),
        BuiltinField(BuiltinKey.NOTIFICATIONS, "Bildirim", TrackerType.PASSIVE, TrackerIcon.BOLT, 0xFFDCD8F5L, decimals = 0),
        BuiltinField(BuiltinKey.CHARGING, "Şarj", TrackerType.PASSIVE, TrackerIcon.BOLT, 0xFFDCD8F5L, decimals = 0),
    )

    /**
     * The Health Connect fields, added before the first write. The watch's sleep is its own PASSIVE field (archived:
     * shown on the sleep screen, not as a star) so statistics, the rhythm, cards and exclusivity never take it for a manual sleep.
     */
    val HEALTH = listOf(
        BuiltinField(BuiltinKey.STEPS, "Adım", TrackerType.PASSIVE, TrackerIcon.STEPS, 0xFFE2F5D8L, unit = "adım", decimals = 0),
        BuiltinField(BuiltinKey.WATCH_SLEEP, "Saat uykusu", TrackerType.PASSIVE, TrackerIcon.MOON, 0xFFD4CEFFL, decimals = 0),
    )

    /**
     * Ready fields the user retired (tracking.md section 1, "Kaldırılan hazır alan"; the data stays in the backup,
     * unseen): such a field is archived at every start and after every restore, every read leaves it out,
     * and no path writes or deletes its rows; only the full backup carries them.
     */
    val RETIRED = setOf(BuiltinKey.HEART_RATE)
}
