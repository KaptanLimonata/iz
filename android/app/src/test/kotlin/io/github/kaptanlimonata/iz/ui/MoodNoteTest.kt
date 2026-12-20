package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.ui.mood.moodNoteToSave
import org.junit.Assert.assertEquals
import org.junit.Test

/** A note is free text: several words and lines, up to the configured limit (`bridge.noteMaxChars`). */
class MoodNoteTest {
    @Test fun threeWordsAreSavedAsTyped() {
        assertEquals("yorgun ama mutlu", moodNoteToSave("yorgun ama mutlu", 500))
    }

    @Test fun linesAreKeptAndEdgesTrimmed() {
        assertEquals("sabah koşu\nöğlen kahve", moodNoteToSave("  sabah koşu\nöğlen kahve \n", 500))
    }

    @Test fun theLimitComesFromTheConfiguration() {
        val long = "a".repeat(600)
        assertEquals(500, moodNoteToSave(long, 500).length)
        assertEquals(50, moodNoteToSave(long, 50).length)
    }
}
