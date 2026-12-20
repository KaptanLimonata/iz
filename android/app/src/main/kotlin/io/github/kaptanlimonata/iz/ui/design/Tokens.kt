package io.github.kaptanlimonata.iz.ui.design

import androidx.compose.ui.graphics.Color

/** One star of the sky: name, kind, colour, glow, core size and its place on the 407 × 904 dp sky (null: placed by rule). */
data class FieldStyle(val key: String, val name: String, val kind: String, val color: Color, val glow: Color, val coreDp: Float, val xDp: Float?, val yDp: Float?)

/** A text style token: Barlow Condensed (condensed) or Barlow, weight, size (sp), line height (multiple of size). */
data class TypeToken(val condensed: Boolean, val weight: Int, val sizeSp: Float, val lineHeight: Float?)

class Haptic(val timings: LongArray, val amplitudes: IntArray)

data class DurumStyle(val color: Color, val brightness: Float, val alpha: Float, val glowRadiusDp: Float, val glowSpreadDp: Float)

// Values from design/iz2/handoff/tokens.json; DesignTokensTest compares every one with that file.

/** tokens.json "color". */
object IzColor {
    val ink = Color(0xFF05040A)
    val text = Color(0xFFECEBF5)
    val textDim = Color(236, 235, 245, 133)
    val textFaint = Color(236, 235, 245, 82)
    val panel = Color(0xFF0E0C1A)
    val panelRaised = Color(0xFF141128)
    val hairline = Color(220, 215, 255, 23)
    val accent = Color(0xFFCFC8FF)
    val claude = Color(0xFFF6C9A8)
    val pageBackground = Color(0xFF06050C)
    val sheetBackground = Color(0xFF110E20)
    val scrim = Color(2, 1, 8, 153)
    val warnText = Color(0xFFFFD9A8)
    val warnFill = Color(255, 200, 140, 18)
    val danger = Color(0xFFFFB4BD)
    val skyTop = Color(0xFF08061A)
    val skyMid = Color(0xFF05040B)
    val skyBottom = Color(0xFF030308)
    val nebulaViolet = Color(90, 70, 190, 41)
    val nebulaCyan = Color(40, 110, 150, 26)
    val pageSkyDim = Color(6, 5, 12, 158)
    val all: Map<String, Color> = mapOf("ink" to ink, "text" to text, "textDim" to textDim, "textFaint" to textFaint, "panel" to panel, "panelRaised" to panelRaised, "hairline" to hairline, "accent" to accent, "claude" to claude, "pageBackground" to pageBackground, "sheetBackground" to sheetBackground, "scrim" to scrim, "warnText" to warnText, "warnFill" to warnFill, "danger" to danger, "skyTop" to skyTop, "skyMid" to skyMid, "skyBottom" to skyBottom, "nebulaViolet" to nebulaViolet, "nebulaCyan" to nebulaCyan, "pageSkyDim" to pageSkyDim)
}

/** tokens.json "fields". */
object IzFields {
    val all: Map<String, FieldStyle> = linkedMapOf(
        "sleep" to FieldStyle("sleep", "Uyku", "session", Color(0xFFD4CEFF), Color(190, 180, 255, 140), 15f, 128f, 252f),
        "mood" to FieldStyle("mood", "Ruh hali", "mood", Color(0xFFE6E3FF), Color(230, 227, 255, 102), 12f, 292f, 190f),
        "water" to FieldStyle("water", "Su", "water", Color(0xFFA6E0FF), Color(140, 210, 255, 128), 9f, 322f, 352f),
        "reading" to FieldStyle("reading", "Kitap", "session", Color(0xFFFFECCC), Color(255, 225, 180, 115), 9f, 52f, 418f),
        "meal" to FieldStyle("meal", "Yemek", "session", Color(0xFFFFD0C2), Color(255, 190, 170, 115), 9f, 200f, 452f),
        "sport" to FieldStyle("sport", "Spor", "session", Color(0xFFC4FFE2), Color(170, 255, 215, 107), 9f, 334f, 500f),
        "work" to FieldStyle("work", "Çalışma", "session", Color(0xFFD3E6FF), Color(190, 215, 255, 115), 9f, 42f, 556f),
        "location" to FieldStyle("location", "Konum", "location", Color(0xFFFFE3F1), Color(255, 200, 230, 102), 8f, 262f, 604f),
        "shower" to FieldStyle("shower", "Duş", "session", Color(0xFFCFEAFF), Color(180, 225, 255, 115), 8f, null, null),
        "hobby" to FieldStyle("hobby", "Hobiler", "session", Color(0xFFF4D4FF), Color(235, 195, 255, 115), 9f, 196f, 348f),
        "chores" to FieldStyle("chores", "Ev işi", "session", Color(0xFFE6F0CC), Color(220, 235, 190, 107), 8f, null, null),
        "weight" to FieldStyle("weight", "Kilo", "weight", Color(0xFFECE6FF), Color(220, 210, 255, 107), 8f, null, null),
        "coffee" to FieldStyle("coffee", "Kahve", "daily", Color(0xFFF3DCC4), Color(240, 210, 180, 102), 7f, null, null),
        "screen" to FieldStyle("screen", "Ekran süresi", "passive", Color(0xFFDCD8F5), Color(200, 195, 255, 102), 5f, 70f, 700f),
        "steps" to FieldStyle("steps", "Adım", "passive", Color(0xFFE2F5D8), Color(210, 245, 200, 102), 5f, 300f, 690f),
        "notif" to FieldStyle("notif", "Bildirim", "passive", Color(0xFFDCD8F5), Color(200, 195, 255, 102), 5f, 330f, 790f),
    )
}

