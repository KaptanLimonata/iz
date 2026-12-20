package io.github.kaptanlimonata.iz.ui.relations

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.relations.RelationsData
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.MorningDay
import io.github.kaptanlimonata.iz.domain.NightState
import io.github.kaptanlimonata.iz.domain.Place
import io.github.kaptanlimonata.iz.domain.PlaceDayInput
import io.github.kaptanlimonata.iz.domain.Relations
import io.github.kaptanlimonata.iz.domain.RelationsConfig
import io.github.kaptanlimonata.iz.domain.RhythmNight
import io.github.kaptanlimonata.iz.domain.ScreenNight
import io.github.kaptanlimonata.iz.domain.StayDay
import io.github.kaptanlimonata.iz.ui.design.Feedback
import io.github.kaptanlimonata.iz.ui.design.FeedbackSettings
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The four relation screens (design/iz2/shots/link_*.png, constellation/app.js LINKVIEW), on results of the
 * real pure computation: each screen with data, without its records, without the watch and without the permission.
 * Every step finds its element again and reads the screen once it shows it. Screenshots (the
 * composed window) go to /sdcard/Download/iz_relations_<name>.png.
 */
@RunWith(AndroidJUnit4::class)
class RelationScreensTest {
    @get:Rule val rule = createComposeRule()

    private val cfg = RelationsConfig()
    private val today = LocalDate.of(2026, 12, 14)
    private fun d(n: Int) = LocalDate.of(2026, 12, n)
    private val all = StatusAccess(usage = true, notifications = true, health = HealthType.entries.toSet())
    private val days = (1..14).map { d(it) }
    private val calls = mutableListOf<String>()
    private val feedback = Feedback({ _, _ -> }, { }) { FeedbackSettings() }

    private fun state(n: Int) = when (n) { 9 -> NightState.SABAHLAMA; 10 -> NightState.RECOVERY; else -> NightState.NIGHT }
    private fun sleep(n: Int, watch: Boolean): Double? = if (!watch || n == 9 || n % 4 == 0) null else listOf(320.0, 345.0, 380.0, 400.0, 430.0, 470.0)[n % 6]
    private fun mood(n: Int) = MoodPoint(-0.6f + n * 0.09f, 0.1f)
    private fun bed(n: Int) = d(n).minusDays(1).atTime(23, 0).let { it.toLocalDate().toEpochDay() * 1440 + 23 * 60 }

    /** A full result for the range, with the watch or not, with moods or not, with stays or not. */
    private fun view(access: StatusAccess = all, watch: Boolean = true, moods: Boolean = true, stays: Boolean = true, nights: Boolean = true, screenCovered: Boolean = true): RelationsView {
        val st = { n: Int -> if (nights) state(n) else NightState.SABAHLAMA }
        val a = Place("TUR.016", "İl Bir", "TUR.016.010", "İlçe A"); val b = Place("TUR.016", "İl Bir", "TUR.016.011", "İlçe B")
        val morning = Relations.morning(days.map { day -> val n = day.dayOfMonth
            MorningDay(day, st(n), if (st(n) == NightState.SABAHLAMA) null else bed(n), if (sleep(n, watch) != null) 15L else null, sleep(n, watch), if (moods) mood(n) else null) }, cfg)
        val rhythm = Relations.rhythm(days.map { day -> val n = day.dayOfMonth
            RhythmNight(day, st(n), sleep(n, watch), if (sleep(n, watch) != null) 15L else null, 1.5, if (moods) listOf(mood(n), null, mood(n + 1), mood(n + 2)) else List(4) { null }) }, cfg)
        val places = Relations.places(days.map { day -> val n = day.dayOfMonth
            PlaceDayInput(day, if (n == 3 || HealthType.STEPS !in access.health) null else 6000.0 + n * 100, if (stays) StayDay(mapOf(a to 600L, b to (if (n % 2 == 0) 700L else 100L)), 30) else null) }, cfg)
        val screen = Relations.screen(days.map { day -> val n = day.dayOfMonth
            val bm = bed(n); val on = listOf(bm - 10..bm + (if (n % 3 == 0) 1L else 10L))
            ScreenNight(day, st(n), if (st(n) == NightState.SABAHLAMA) null else bm, if (sleep(n, watch) != null) 20L else null, if (access.usage) on else null, if (!access.usage) null else if (screenCovered) listOf(bm - 600..bm + 600) else emptyList()) }, cfg)
        val inBed = days.filter { st(it.dayOfMonth) != NightState.SABAHLAMA }.associateWith { 480L }
        return RelationsView(RelationsData.Result(days.first(), days.last(), access, morning, rhythm, places, screen), inBed)
    }

