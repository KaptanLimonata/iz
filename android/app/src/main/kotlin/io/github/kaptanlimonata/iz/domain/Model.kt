package io.github.kaptanlimonata.iz.domain

/**
 * Kinds of statistics the app can keep. SLEEP, LOCATION and MOOD have their own storage and screens.
 * SESSION (start/stop), INSTANT (a value at a moment) and PASSIVE (collected by the app) are the record
 * forms of architecture/tracking.md section 1.
 */
enum class TrackerType {
    SLEEP, LOCATION, NUMBER, DURATION, BOOLEAN, RATING, CHOICE, MOOD, SESSION, INSTANT, PASSIVE;

    /** Types stored as one value per day in the generic table. */
    val isGeneric: Boolean get() = this in GENERIC

    private companion object {
        val GENERIC = setOf(NUMBER, DURATION, BOOLEAN, RATING, CHOICE)
    }
}

/** Keys of the built-in trackers (`trackers.builtinKey`), architecture/tracking.md section 7. */
object BuiltinKey {
    const val SLEEP = "sleep"
    const val LOCATION = "location"
    const val MOOD = "mood"
    const val READING = "reading"
    const val MEAL = "meal"
    const val SPORT = "sport"
    const val WORK = "work"
    const val SHOWER = "shower"
    const val CHORES = "chores"
    /** Hobiler: every hobby in one session field, no kinds inside it. */
    const val HOBBY = "hobby"
    const val WATER = "water"
    const val WEIGHT = "weight"
    const val SCREEN = "screen"
    const val NOTIFICATIONS = "notifications"
    const val CHARGING = "charging"
    const val STEPS = "steps"
    /** Retired: its field and rows stay in the database and the full backup, unseen ([Builtins.RETIRED]). */
    const val HEART_RATE = "heart_rate"
    const val WATCH_SLEEP = "watch_sleep"
}

/** How a NUMBER/DURATION tracker is summarised over a period (a week, a month). */
enum class Aggregation { SUM, AVERAGE, LAST }

/** Icons available in the tracker editor; the key is stored in the database. */
enum class TrackerIcon(val key: String) {
    MOON("moon"), PIN("pin"), SCALE("scale"), STEPS("steps"), BOOK("book"), RUN("run"),
    HEART("heart"), STAR("star"), COFFEE("coffee"), WATER("water"), MONEY("money"), CLOCK("clock"),
    SMILE("smile"), BOLT("bolt"), LEAF("leaf"), MUSIC("music"), PILL("pill"), TAG("tag")
}

/** Separator used to store an ordered list of strings in one column. */
const val LIST_SEPARATOR = ""

fun List<String>.packList(): String = joinToString(LIST_SEPARATOR)
fun String.unpackList(): List<String> = if (isEmpty()) emptyList() else split(LIST_SEPARATOR)