/** tokens.json "typography". */
object IzType {
    val all: Map<String, TypeToken> = linkedMapOf(
        "brand" to TypeToken(true, 600, 26f, 1f),
        "pageTitle" to TypeToken(true, 600, 24f, 1.05f),
        "sheetTitle" to TypeToken(true, 600, 24f, 1.1f),
        "heroValue" to TypeToken(true, 600, 30f, 1.05f),
        "sectionTitle" to TypeToken(true, 600, 15f, 1f),
        "dayHeader" to TypeToken(true, 600, 12.5f, 1f),
        "starName" to TypeToken(true, 600, 14f, 1.1f),
        "starValue" to TypeToken(false, 400, 11.5f, null),
        "statValue" to TypeToken(true, 600, 19f, 1.1f),
        "dimensionName" to TypeToken(true, 600, 16f, null),
        "moodQuestion" to TypeToken(true, 600, 22f, 1.2f),
        "rowTitle" to TypeToken(false, 400, 15f, null),
        "rowMeta" to TypeToken(false, 400, 12f, null),
        "note" to TypeToken(false, 400, 12.5f, null),
        "chip" to TypeToken(false, 400, 13.5f, null),
        "pill" to TypeToken(false, 600, 14.5f, 1f),
        "actionButton" to TypeToken(false, 600, 16f, 1f),
        "input" to TypeToken(false, 400, 16f, null),
    )
}

/** tokens.json "radius", "touch", "spacing" (CSS order: top right bottom left), "screen", "glow". */
object IzDims {
    val radius: Map<String, Float> = linkedMapOf("card" to 18f, "pill" to 18f, "action" to 18f, "option" to 18f, "chip" to 18f, "sheet" to 28f, "input" to 16f, "timeChip" to 16f, "preset" to 16f, "stat" to 14f)
    val touch: Map<String, Float> = linkedMapOf("iconButton" to 44f, "row" to 52f, "action" to 48f, "pill" to 44f, "chip" to 42f, "timeChip" to 48f, "star" to 76f, "stepperButton" to 48f)
    val spacing: Map<String, List<Float>> = linkedMapOf("pagePadding" to listOf(4f, 18f, 40f), "headerPadding" to listOf(40f, 10f, 6f, 4f), "cardPadding" to listOf(14f), "sheetPadding" to listOf(10f, 20f, 22f), "sheetInset" to listOf(8f), "rowPadding" to listOf(12f, 6f, 12f, 4f), "actionsGap" to listOf(8f), "statsGap" to listOf(8f), "sectionMargin" to listOf(6f, 0f, 22f))
    const val outerGlowAlpha = 0.16f
    const val skyWidthDp = 407f
    const val skyHeightDp = 904f
}

