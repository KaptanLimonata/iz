package io.github.kaptanlimonata.iz.domain

/** ARGB colours of the "Gece" palette, kept in the domain so the data layer needs no Compose. */
object Palette {
    const val SLEEP = 0xFFB4A0FFL
    const val LOCATION = 0xFF5EEAD4L
    const val NUMBER = 0xFFF9A8D4L
    const val HABIT = 0xFFFDBA74L
    const val RATING = 0xFFFDE68AL
    const val DURATION = 0xFF93C5FDL
    const val EXTRA1 = 0xFF86EFACL
    const val EXTRA2 = 0xFFFCA5A5L
    const val EXTRA3 = 0xFFC4B5FDL
    const val EXTRA4 = 0xFF67E8F9L

    /** Ordered palette offered in the tracker editor. */
    val all = listOf(SLEEP, LOCATION, NUMBER, HABIT, RATING, DURATION, EXTRA1, EXTRA2, EXTRA3, EXTRA4)

    fun defaultFor(type: TrackerType): Long = when (type) {
        TrackerType.SLEEP -> SLEEP
        TrackerType.LOCATION -> LOCATION
        TrackerType.NUMBER -> NUMBER
        TrackerType.DURATION -> DURATION
        TrackerType.BOOLEAN -> HABIT
        TrackerType.RATING -> RATING
        TrackerType.CHOICE -> EXTRA1
        TrackerType.MOOD -> RATING
        // Forms the tracker editor does not offer; only built-in trackers use them.
        TrackerType.SESSION -> DURATION
        TrackerType.INSTANT -> NUMBER
        TrackerType.PASSIVE -> EXTRA4
    }
}