    private fun show(kind: RelationKind, v: RelationsView) = rule.setContent {
        CompositionLocalProvider(LocalFeedback provides feedback) {
            RelationScreen(kind, onBack = { calls += "back" }, onOpen = { calls += "open ${it.name}" }, onPermissions = { calls += "permissions" },
                onImport = { calls += "import" }, today = today, load = { _, _ -> v })
        }
    }

    private fun shows(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun absent(text: String) = assertTrue("\"$text\" is not on the screen", rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty())

    /** The composed window as drawn (captureToImage waits for the frame), written by the shell to /sdcard/Download. */
    private fun shot(name: String) {
        // captureToImage waits 2 s for the window's redraw; a busy emulator can miss it once
        val image = (1..3).firstNotNullOfOrNull { attempt ->
            try { rule.onRoot().captureToImage() } catch (e: androidx.compose.ui.test.ComposeTimeoutException) { if (attempt == 3) throw e else null }
        }!!
        val png = java.io.ByteArrayOutputStream().also { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        // dd writes stdin to the file and nothing to stdout, so the pipe cannot fill while the image is written
        val (out, input) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("dd of=/sdcard/Download/iz_relations_$name.png")
        ParcelFileDescriptor.AutoCloseOutputStream(input).use { it.write(png) }
        ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
    }

    private val noncausal = "Birlikte görülenler; biri ötekinin sebebi demek değildir."

    @Test fun morningColourAndNight() {
        show(RelationKind.MORNING, view())
        shows("Gecenin uykusuna göre sabah rengi")
        shows("6 saatten az"); shows("6-7 saat"); shows("7 saat ve üstü")
        shows("gün gruplara girmedi"); shows(noncausal)
        shows("Gece gece"); shows("sabahladın"); shows("saat verisi yok"); shows("5 sa 20 dk")
        shows("Uyku ve günün ritmi")
        shot("morning")
        rule.onNodeWithText("Uyku ve günün ritmi").performScrollTo().performClick()
        assertEquals(listOf("open RHYTHM"), calls)
    }

    @Test fun morningWithoutMorningRecords() {
        show(RelationKind.MORNING, view(moods = false)); shows("Bu aralıkta sabah ölçümü yok."); shot("morning_empty")
    }

    @Test fun morningWithoutTheWatch() {
        show(RelationKind.MORNING, view(watch = false)); shows("Saat verisi yok: uyku süresi saatten gelir. Bu aralıkta saatten uyku kaydı gelmedi."); shot("morning_nowatch")
    }

    @Test fun morningWithoutThePermission() {
        show(RelationKind.MORNING, view(access = all.copy(health = emptySet())))
        shows("Health Connect'te uyku verisini okuma izni yok."); absent("Gece gece")
        rule.onNodeWithText("İzni aç").performScrollTo().performClick(); assertEquals(listOf("permissions"), calls)
        shot("morning_noperm")
    }

    private fun top(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().single().boundsInRoot.top

    @Test fun sleepAndTheDaysRhythmSortsByDateOrSleep() {
        show(RelationKind.RHYTHM, view())
        shows("Gece ve ertesi gün"); shows("Tarihe göre"); shows("14 Ara"); shows("11 Ara")
        shows("Noktalar: günün dört ölçümü.")
        // by date the newest day leads; 14 Ara (6 sa 20 dk) above 11 Ara (7 sa 50 dk)
        assertTrue(top("14 Ara") < top("11 Ara"))
        shot("rhythm")
        rule.onNodeWithText("Uykuya göre").performScrollTo().performClick()
        // by sleep the longest night leads: 11 Ara now above 14 Ara
        rule.waitUntil(10_000) { top("11 Ara") < top("14 Ara") }
        shot("rhythm_sorted")
        rule.onNodeWithText("Tarihe göre").performScrollTo().performClick()
        rule.waitUntil(10_000) { top("14 Ara") < top("11 Ara") }
    }

    @Test fun rhythmWithoutThePermission() {
        show(RelationKind.RHYTHM, view(access = all.copy(health = emptySet())))
        shows("Health Connect'te uyku verisini okuma izni yok."); absent("Tarihe göre"); shot("rhythm_noperm")
    }

    @Test fun rhythmWithoutTheWatch() {
        show(RelationKind.RHYTHM, view(watch = false)); shows("Saat verisi yok: geceler uzunluğa göre ayrılamıyor."); shot("rhythm_nowatch")
    }

    @Test fun rhythmWithoutNights() {
        show(RelationKind.RHYTHM, view(nights = false)); shows("Bu aralıkta uyku kaydı yok."); shot("rhythm_empty")
    }

    @Test fun stepsAndPlaces() {
        show(RelationKind.STEPS, view())
        shows("Gün gün"); shows("İlçe A, İl Bir 10 sa"); shows("yolda 30 dk"); shows("adım yok")
        shows("İlçeye göre adım"); shows("ort. "); shows(noncausal)
        shot("steps")
    }

    @Test fun stepsWithoutStaysOffersTheImport() {
        show(RelationKind.STEPS, view(stays = false))
        shows("Bu aralıkta kalış yok. Kalışlar Zaman Çizelgesi'nden ya da elle eklenir."); shows("kalış yok")
        shot("steps_empty")
        rule.onNodeWithText("Zaman Çizelgesi'ni içe aktar").performScrollTo().performClick(); assertEquals(listOf("import"), calls)
    }

    @Test fun stepsWithoutThePermissionStillShowsTheStays() {
        show(RelationKind.STEPS, view(access = all.copy(health = emptySet())))
        shows("Health Connect'te adım verisini okuma izni yok."); shows("İlçe A, İl Bir"); shows("adım yok"); absent("İlçeye göre adım")
        shot("steps_noperm")
    }

    /** The call the sky and the "Bağlar" row make: no [RelationScreen]'s `load`, the app's own repository. */
    @Test fun theDefaultCallReadsTheAppsData() {
        rule.setContent { CompositionLocalProvider(LocalFeedback provides feedback) { RelationScreen(RelationKind.STEPS, onBack = {}) } }
        shows("Gün gün")
    }

    @Test fun allLoadsFromTheFirstNight() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val loads = java.util.Collections.synchronizedList(mutableListOf<Pair<LocalDate?, LocalDate>>())
        rule.setContent {
            CompositionLocalProvider(LocalFeedback provides feedback) {
                RelationScreen(RelationKind.STEPS, onBack = {}, today = today, load = { f, t -> loadRelations(ctx, f, t).also { loads += f to t } })
            }
        }
        shows("Gün gün")
        rule.onNodeWithText("Hepsi").performClick()
        rule.waitUntil(10_000) { loads.any { it.first == null } }
        assertEquals(listOf<LocalDate?>(today.minusDays(13), null), loads.map { it.first })
        shows("Gün gün")
    }

    @Test fun lastScreenAndFallingAsleep() {
        show(RelationKind.SCREEN, view())
        shows("Ekran ve uyku"); shows("Ekran kapandıktan uykuya dalana kadar"); shows("Yattıktan sonra ekranda geçen süre")
        shows("yatış 23:00 · ekran kapandı 23:10 · uyku 23:20"); shows("ekrana bakmadın"); shows("saat yok"); shows("sabahladın")
        shot("screen")
    }

    @Test fun screenWithoutUsageAccess() {
        show(RelationKind.SCREEN, view(access = all.copy(usage = false)))
        shows("Kullanım verisi erişimi yok: son ekranın saati bilinmiyor.")
        rule.onNodeWithText("Erişimi aç").performScrollTo().performClick(); assertEquals(listOf("permissions"), calls)
        shot("screen_noperm")
    }

    /** A night whose screen coverage is missing shows only its line, no text below it. */
    @Test fun screenNightWithoutCoverageShowsOnlyItsLine() {
        show(RelationKind.SCREEN, view(screenCovered = false))
        shows("Gece gece"); shows("yatış 23:00"); shows("sabahladın")
        absent("ekran verisi eksik"); absent("ekrana bakmadın"); absent("ekran kapandı 23")
        // the sleep time is known (the watch), the screen-off time is not: "yatış · uyku"
        shows("yatış 23:00 · uyku 23:20")
        // a night without the watch has no sleep time: only the bedtime, then "saat yok"
        assertTrue(rule.onAllNodesWithText("yatış 23:00").fetchSemanticsNodes().isNotEmpty()); shows("saat yok")
        shot("screen_nocoverage")
    }

    @Test fun screenWithoutTheWatch() {
        show(RelationKind.SCREEN, view(watch = false)); shows("Saat verisi yok: uykuya dalış anı saatten gelir."); shot("screen_nowatch")
    }

    @Test fun screenWithoutNights() {
        show(RelationKind.SCREEN, view(nights = false)); shows("Bu aralıkta uyku kaydı yok."); shot("screen_empty")
    }
}
