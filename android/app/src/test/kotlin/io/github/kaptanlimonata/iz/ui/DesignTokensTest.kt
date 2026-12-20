package io.github.kaptanlimonata.iz.ui

import androidx.compose.ui.graphics.toArgb
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzDims
import io.github.kaptanlimonata.iz.ui.design.IzDurum
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.IzHaptics
import io.github.kaptanlimonata.iz.ui.design.IzMotion
import io.github.kaptanlimonata.iz.ui.design.IzSounds
import io.github.kaptanlimonata.iz.ui.design.IzType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The design tokens of the approved Constellation design (design/iz2/handoff/tokens.json) are the single
 * source: every value the app uses is compared here with that file, so a regenerated package that changes a value
 * fails this test until the Kotlin tokens follow.
 */
class DesignTokensTest {
    private val tokens: JsonObject = run {
        // the unit tests run in android/app
        val f = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "design/iz2/handoff/tokens.json") }.first { it.exists() }
        Json.parseToJsonElement(f.readText()).jsonObject
    }

    /** "#rrggbb" or "rgba(r,g,b,a)" → ARGB. */
    private fun css(s: String): Int {
        val t = s.trim()
        if (t.startsWith("#")) return (0xFF000000 or t.substring(1).toLong(16)).toInt()
        val p = t.removePrefix("rgba(").removeSuffix(")").split(",").map { it.trim() }
        val a = (p[3].toFloat() * 255).roundToInt()
        return (a shl 24) or (p[0].toInt() shl 16) or (p[1].toInt() shl 8) or p[2].toInt()
    }

    private fun assertArgb(what: String, expected: Int, actual: Int) {
        val ok = (0..3).all { abs(((expected shr (it * 8)) and 0xFF) - ((actual shr (it * 8)) and 0xFF)) <= 1 }
        assertTrue("$what: expected ${Integer.toHexString(expected)}, got ${Integer.toHexString(actual)}", ok)
    }

    private fun px(s: String) = s.trim().removeSuffix("px").toFloat()

    @Test fun colors() {
        val c = tokens["color"]!!.jsonObject
        assertEquals(c.keys, IzColor.all.keys)
        for ((k, v) in c) assertArgb("color.$k", css(v.jsonPrimitive.content), IzColor.all.getValue(k).toArgb())
    }

    @Test fun fields() {
        val f = tokens["fields"]!!.jsonObject
        assertEquals(f.keys, IzFields.all.keys)
        for ((k, v) in f) {
            val o = v.jsonObject
            val s = IzFields.all.getValue(k)
            assertEquals("fields.$k.name", o["name"]!!.jsonPrimitive.content, s.name)
            assertEquals("fields.$k.kind", o["kind"]!!.jsonPrimitive.content, s.kind)
            assertArgb("fields.$k.color", css(o["color"]!!.jsonPrimitive.content), s.color.toArgb())
            assertArgb("fields.$k.glow", css(o["glow"]!!.jsonPrimitive.content), s.glow.toArgb())
            assertEquals("fields.$k.coreDp", o["coreDp"]!!.jsonPrimitive.float, s.coreDp, 0f)
            fun opt(key: String) = o[key].let { if (it == null || it is JsonNull) null else it.jsonPrimitive.float }
            assertEquals("fields.$k.xDp", opt("xDp"), s.xDp)
            assertEquals("fields.$k.yDp", opt("yDp"), s.yDp)
        }
    }

    @Test fun typography() {
        val t = tokens["typography"]!!.jsonObject.filterKeys { it !in setOf("families", "numbers") }
        assertEquals(t.keys, IzType.all.keys)
        for ((k, v) in t) {
            val o = v.jsonObject
            val s = IzType.all.getValue(k)
            assertEquals("typography.$k.sizeSp", o["sizeSp"]!!.jsonPrimitive.float, s.sizeSp, 0f)
            o["family"]?.let { assertEquals("typography.$k.family", it.jsonPrimitive.content == "Barlow Condensed", s.condensed) }
            o["weight"]?.let { assertEquals("typography.$k.weight", it.jsonPrimitive.int, s.weight) }
            val lh = o["lineHeight"]
            if (lh != null && lh !is JsonNull) assertEquals("typography.$k.lineHeight", lh.jsonPrimitive.float, s.lineHeight!!, 0f)
        }
    }

    @Test fun radius_touch_and_spacing() {
        for ((k, v) in tokens["radius"]!!.jsonObject) assertEquals("radius.$k", px(v.jsonPrimitive.content), IzDims.radius.getValue(k), 0f)
        assertEquals(tokens["radius"]!!.jsonObject.keys, IzDims.radius.keys)
        for ((k, v) in tokens["touch"]!!.jsonObject) assertEquals("touch.$k", px(v.jsonPrimitive.content), IzDims.touch.getValue(k), 0f)
        assertEquals(tokens["touch"]!!.jsonObject.keys, IzDims.touch.keys)
        for ((k, v) in tokens["spacing"]!!.jsonObject) {
            val parts = v.jsonPrimitive.content.split(" ").map(::px)
            assertEquals("spacing.$k", parts, IzDims.spacing.getValue(k))
        }
        assertEquals(tokens["spacing"]!!.jsonObject.keys, IzDims.spacing.keys)
        assertEquals(tokens["glow"]!!.jsonObject["outerGlowAlpha"]!!.jsonPrimitive.float, IzDims.outerGlowAlpha, 0f)
        val screen = tokens["screen"]!!.jsonObject
        assertEquals(screen["widthDp"]!!.jsonPrimitive.float, IzDims.skyWidthDp, 0f)
        assertEquals(screen["heightDp"]!!.jsonPrimitive.float, IzDims.skyHeightDp, 0f)
    }

    @Test fun motion() {
        val m = tokens["motion"]!!.jsonObject
        for ((k, v) in m) {
            if (k.startsWith("_") || k == "reducedMotion") continue
            val o = v.jsonObject
            val expected = buildMap {
                o["ms"]?.let { ms -> if (ms is JsonArray) ms.forEachIndexed { i, e -> put("ms$i", e.jsonPrimitive.int) } else put("ms", ms.jsonPrimitive.int) }
                o["opacityMs"]?.let { put("opacityMs", it.jsonPrimitive.int) }
                o["transformMs"]?.let { put("transformMs", it.jsonPrimitive.int) }
            }
            assertEquals("motion.$k", expected, IzMotion.durations.getValue(k))
        }
        assertEquals(m.keys.filterNot { it.startsWith("_") || it == "reducedMotion" }.toSet(), IzMotion.durations.keys)
        assertEquals(m["pageEnter"]!!.jsonObject["fromScale"]!!.jsonPrimitive.float, IzMotion.pageEnterFromScale, 0f)
        assertEquals(m["pageExit"]!!.jsonObject["toScale"]!!.jsonPrimitive.float, IzMotion.pageExitToScale, 0f)
        for ((k, v) in m["_easing"]!!.jsonObject) {
            val n = v.jsonPrimitive.content.removePrefix("cubic-bezier(").removeSuffix(")").split(",").map { it.trim().toFloat() }
            assertEquals("motion._easing.$k", n, IzMotion.easingPoints.getValue(k))
        }
    }

    @Test fun haptics() {
        val h = tokens["haptics"]!!.jsonObject
        assertEquals(h.keys, IzHaptics.all.keys)
        for ((k, v) in h) {
            val o = v.jsonObject
            val p = IzHaptics.all.getValue(k)
            assertEquals("haptics.$k.timings", o["timings"]!!.jsonArray.map { it.jsonPrimitive.long }, p.timings.toList())
            assertEquals("haptics.$k.amplitudes", o["amplitudes"]!!.jsonArray.map { it.jsonPrimitive.int }, p.amplitudes.toList())
        }
    }

    @Test fun sounds() {
        val s = tokens["sounds"]!!.jsonObject.filterKeys { !it.startsWith("_") }
        assertEquals(s.keys, IzSounds.touchSound.keys)
        for ((k, v) in s) assertEquals("sounds.$k.touchSound", v.jsonObject["touchSound"]!!.jsonPrimitive.boolean, IzSounds.touchSound.getValue(k))
    }

    @Test fun durum() {
        val d = tokens["durum"]!!.jsonObject.filterValues { it.jsonObject["color"] != null }
        assertEquals(d.keys, IzDurum.all.keys)
        for ((k, v) in d) {
            val o = v.jsonObject
            val s = IzDurum.all.getValue(k)
            assertArgb("durum.$k.color", css(o["color"]!!.jsonPrimitive.content), s.color.toArgb())
            assertEquals("durum.$k.brightness", o["brightness"]!!.jsonPrimitive.float, s.brightness, 0f)
            assertEquals("durum.$k.alpha", o["alpha"]!!.jsonPrimitive.float, s.alpha, 1e-6f)
            assertEquals("durum.$k.glowRadiusDp", o["glowRadiusDp"]!!.jsonPrimitive.float, s.glowRadiusDp, 1e-6f)
            assertEquals("durum.$k.glowSpreadDp", o["glowSpreadDp"]!!.jsonPrimitive.float, s.glowSpreadDp, 1e-6f)
        }
    }
}