/** tokens.json "motion": durations (ms) per moment, easing control points. */
object IzMotion {
    val durations: Map<String, Map<String, Int>> = linkedMapOf(
        "pageEnter" to mapOf("opacityMs" to 320, "transformMs" to 420),
        "pageExit" to mapOf("opacityMs" to 200, "transformMs" to 220),
        "sheet" to mapOf("ms" to 420),
        "holdToAct" to mapOf("ms" to 700),
        "gather" to mapOf("ms" to 700),
        "runningSpikes" to mapOf("ms" to 24000),
        "nightFalls" to mapOf("ms" to 1600),
        "dawn" to mapOf("ms" to 3200),
        "ripple" to mapOf("ms" to 900),
        "starBorn" to mapOf("ms" to 1400),
        "moodOpen" to mapOf("opacityMs" to 450, "transformMs" to 600),
        "moodFly" to mapOf("ms" to 800),
        "holdConfirm" to mapOf("ms0" to 1400, "ms1" to 1600),
        "switch" to mapOf("ms" to 300),
        "whisper" to mapOf("ms0" to 250, "ms1" to 300),
    )
    val easingPoints: Map<String, List<Float>> = linkedMapOf("standard" to listOf(0.16f, 1f, 0.3f, 1f), "gather" to listOf(0.5f, 0f, 0.75f, 0f), "fly" to listOf(0.6f, 0f, 0.2f, 1f))
    const val pageEnterFromScale = 1.04f
    const val pageExitToScale = 0.98f
}

/** tokens.json "haptics": VibrationEffect.createWaveform(timings, amplitudes, -1). */
object IzHaptics {
    val all: Map<String, Haptic> = linkedMapOf(
        "tap" to Haptic(longArrayOf(0, 8), intArrayOf(0, 60)),
        "tick" to Haptic(longArrayOf(0, 4), intArrayOf(0, 40)),
        "open" to Haptic(longArrayOf(0, 12), intArrayOf(0, 80)),
        "back" to Haptic(longArrayOf(0, 6), intArrayOf(0, 40)),
        "charge" to Haptic(longArrayOf(0, 10), intArrayOf(0, 50)),
        "save" to Haptic(longArrayOf(0, 14, 40, 22), intArrayOf(0, 120, 0, 170)),
        "delete" to Haptic(longArrayOf(0, 40, 60, 18), intArrayOf(0, 200, 0, 90)),
        "done" to Haptic(longArrayOf(0, 20, 50, 20, 50, 40), intArrayOf(0, 120, 0, 160, 0, 230)),
        "start" to Haptic(longArrayOf(0, 18, 70, 26, 70, 60), intArrayOf(0, 90, 0, 160, 0, 255)),
        "end" to Haptic(longArrayOf(0, 60, 90, 26, 90, 14), intArrayOf(0, 220, 0, 120, 0, 60)),
        "mood" to Haptic(longArrayOf(0, 30, 50, 120), intArrayOf(0, 150, 0, 60)),
        "notify" to Haptic(longArrayOf(0, 40, 120, 40), intArrayOf(0, 180, 0, 180)),
        "reject" to Haptic(longArrayOf(0, 14, 50, 14), intArrayOf(0, 200, 0, 200)),
        "holdfill" to Haptic(longArrayOf(0, 10), intArrayOf(0, 40)),
    )
}

/** tokens.json "sounds": the moment's key → whether it is a touch sound (silent when touch sounds are off). */
object IzSounds {
    val touchSound: Map<String, Boolean> = linkedMapOf("back" to true, "delete" to false, "done" to false, "end" to false, "mood" to false, "notify" to false, "open" to true, "reject" to false, "save" to false, "start" to false, "tap" to true, "tick" to true)
}

/** tokens.json "durum": the Status light of each state. */
object IzDurum {
    val all: Map<String, DurumStyle> = linkedMapOf(
        "belirgin iyi" to DurumStyle(Color(0xFFF6F4FF), 1f, 1f, 28f, 9f),
        "iyi" to DurumStyle(Color(0xFFE2DEFF), 0.8f, 0.88f, 23.6f, 7.4f),
        "olağan" to DurumStyle(Color(0xFFD6D2EA), 0.56f, 0.736f, 18.3f, 5.5f),
        "düşük" to DurumStyle(Color(0xFFFFC79E), 0.36f, 0.616f, 13.9f, 3.9f),
        "belirgin düşük" to DurumStyle(Color(0xFFFF9F78), 0.2f, 0.52f, 10.4f, 2.6f),
    )
}
