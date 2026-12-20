package io.github.kaptanlimonata.iz.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.round

/** `up`: higher is good; `down`: lower is good; `both`: moving away either way is not good (status.md section 2). */
enum class Direction { UP, DOWN, BOTH }

/** The four dimensions (status.md section 2); heart rate and its Toparlanma dimension are not in İz. */
enum class Dimension(val title: String) { REST("Dinlenme"), RHYTHM("Ritim"), MOVEMENT("Hareket"), BALANCE("Denge") }

/** The seven states the screen shows, with the design's keys (`tokens.json` `durum`). */
enum class Level(val label: String) {
    MARKED_GOOD("belirgin iyi"), GOOD("iyi"), USUAL("olağan"), LOW("düşük"), MARKED_LOW("belirgin düşük"), LEARNING("öğreniyor"), NO_DATA("veri yok")
}

enum class MeasureState { COMPUTED, LEARNING, MISSING_DATA, NO_DATA }

/** Units of the amounts in sentences. */
enum class MeasureUnit { MINUTES, STEPS, ML, COUNT, PER_HOUR, NONE }

/**
 * A measure of status.md section 2. [completeOnWake]: sleep measures are complete when the main
 * sleep that opens the day ends, so their evaluation day is today; the others' today is not complete (yesterday).
 */
data class Measure(val key: String, val dimension: Dimension, val direction: Direction, val unit: MeasureUnit, val completeOnWake: Boolean)

object Measures {
    val ALL = listOf(
        Measure("sleep_duration", Dimension.REST, Direction.UP, MeasureUnit.MINUTES, true),
        Measure("waketime", Dimension.REST, Direction.BOTH, MeasureUnit.MINUTES, true),
        Measure("bedtime", Dimension.REST, Direction.BOTH, MeasureUnit.MINUTES, true),
        Measure("sleep_latency", Dimension.REST, Direction.DOWN, MeasureUnit.MINUTES, true),
        Measure("night_motion", Dimension.REST, Direction.DOWN, MeasureUnit.PER_HOUR, true),
        Measure("mood_valence", Dimension.RHYTHM, Direction.UP, MeasureUnit.NONE, false),
        Measure("mood_arousal", Dimension.RHYTHM, Direction.BOTH, MeasureUnit.NONE, false),
        Measure("steps", Dimension.MOVEMENT, Direction.UP, MeasureUnit.STEPS, false),
        Measure("sport_minutes", Dimension.MOVEMENT, Direction.UP, MeasureUnit.MINUTES, false),
        Measure("water", Dimension.BALANCE, Direction.UP, MeasureUnit.ML, false),
        Measure("screen_time", Dimension.BALANCE, Direction.DOWN, MeasureUnit.MINUTES, false),
        Measure("notifications", Dimension.BALANCE, Direction.DOWN, MeasureUnit.COUNT, false),
    )
    private val BY_KEY = ALL.associateBy { it.key }
    fun get(key: String): Measure = BY_KEY[key] ?: throw IllegalArgumentException("no measure $key")
}

/** One measure's result: [s] signed deviation, [r] window mean, [m] baseline median, [spread] S; [evalDay] its T. */
data class MeasureResult(
    val key: String, val state: MeasureState, val s: Double?, val r: Double?, val m: Double?, val spread: Double?,
    val evalDay: LocalDate, val noDataReason: String?,
)

/**
 * A dimension's state: [level], [s] (s_D), [arrow] "yukarı"/"aşağı" (the speaking measure's r − M) or null,
 * [reasonKey] "<measure><+|->", "usual", "learning" or "no_data:<reason>", the speaking measure and its rounded amount.
 */
data class DimensionResult(
    val dimension: Dimension, val level: Level, val s: Double?, val arrow: String?, val reasonKey: String,
    val reasonMeasure: String?, val amount: Double?, val window: Int?,
)

