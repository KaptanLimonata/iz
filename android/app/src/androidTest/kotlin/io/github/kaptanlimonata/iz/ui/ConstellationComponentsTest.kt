package io.github.kaptanlimonata.iz.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kaptanlimonata.iz.ui.design.Feedback
import io.github.kaptanlimonata.iz.ui.design.FeedbackSettings
import io.github.kaptanlimonata.iz.ui.design.HoldConfirmButton
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzSwitch
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.RecordRow
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.Whisper
import androidx.compose.runtime.CompositionLocalProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Constellation's components (design/iz2/handoff/components.md) through the semantic tree. */
@RunWith(AndroidJUnit4::class)
class ConstellationComponentsTest {
    @get:Rule val rule = createComposeRule()

    private val moments = mutableListOf<String>()
    private val feedback = Feedback({ k, _ -> moments += k }, { }) { FeedbackSettings() }

    private fun content(body: @androidx.compose.runtime.Composable () -> Unit) =
        rule.setContent { CompositionLocalProvider(LocalFeedback provides feedback) { body() } }

    @Test fun claudes_record_carries_the_spark_with_its_label() {
        content { RecordRow("01:11 → 07:37", null, "6 sa 26 dk", marker = { StarMarker(IzColor.accent, IzColor.accent) }, onClick = {}, claude = true) }
        rule.onNodeWithContentDescription("Claude ekledi").assertExists()
    }

    @Test fun every_hold_on_a_star_acts_on_the_latest_value() {
        // the hold's action reads the card of the latest composition: a second hold adds to what the first one saved
        var holds by mutableIntStateOf(0)
        val t = io.github.kaptanlimonata.iz.data.db.Tracker(name = "Ruh hali", type = io.github.kaptanlimonata.iz.domain.TrackerType.MOOD, color = 0xFFE6E3FFL, icon = "smile")
        content {
            val seen = holds
            val star = io.github.kaptanlimonata.iz.ui.sky.SkyStar(io.github.kaptanlimonata.iz.ui.home.MoodCard(t, emptyList(), seen), io.github.kaptanlimonata.iz.ui.design.IzFields.all.getValue("mood"), 100f, 100f, "x", false)
            Box(Modifier.fillMaxSize()) { io.github.kaptanlimonata.iz.ui.sky.StarView(star, 1f, 1f, dimmed = false, onTap = {}, onHold = { holds = seen + 1 }) }
        }
        val node = rule.onNodeWithContentDescription("Ruh hali, x")
        node.performTouchInput { longClick(durationMillis = 1000) }
        rule.waitForIdle()
        node.performTouchInput { longClick(durationMillis = 1000) }
        rule.waitForIdle()
        org.junit.Assert.assertEquals(2, holds)
    }

    @Test fun hold_to_confirm_runs_the_latest_action() {
        // what is confirmed is decided by the latest composition: after the first confirm, the second confirms the next
        var confirmed by mutableIntStateOf(0)
        content {
            val seen = confirmed
            HoldConfirmButton("Sil", onConfirm = { confirmed = seen + 1 }, holdMs = 400)
        }
        val node = rule.onNodeWithContentDescription("Sil (basılı tut)")
        node.performTouchInput { longClick(durationMillis = 700) }
        rule.waitForIdle()
        node.performTouchInput { longClick(durationMillis = 700) }
        rule.waitForIdle()
        org.junit.Assert.assertEquals(2, confirmed)
    }

    @Test fun hold_to_confirm_ignores_a_short_press_and_confirms_a_long_one() {
        var confirmed by mutableIntStateOf(0)
        content { HoldConfirmButton("Sil", onConfirm = { confirmed++ }, holdMs = 600) }
        val node = rule.onNodeWithContentDescription("Sil (basılı tut)")
        node.performClick()
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(0, confirmed)
        node.performTouchInput { longClick(durationMillis = 900) }
        rule.waitForIdle()
        assertEquals(1, confirmed)
        assert(moments.contains("delete"))
    }

    @Test fun the_switch_changes_its_state() {
        var on by mutableStateOf(false)
        content { IzSwitch(on, { on = it }, "Titreşim") }
        rule.onNodeWithContentDescription("Titreşim").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "kapalı")).performClick()
        rule.onNodeWithContentDescription("Titreşim").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "açık"))
        assert(moments.contains("tap"))
    }

    @Test fun the_page_header_goes_back_with_the_back_sound() {
        var back = 0
        content { Page("Uyku", onBack = { back++ }) { Text("içerik") } }
        rule.onNodeWithContentDescription("Geri").performClick()
        assertEquals(1, back)
        assertEquals(listOf("back"), moments)
    }

    @Test fun the_whisper_offers_undo() {
        var undone = 0
        content { Box(Modifier.fillMaxSize()) { Whisper("Kayıt silindi", onDismiss = {}, actionLabel = "geri al", onAction = { undone++ }) } }
        rule.onNodeWithText("Kayıt silindi").assertExists()
        rule.onNodeWithText("geri al").performClick()
        assertEquals(1, undone)
    }

    @Test fun the_sleep_star_offers_its_main_action_to_accessibility() {
        // ActivityPermissionFlowTest starts the night through this action name
        content { io.github.kaptanlimonata.iz.ui.sky.SkyScreen(onOpenTracker = {}, onSettings = {}, onMoodEntry = {}, onDayEntry = {}) }
        // the stars come in as their cards load: wait for the sleep star, not for the first star
        fun actions() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes()
            .flatMap { it.config[SemanticsActions.CustomActions].map { a -> a.label } }
        runCatching { rule.waitUntil(5_000) { actions().any { it.startsWith("Uyku, ") } } }
        val got = actions()
        assert("Uyku, başlat" in got || "Uyku, bitir" in got) { got.toString() }
    }
}
