package io.github.kaptanlimonata.iz.ui

import io.github.kaptanlimonata.iz.ui.design.Feedback
import io.github.kaptanlimonata.iz.ui.design.FeedbackSettings
import io.github.kaptanlimonata.iz.ui.design.Haptic
import io.github.kaptanlimonata.iz.ui.design.HapticOut
import io.github.kaptanlimonata.iz.ui.design.HoldToAct
import io.github.kaptanlimonata.iz.ui.design.IzHaptics
import io.github.kaptanlimonata.iz.ui.design.IzMotion
import io.github.kaptanlimonata.iz.ui.design.SoundOut
import io.github.kaptanlimonata.iz.ui.design.motionMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sound, vibration, motion and the hold gesture of design/iz2/README.md ("Ses", "Titreşim") and handoff/README.md. */
class FeedbackTest {
    private val played = mutableListOf<Pair<String, Float>>()
    private val vibrated = mutableListOf<Haptic>()
    private val sound = object : SoundOut { override fun play(key: String, volume: Float) { played += key to volume } }
    private val haptic = object : HapticOut { override fun vibrate(pattern: Haptic) { vibrated += pattern } }
    private var settings = FeedbackSettings()
    private val feedback = Feedback(sound, haptic) { settings }

    @Test fun `defaults are the preview's`() {
        assertEquals(FeedbackSettings(soundLevel = 0.7f, touchSounds = true, vibration = true), FeedbackSettings())
    }

    @Test fun `a moment plays its sound at the app's level and its pattern`() {
        feedback.moment("save")
        assertEquals(listOf("save" to 0.7f), played)
        assertEquals(listOf(IzHaptics.all.getValue("save")), vibrated)
    }

    @Test fun `touch sounds off silences exactly tap, tick, open and back`() {
        settings = FeedbackSettings(touchSounds = false)
        for (k in listOf("tap", "tick", "open", "back", "save", "delete", "start", "end", "mood", "notify", "reject", "done")) feedback.moment(k)
        assertEquals(listOf("save", "delete", "start", "end", "mood", "notify", "reject", "done"), played.map { it.first })
        assertEquals(12, vibrated.size)   // vibration is a separate setting
    }

    @Test fun `vibration off and level zero`() {
        settings = FeedbackSettings(soundLevel = 0f, vibration = false)
        feedback.moment("save")
        assertTrue(played.isEmpty())
        assertTrue(vibrated.isEmpty())
    }

    @Test fun `haptic-only moments vibrate without a sound`() {
        feedback.moment("charge")
        feedback.moment("holdfill")
        assertTrue(played.isEmpty())
        assertEquals(2, vibrated.size)
    }

    @Test fun `an unknown moment does nothing`() {
        feedback.moment("nope")
        assertTrue(played.isEmpty() && vibrated.isEmpty())
    }

    @Test fun `removed animations shorten motion to a short transition`() {
        val sheet = IzMotion.durations.getValue("sheet").getValue("ms")
        assertEquals(sheet, motionMs(sheet, animatorScale = 1f))
        assertEquals(sheet * 2, motionMs(sheet, animatorScale = 2f))
        assertEquals(150, motionMs(sheet, animatorScale = 0f))
        assertEquals(100, motionMs(100, animatorScale = 0f))
    }

    @Test fun `a hold acts once after 700 ms and a short press does nothing`() {
        val hold = HoldToAct(700)
        hold.press(1_000)
        assertFalse(hold.tick(1_699))
        assertEquals(699f / 700f, hold.progress(1_699), 1e-6f)
        hold.release(1_699)
        assertFalse(hold.tick(5_000))
        assertEquals(0f, hold.progress(5_000))

        hold.press(10_000)
        assertTrue(hold.tick(10_700))
        assertFalse(hold.tick(10_800))   // once per press
        hold.release(10_900)
        assertFalse(hold.tick(11_000))
    }
}