/** The overall state ("tek durum") of [day], its dimensions and measures. Never stored. */
data class StatusResult(
    val day: LocalDate, val level: Level, val s: Double?, val reasonKey: String, val reasonMeasure: String?, val amount: Double?,
    val window: Int?, val dimensions: List<DimensionResult>, val measures: List<MeasureResult>,
)

/**
 * The numbers of tracking.json `status` (status.md section 8). Every value has a range; cross-field rules
 * (minBaselineDays ≤ baselineDays, minWindowDays ≤ windowDays, 0 < t1 < t2 ≤ zClip, reasonThreshold ≤ zClip) fall back
 * to the defaults of the failing fields.
 */
data class StatusConfig(
    val baselineDays: Int = 28,
    val minBaselineDays: Int = 14,
    val windowDays: Map<String, Int> = mapOf("sport_minutes" to 7),
    val minWindowDays: Map<String, Int> = mapOf("sport_minutes" to 7),
    val minSpread: Map<String, Double> = DEFAULT_SPREAD,
    val weights: Map<String, Double> = emptyMap(),
    val zClip: Double = 3.0,
    val t1: Double = 0.5,
    val t2: Double = 1.5,
    val minDimensions: Int = 2,
    val reasonThreshold: Double = 1.0,
    val roundMinutes: Int = 15,
    val roundSteps: Int = 500,
    val roundWaterMl: Int = 100,
    val roundCount: Int = 5,
    val minCoverageHours: Int = 20,
) {
    fun window(k: String) = windowDays[k] ?: DEFAULT_WINDOW
    fun minWindow(k: String) = minWindowDays[k] ?: minOf(DEFAULT_MIN_WINDOW, window(k))
    fun spreadFloor(k: String) = minSpread[k] ?: 1.0
    fun weight(k: String) = weights[k] ?: 1.0

    companion object {
        const val DEFAULT_WINDOW = 3
        const val DEFAULT_MIN_WINDOW = 2
        val DEFAULT_SPREAD = mapOf(
            "sleep_duration" to 20.0, "bedtime" to 20.0, "waketime" to 20.0, "sleep_latency" to 5.0, "night_motion" to 0.5,
            "mood_valence" to 0.1, "mood_arousal" to 0.1, "steps" to 1000.0, "sport_minutes" to 15.0,
            "water" to 250.0, "screen_time" to 20.0, "notifications" to 10.0,
        )

        /** Reads tracking.json's `status` section; a missing section gives the defaults. Problems go to [log]. */
        fun parse(text: String?, log: (String) -> Unit): StatusConfig {
            val d = StatusConfig()
            val root = text?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return d
            val st = root["status"] as? JsonObject ?: return d
            fun num(o: JsonObject, k: String, path: String, ok: (Double) -> Boolean, def: Double): Double {
                val e = o[k] ?: return def
                val v = (e as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
                if (v == null || !ok(v)) { log("status.$path = $e is out of range; using default $def"); return def }
                return v
            }
            fun int(o: JsonObject, k: String, path: String, range: IntRange, def: Int): Int {
                val e = o[k] ?: return def
                val v = (e as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                if (v == null || v !in range) { log("status.$path = $e is not an integer in $range; using default $def"); return def }
                return v
            }
            fun obj(k: String) = st[k] as? JsonObject ?: JsonObject(emptyMap())
            val keys = Measures.ALL.map { it.key }.toSet()
            fun keyed(k: String) = obj(k).keys.filter { key -> (key in keys).also { if (!it) log("status.$k.$key: no such measure; ignored") } }

            val baseline = int(st, "baselineDays", "baselineDays", 14..90, d.baselineDays)
            var minBaseline = int(st, "minBaselineDays", "minBaselineDays", 7..60, d.minBaselineDays)
            if (minBaseline > baseline) { log("status.minBaselineDays $minBaseline > baselineDays $baseline; using default"); minBaseline = minOf(d.minBaselineDays, baseline) }
            val window = HashMap(d.windowDays)
            for (k in keyed("windowDays")) window[k] = int(obj("windowDays"), k, "windowDays.$k", 1..14, d.window(k))
            val minWindow = HashMap(d.minWindowDays)
            for (k in keyed("minWindowDays")) {
                val v = int(obj("minWindowDays"), k, "minWindowDays.$k", 1..14, d.minWindow(k))
                val w = window[k] ?: DEFAULT_WINDOW
                if (v > w) { log("status.minWindowDays.$k $v > windowDays $w; using default"); minWindow[k] = minOf(d.minWindow(k), w) } else minWindow[k] = v
            }
            val spread = HashMap(d.minSpread)
            for (k in keyed("minSpread")) spread[k] = num(obj("minSpread"), k, "minSpread.$k", { it > 0 }, d.spreadFloor(k))
            val weights = HashMap<String, Double>()
            for (k in keyed("weights")) weights[k] = num(obj("weights"), k, "weights.$k", { it in 0.0..5.0 }, 1.0)
            val zClip = num(st, "zClip", "zClip", { it in 1.0..10.0 }, d.zClip)
            var t1 = num(st, "t1", "t1", { it > 0 }, d.t1); var t2 = num(st, "t2", "t2", { it > 0 }, d.t2)
            if (!(t1 < t2 && t2 <= zClip)) { log("status.t1 $t1, t2 $t2 do not satisfy 0 < t1 < t2 ≤ zClip $zClip; using defaults"); t1 = d.t1; t2 = d.t2 }
            val reason = num(st, "reasonThreshold", "reasonThreshold", { it in 0.0..zClip }, d.reasonThreshold)
            return StatusConfig(
                baselineDays = baseline, minBaselineDays = minBaseline, windowDays = window, minWindowDays = minWindow, minSpread = spread,
                weights = weights, zClip = zClip, t1 = t1, t2 = t2,
                minDimensions = int(st, "minDimensions", "minDimensions", 1..Dimension.entries.size, d.minDimensions), reasonThreshold = reason,
                roundMinutes = int(st, "roundMinutes", "roundMinutes", 1..240, d.roundMinutes),
                roundSteps = int(st, "roundSteps", "roundSteps", 1..10000, d.roundSteps),
                roundWaterMl = int(st, "roundWaterMl", "roundWaterMl", 1..1000, d.roundWaterMl),
                roundCount = int(st, "roundCount", "roundCount", 1..1000, d.roundCount),
                minCoverageHours = int(st, "minCoverageHours", "minCoverageHours", 1..24, d.minCoverageHours),
            )
        }
    }
}

/** The Durum rule (status.md sections 3-5): each measure against the user's own past, dimensions, the overall state, its reason. */
object StatusRules {
    /** T: today for measures complete on waking, else yesterday. A past day gives that day's state. */
    fun evalDay(m: Measure, today: LocalDate): LocalDate = if (m.completeOnWake) today else today.minusDays(1)

    private fun median(v: List<Double>): Double {
        val s = v.sorted(); val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }

    /**
     * Section 3. Precedence: no data (a reason such as a missing permission, or no valid day in B ∪ C) → learning
     * (fewer than minBaselineDays in B) → missing data (fewer than minWindowDays in C) → computed.
     */
    fun evaluateMeasure(m: Measure, series: Map<LocalDate, Double>, today: LocalDate, cfg: StatusConfig, noData: String?): MeasureResult {
        val t = evalDay(m, today)
        val w = cfg.window(m.key)
        val cStart = t.minusDays(w - 1L)
        val bStart = cStart.minusDays(cfg.baselineDays.toLong())
        val c = series.filterKeys { it in cStart..t }.values.toList()
        val b = series.filterKeys { it >= bStart && it < cStart }.values.toList()
        fun out(state: MeasureState, reason: String? = null) = MeasureResult(m.key, state, null, null, null, null, t, reason)
        if (noData != null) return out(MeasureState.NO_DATA, noData)
        if (b.isEmpty() && c.isEmpty()) return out(MeasureState.NO_DATA, "no_records")
        if (b.size < cfg.minBaselineDays) return out(MeasureState.LEARNING)
        if (c.size < cfg.minWindow(m.key)) return out(MeasureState.MISSING_DATA)
        val r = c.average()
        val med = median(b)
        val spread = maxOf(1.4826 * median(b.map { abs(it - med) }), cfg.spreadFloor(m.key))
        val z = (r - med) / spread
        val s = when (m.direction) { Direction.UP -> z; Direction.DOWN -> -z; Direction.BOTH -> -abs(z) }.coerceIn(-cfg.zClip, cfg.zClip)
        return MeasureResult(m.key, MeasureState.COMPUTED, s, r, med, spread, t, null)
    }

    /**
     * Whether a screen time or notification day was collected enough to count: its coverage
     * reaches at least minCoverageHours; a shorter one is a missing day, not a low total.
     */
    fun fullDay(coveredMinutes: Double, cfg: StatusConfig): Boolean = coveredMinutes >= cfg.minCoverageHours * 60.0

    /** Section 4's steps. */
    fun level(s: Double, cfg: StatusConfig): Level = when {
        s <= -cfg.t2 -> Level.MARKED_LOW
        s <= -cfg.t1 -> Level.LOW
        s < cfg.t1 -> Level.USUAL
        s < cfg.t2 -> Level.GOOD
        else -> Level.MARKED_GOOD
    }

    /** |r − M| rounded in the measure's unit (section 5); 0 means "her zamanki gibi". */
    fun roundAmount(m: Measure, diff: Double, cfg: StatusConfig): Double {
        fun to(step: Int) = round(diff / step) * step
        return when (m.unit) {
            MeasureUnit.MINUTES -> to(cfg.roundMinutes)
            MeasureUnit.STEPS -> to(cfg.roundSteps)
            MeasureUnit.ML -> to(cfg.roundWaterMl)
            MeasureUnit.COUNT -> to(cfg.roundCount)
            MeasureUnit.PER_HOUR -> round(diff * 10) / 10
            MeasureUnit.NONE -> if (diff == 0.0) 0.0 else 1.0
        }
    }

    private data class Reason(val key: String, val measure: String?, val amount: Double?, val window: Int?, val arrow: String?)

    private fun reasonOf(results: List<MeasureResult>, cfg: StatusConfig): Reason {
        val speaker = results.filter { it.state == MeasureState.COMPUTED && cfg.weight(it.key) > 0 && abs(it.s!!) >= cfg.reasonThreshold }
            .maxByOrNull { abs(it.s!!) } ?: return Reason("usual", null, null, null, null)
        val m = Measures.get(speaker.key)
        val diff = speaker.r!! - speaker.m!!
        val amount = roundAmount(m, abs(diff), cfg)
        if (amount == 0.0) return Reason("usual", null, null, null, null)
        val up = diff > 0
        return Reason(m.key + if (up) "+" else "-", m.key, if (m.unit == MeasureUnit.NONE) null else amount, cfg.window(m.key), if (up) "yukarı" else "aşağı")
    }

    fun evaluate(series: Map<String, Map<LocalDate, Double>>, today: LocalDate, cfg: StatusConfig, noData: Map<String, String>): StatusResult {
        val measures = Measures.ALL.map { evaluateMeasure(it, series[it.key].orEmpty(), today, cfg, noData[it.key]) }
        val dims = Dimension.entries.map { dim ->
            val own = measures.filter { Measures.get(it.key).dimension == dim }
            val computed = own.filter { it.state == MeasureState.COMPUTED && cfg.weight(it.key) > 0 }
            if (computed.isEmpty()) {
                val learning = own.any { it.state == MeasureState.LEARNING }
                val why = own.firstNotNullOfOrNull { it.noDataReason }
                DimensionResult(dim, if (learning) Level.LEARNING else Level.NO_DATA, null, null,
                    if (learning) "learning" else "no_data:${why ?: "no_records"}", null, null, null)
            } else {
                val sD = computed.sumOf { it.s!! * cfg.weight(it.key) } / computed.sumOf { cfg.weight(it.key) }
                val bothOnly = computed.all { Measures.get(it.key).direction == Direction.BOTH }
                var lv = level(sD, cfg)
                if (bothOnly && (lv == Level.GOOD || lv == Level.MARKED_GOOD)) lv = Level.USUAL
                val r = reasonOf(computed, cfg)
                DimensionResult(dim, lv, sD, r.arrow, r.key, r.measure, r.amount, r.window)
            }
        }
        val done = dims.filter { it.s != null }
        if (done.size < cfg.minDimensions) return StatusResult(today, Level.LEARNING, null, "learning", null, null, null, dims, measures)
        val s = done.map { it.s!! }.average()
        val top = done.maxBy { abs(it.s!!) }
        return StatusResult(today, level(s, cfg), s, top.reasonKey, top.reasonMeasure, top.amount, top.window, dims, measures)
    }
}

/**
 * The sentences of the Durum screen and `get_status` (status.md section 5), from assets/status_texts.json: a template
 * per "<measure><+|->" with {pencere} and {miktar}, "usual", "learning" with {gun}, "no_data.<reason>". Rhythm sentences
 * carry no amount and give the window in words, so no digit appears in them.
 */
class StatusTexts(private val templates: Map<String, String>) {
    fun template(key: String): String = templates[key] ?: ""

    fun reason(key: String, amount: Double?, window: Int, cfg: StatusConfig): String {
        if (key == "usual") return template("usual")
        if (key == "learning") return template("learning").replace("{gun}", cfg.minBaselineDays.toString())
        if (key.startsWith("no_data:")) return template("no_data." + key.removePrefix("no_data:")).ifEmpty { template("no_data.no_records") }
        val m = Measures.get(key.dropLast(1))
        if (m.unit != MeasureUnit.NONE && (amount == null || StatusRules.roundAmount(m, amount, cfg) == 0.0)) return template("usual")
        val win = if (m.unit == MeasureUnit.NONE) words(window) else window.toString()
        val amt = if (m.unit == MeasureUnit.NONE) "" else say(m.unit, StatusRules.roundAmount(m, amount!!, cfg))
        return template(key).replace("{pencere}", win).replace("{miktar}", amt)
    }

    private fun say(unit: MeasureUnit, v: Double): String = when (unit) {
        MeasureUnit.MINUTES -> minutes(v.toInt())
        MeasureUnit.STEPS, MeasureUnit.ML, MeasureUnit.COUNT -> thousands(v.toLong())
        MeasureUnit.PER_HOUR -> Tr.number(v, 1)
        MeasureUnit.NONE -> ""
    }

    companion object {
        private val NUMBERS = listOf("sıfır", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz", "on", "on bir", "on iki", "on üç", "on dört")
        fun words(n: Int): String = NUMBERS.getOrElse(n) { n.toString() }
        fun thousands(n: Long): String = n.toString().reversed().chunked(3).joinToString(".").reversed()
        /** "yarım saat", "45 dakika", "1 saat", "1 saat 15 dakika". */
        fun minutes(m: Int): String = when {
            m == 30 -> "yarım saat"
            m < 60 -> "$m dakika"
            m % 60 == 0 -> "${m / 60} saat"
            else -> "${m / 60} saat ${m % 60} dakika"
        }

        fun parse(text: String): StatusTexts {
            val o = Json.parseToJsonElement(text) as JsonObject
            return StatusTexts(o.mapValues { (it.value as? JsonPrimitive)?.contentOrNull ?: "" })
        }
    }
}
