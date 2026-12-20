package io.github.kaptanlimonata.iz.ui.design

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.kaptanlimonata.iz.R

/** Barlow (text, buttons) and Barlow Condensed (titles, names, large values); SIL OFL 1.1 (res/raw/ofl_barlow.txt). */
object IzFonts {
    val text = FontFamily(Font(R.font.barlow_regular, FontWeight.Normal), Font(R.font.barlow_semibold, FontWeight.SemiBold))
    val display = FontFamily(Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold))
}

/** A Compose text style from a typography token (tokens.json "typography"). */
fun style(name: String, color: androidx.compose.ui.graphics.Color = IzColor.text): TextStyle {
    val t = IzType.all.getValue(name)
    return TextStyle(
        fontFamily = if (t.condensed) IzFonts.display else IzFonts.text,
        fontWeight = FontWeight(t.weight),
        fontSize = t.sizeSp.sp,
        lineHeight = t.lineHeight?.em ?: TextStyle.Default.lineHeight,
        color = color,
        fontFeatureSettings = if (name in setOf("rowTitle", "heroValue", "statValue", "starValue")) "tnum" else null,
    )
}

/** Shorthands for dimensions (tokens radius, touch). */
object D {
    fun radius(name: String): Dp = IzDims.radius.getValue(name).dp
    fun touch(name: String): Dp = IzDims.touch.getValue(name).dp
    fun shape(name: String) = RoundedCornerShape(radius(name))
}

/** Easing curves (tokens motion._easing). */
object IzEasing {
    private fun of(name: String): Easing = IzMotion.easingPoints.getValue(name).let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    val standard = of("standard")
    val gather = of("gather")
    val fly = of("fly")
}

/** Durations under Android's animator scale (tokens motion; "Animasyonları kaldır" shortens them, handoff/README.md). */
class IzMotionScale(private val animatorScale: Float) {
    val reduced: Boolean get() = animatorScale == 0f
    fun ms(moment: String, part: String = "ms"): Int = motionMs(IzMotion.durations.getValue(moment).getValue(part), animatorScale)
}

val LocalFeedback = staticCompositionLocalOf<Feedback> { Feedback({ _, _ -> }, { }) { FeedbackSettings() } }
val LocalMotion = staticCompositionLocalOf { IzMotionScale(1f) }

private val ConstellationScheme = darkColorScheme(
    primary = IzColor.accent,
    onPrimary = IzColor.ink,
    background = IzColor.pageBackground,
    onBackground = IzColor.text,
    surface = IzColor.panel,
    onSurface = IzColor.text,
    surfaceVariant = IzColor.panelRaised,
    onSurfaceVariant = IzColor.textDim,
    outline = IzColor.hairline,
    error = IzColor.danger,
    scrim = IzColor.scrim,
)

/** The Constellation theme (design/iz2): colours, Barlow, feedback and motion for the whole app. */
@Composable
fun ConstellationTheme(feedback: Feedback, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scale = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
    CompositionLocalProvider(LocalFeedback provides feedback, LocalMotion provides IzMotionScale(scale)) {
        MaterialTheme(colorScheme = ConstellationScheme) {
            content()
        }
    }
}

/** A whole number with thousands grouped by a dot, as the design writes counts: 8.419 adım, 2.390 ml, 1.638 kcal. */
fun grouped(v: Double): String {
    val n = Math.round(v)
    val s = kotlin.math.abs(n).toString().reversed().chunked(3).joinToString(".").reversed()
    return if (n < 0) "−$s" else s
}
