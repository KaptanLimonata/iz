package io.github.kaptanlimonata.iz.tracking

import android.content.Context
import android.util.Log
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.ExclusivityRules
import io.github.kaptanlimonata.iz.domain.MealConfig
import io.github.kaptanlimonata.iz.domain.RelationsConfig
import io.github.kaptanlimonata.iz.domain.RhythmConfig
import io.github.kaptanlimonata.iz.domain.SessionLimits
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.sync.SyncConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.time.LocalTime

/**
 * The decided numbers of architecture/tracking.md, read from assets/tracking.json. Every value has a
 * valid range; a missing, malformed or out-of-range value falls back to its default and is logged.
 */
data class TrackingConfig(
    val misTapMinutes: Int,
    /** Forgotten-session limit for trackers without an entry in [openLimitHoursByKey]. */
    val openLimitHoursDefault: Int,
    /** Forgotten-session limit per built-in tracker key (e.g. "sleep"). */
    val openLimitHoursByKey: Map<String, Int>,
    /** How often the running sleep service writes its heartbeat sample (minutes). */
    val sleepHeartbeatMinutes: Int = 15,
    /** Longest batching delay of the wake-up step detector (seconds; 0 delivers every step at once). */
    val stepReportLatencySeconds: Int = 60,
    /** Width of the wall-clock bucket night steps are counted in (seconds). */
    val stepBucketSeconds: Int = 60,
    /** Which sessions cannot run together (tracking.md section 2, "Dışlayıcılık kuralı"). */
    val exclusivity: ExclusivityRules = ExclusivityRules(emptySet(), setOf(BuiltinKey.SLEEP)),
    /** Meal entry numbers (tracking.md section 1, "Yemek"). */
    val meal: MealConfig = MealConfig(),
    /** Longest note the bridge accepts (characters); shared with the PC server (claude-bridge.md section 4). */
    val bridgeNoteMaxChars: Int = 500,
    /** Longest range of one `records` read (days). */
    val bridgeMaxRangeDays: Int = 92,
    /** Main sleep and recovery sleep thresholds (tracking.md section 1, "Uyku istatistikleri"). */
    val sleepRules: SleepRules = SleepRules.DEFAULT,
    /** The mood rhythm (tracking.md section 4, "Ritim kuralı"). */
    val rhythm: RhythmConfig = RhythmConfig(),
    /** Quick water amounts (ml, each 1-3000; tracking.md section 1, "İçilen su"). */
    val waterPresetsMl: List<Int> = listOf(200, 330, 500),
    /** The collection alarm's period (hours, 1-24; tracking.md section 5, "Toplama alarmı"). */
    val pollIntervalHours: Int = 6,
    /** How far back a first poll, or one after a long gap, reads usage events (hours, 1-96; the system keeps them a few days). */
    val usageLookbackHours: Int = 48,
    /** Longest sleep latency kept (minutes, 30-360; tracking.md section 1, "Uykuya dalma süresi"). */
    val maxLatencyMinutes: Int = 180,
    /** How far back the first Health Connect read goes (days, 1-30; Health Connect's own limit before the first grant is assumed to be 30). */
    val healthHistoryDays: Int = 30,
    /** Douglas-Peucker tolerance of districts.bin (meters, 10-500; the generator tools/districts reads the same value). */
    val simplifyMeters: Int = 50,
    /** A point outside every district takes the nearest one within this distance, else it is abroad (meters, 0-5000). */
    val maxSnapMeters: Int = 1500,
    /** Two stays in one district with a gap shorter than this merge (hours, 0-24; 0 merges nothing). */
    val stayMergeHours: Int = 6,
    /** The relations' numbers (tracking.md section 8; tracking.json `relations`). */
    val relations: RelationsConfig = RelationsConfig(),
    /** The tailnet sync's numbers (claude-bridge.md section 7; tracking.json `bridge`). */
    val sync: SyncConfig = SyncConfig(),
) {
    /** The session limits of a tracker with the given built-in key (null for user-defined trackers). */
    fun sessionLimits(builtinKey: String?): SessionLimits =
        SessionLimits(misTapMinutes, builtinKey?.let { openLimitHoursByKey[it] } ?: openLimitHoursDefault)

    /** Reads the sections of one parsed file; every fallback is reported to [log]. */
    private class Reader(private val root: JsonObject, private val log: (String) -> Unit) {
        fun section(key: String): JsonObject = root[key] as? JsonObject ?: JsonObject(emptyMap())

        /** The value at [path] if it is an integer inside [range]; otherwise [default] (logged unless absent). */
        fun intOrDefault(obj: JsonObject, key: String, path: String, range: IntRange, default: Int?): Int? {
            val e = obj[key] ?: return default
            val v = (e as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            if (v == null || v !in range) { log("$path = $e is not an integer in $range; using default $default"); return default }
            return v
        }

        fun int(obj: JsonObject, key: String, path: String, range: IntRange, default: Int): Int =
            intOrDefault(obj, key, path, range, default)!!

        /** `sessions.alone` (X) and `sessions.exclusive` (E, key pairs); an unknown key or a malformed pair is ignored and logged. */
        fun exclusivity(sessions: JsonObject): ExclusivityRules {
            val default = DEFAULT.exclusivity
            val aloneJson = sessions["alone"]
            val alone = if (aloneJson == null) default.alone else (aloneJson as? JsonArray)?.mapNotNull { e ->
                val k = (e as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (k == null || !knownKey(k)) { log("sessions.alone: $e is not a session key; ignored"); null } else k
            }?.toSet() ?: run { log("sessions.alone is not a list; using default"); default.alone }
            val pairs = (sessions["exclusive"] as? JsonArray)?.mapNotNull { p ->
                val keys = (p as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { x -> x.isString }?.content }
                when {
                    keys == null || keys.size != 2 || keys.any { it == null } -> { log("sessions.exclusive: $p is not a pair of keys; ignored"); null }
                    keys.any { !knownKey(it!!) } -> { log("sessions.exclusive: $p names an unknown key; ignored"); null }
                    else -> keys.map { it!! }.toSet().takeIf { it.size == 2 }
                }
            }?.toSet() ?: default.pairs
            return ExclusivityRules(pairs, alone)
        }

        fun meal(): MealConfig {
            val m = section("meal")
            val d = MealConfig()
            return MealConfig(
                defaultMinutes = int(m, "defaultMinutes", "meal.defaultMinutes", MEAL_MINUTES_RANGE, d.defaultMinutes),
                searchResults = int(m, "searchResults", "meal.searchResults", SEARCH_RESULTS_RANGE, d.searchResults),
                favoriteWindowDays = int(m, "favoriteWindowDays", "meal.favoriteWindowDays", FAVORITE_WINDOW_RANGE, d.favoriteWindowDays),
                favoriteHalfLifeDays = int(m, "favoriteHalfLifeDays", "meal.favoriteHalfLifeDays", HALF_LIFE_RANGE, d.favoriteHalfLifeDays),
                favoriteCount = int(m, "favoriteCount", "meal.favoriteCount", FAVORITE_COUNT_RANGE, d.favoriteCount),
            )
        }

        /** The sync's numbers live in the `bridge` section. */
        fun sync(br: JsonObject): SyncConfig {
            val sd = SyncConfig()
            return SyncConfig(
                syncDays = int(br, "syncDays", "bridge.syncDays", SyncConfig.DAYS_RANGE, sd.syncDays),
                syncDebounceSeconds = int(br, "syncDebounceSeconds", "bridge.syncDebounceSeconds", SyncConfig.DEBOUNCE_RANGE, sd.syncDebounceSeconds),
                foregroundSyncSeconds = int(br, "foregroundSyncSeconds", "bridge.foregroundSyncSeconds", SyncConfig.FOREGROUND_RANGE, sd.foregroundSyncSeconds),
                syncIntervalMinutes = int(br, "syncIntervalMinutes", "bridge.syncIntervalMinutes", SyncConfig.INTERVAL_RANGE, sd.syncIntervalMinutes),
                syncRetryMinutes = int(br, "syncRetryMinutes", "bridge.syncRetryMinutes", SyncConfig.RETRY_RANGE, sd.syncRetryMinutes),
                syncMaxRounds = int(br, "syncMaxRounds", "bridge.syncMaxRounds", SyncConfig.ROUNDS_RANGE, sd.syncMaxRounds),
                syncMaxBytes = int(br, "syncMaxBytes", "bridge.syncMaxBytes", SyncConfig.BYTES_RANGE, sd.syncMaxBytes),
                syncConnectTimeoutSeconds = int(br, "syncConnectTimeoutSeconds", "bridge.syncConnectTimeoutSeconds", SyncConfig.CONNECT_RANGE, sd.syncConnectTimeoutSeconds),
                syncReadTimeoutSeconds = int(br, "syncReadTimeoutSeconds", "bridge.syncReadTimeoutSeconds", SyncConfig.READ_RANGE, sd.syncReadTimeoutSeconds),
                syncStaleHours = int(br, "syncStaleHours", "bridge.syncStaleHours", SyncConfig.STALE_RANGE, sd.syncStaleHours),
                duetRequestHours = int(br, "duetRequestHours", "bridge.duetRequestHours", SyncConfig.REQUEST_RANGE, sd.duetRequestHours),
            )
        }

        fun sleepRules(): SleepRules {
            val sl = section("sleep")
            val d = DEFAULT.sleepRules
            return SleepRules(
                mainSleepMinutes = int(sl, "mainSleepMinutes", "sleep.mainSleepMinutes", SleepRules.MAIN_RANGE, d.mainSleepMinutes),
                recoveryGapHours = int(sl, "recoveryGapHours", "sleep.recoveryGapHours", SleepRules.RECOVERY_RANGE, d.recoveryGapHours),
                mergeGapMinutes = int(sl, "mergeGapMinutes", "sleep.mergeGapMinutes", SleepRules.MERGE_RANGE, d.mergeGapMinutes),
            )
        }

        fun rhythm(): RhythmConfig {
            val md = section("mood")
            val r = RhythmConfig()
            val fallbackJson = md["fallbackWakeTime"]
            val fallback = if (fallbackJson == null) r.fallbackWakeTime else
                (fallbackJson as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                    ?.takeIf { it >= RhythmConfig.FALLBACK_EARLIEST && it <= RhythmConfig.FALLBACK_LATEST }
                    ?: run { log("mood.fallbackWakeTime = $fallbackJson is not a time in 05:00..12:00; using default ${r.fallbackWakeTime}"); r.fallbackWakeTime }
            return RhythmConfig(
                count = int(md, "count", "mood.count", RhythmConfig.COUNT_RANGE, r.count),
                intervalMinutes = int(md, "intervalMinutes", "mood.intervalMinutes", RhythmConfig.INTERVAL_RANGE, r.intervalMinutes),
                firstOffsetMinutes = int(md, "firstOffsetMinutes", "mood.firstOffsetMinutes", RhythmConfig.OFFSET_RANGE, r.firstOffsetMinutes),
                skipIfRecentMinutes = int(md, "skipIfRecentMinutes", "mood.skipIfRecentMinutes", RhythmConfig.SKIP_RANGE, r.skipIfRecentMinutes),
                wakeWindowHours = int(md, "wakeWindowHours", "mood.wakeWindowHours", RhythmConfig.WINDOW_RANGE, r.wakeWindowHours),
                fallbackWakeTime = fallback,
            )
        }

        fun waterPresets(): List<Int> {
            val presetsJson = section("water")["presetsMl"]
            return if (presetsJson == null) DEFAULT.waterPresetsMl else
                (presetsJson as? JsonArray)?.map { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull }
                    ?.takeIf { l -> l.isNotEmpty() && l.size <= MAX_WATER_PRESETS && l.all { it != null && it in WATER_ML_RANGE } }?.map { it!! }
                    ?: run { log("water.presetsMl = $presetsJson is not 1-6 amounts in $WATER_ML_RANGE; using default ${DEFAULT.waterPresetsMl}"); DEFAULT.waterPresetsMl }
        }

        fun relations(): RelationsConfig {
            val rel = section("relations")
            val rd = RelationsConfig()
            val minGroup = int(rel, "minGroupNights", "relations.minGroupNights", RelationsConfig.MIN_GROUP_RANGE, rd.minGroupNights)
            val looked = int(rel, "screenLookedMinutes", "relations.screenLookedMinutes", RelationsConfig.LOOKED_RANGE, rd.screenLookedMinutes)
            val groupsJson = rel["sleepGroupsHours"]
            val groups = if (groupsJson == null) rd.sleepGroupsHours else {
                val v = (groupsJson as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.content?.toIntOrNull() }
                val range = RelationsConfig.GROUP_HOURS_RANGE
                if (v != null && v.size == 2 && v[0] in range && v[1] in range && v[0] < v[1]) v[0] to v[1]
                else { log("relations.sleepGroupsHours = $groupsJson must be two rising whole hours in $range; using ${rd.sleepGroupsHours.toList()}"); rd.sleepGroupsHours }
            }
            return RelationsConfig(minGroup, groups, looked)
        }
    }

    companion object {
        const val ASSET = "tracking.json"
        val MIS_TAP_RANGE = 0..5
        val OPEN_LIMIT_RANGE = 1..48
        /** Doze lets an app's idle alarm fire at most once per nine minutes (passive-sources.md O5). */
        val HEARTBEAT_RANGE = 9..60
        /** Up to 300 s, the longest batching a phone vendor's own step client was seen to use (passive-sources.md O8). */
        val STEP_LATENCY_RANGE = 0..300
        val STEP_BUCKET_RANGE = 10..600

        val LATENCY_RANGE = 30..360
        val HISTORY_RANGE = 1..30
        val POLL_RANGE = 1..24
        val LOOKBACK_RANGE = 1..96
        val WATER_ML_RANGE = 1..3000
        private const val MAX_WATER_PRESETS = 6
        val NOTE_MAX_RANGE = 50..5000
        val RANGE_DAYS_RANGE = 1..366
        val MEAL_MINUTES_RANGE = 1..180
        val SEARCH_RESULTS_RANGE = 5..100
        val FAVORITE_WINDOW_RANGE = 7..365
        val HALF_LIFE_RANGE = 1..90
        val FAVORITE_COUNT_RANGE = 0..50
        val SIMPLIFY_RANGE = 10..500
        val SNAP_RANGE = 0..5000
        val STAY_MERGE_RANGE = 0..24

        /** Keys a session rule may name: the built-in session trackers, or "tracker:<id>" for one the user defined. */
        val SESSION_KEYS = setOf(BuiltinKey.SLEEP, BuiltinKey.READING, BuiltinKey.MEAL, BuiltinKey.SPORT, BuiltinKey.WORK, BuiltinKey.SHOWER, BuiltinKey.CHORES)
        private val USER_KEY = Regex("tracker:[0-9]+")
        private fun knownKey(k: String) = k in SESSION_KEYS || USER_KEY.matches(k)

        /** Defaults of tracking.md section 2 ("örnek" values). */
        val DEFAULT = TrackingConfig(misTapMinutes = 0, openLimitHoursDefault = 6, openLimitHoursByKey = mapOf("sleep" to 20))

        /** Parses the file's text; [text] null means the file is missing. Problems go to [log]. */
        fun parse(text: String?, log: (String) -> Unit): TrackingConfig {
            if (text == null) { log("$ASSET missing; using defaults"); return DEFAULT }
            val root = try {
                Json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("top level is not an object")
            } catch (e: Exception) {
                log("$ASSET unreadable (${e.message}); using defaults"); return DEFAULT
            }
            val r = Reader(root, log)
            val sessions = r.section("sessions")
            val misTap = r.int(sessions, "misTapMinutes", "sessions.misTapMinutes", MIS_TAP_RANGE, DEFAULT.misTapMinutes)
            val limits = sessions["openLimitHours"] as? JsonObject ?: JsonObject(emptyMap())
            val openDefault = r.int(limits, "default", "sessions.openLimitHours.default", OPEN_LIMIT_RANGE, DEFAULT.openLimitHoursDefault)
            val byKey = HashMap(DEFAULT.openLimitHoursByKey)
            for (key in limits.keys - "default") {
                r.intOrDefault(limits, key, "sessions.openLimitHours.$key", OPEN_LIMIT_RANGE, DEFAULT.openLimitHoursByKey[key])?.let { byKey[key] = it }
            }
            val service = r.section("sleepService")
            val heartbeat = r.int(service, "heartbeatMinutes", "sleepService.heartbeatMinutes", HEARTBEAT_RANGE, DEFAULT.sleepHeartbeatMinutes)
            val latency = r.int(service, "stepReportLatencySeconds", "sleepService.stepReportLatencySeconds", STEP_LATENCY_RANGE, DEFAULT.stepReportLatencySeconds)
            val bucket = r.int(service, "stepBucketSeconds", "sleepService.stepBucketSeconds", STEP_BUCKET_RANGE, DEFAULT.stepBucketSeconds)
            val exclusivity = r.exclusivity(sessions)
            val meal = r.meal()
            val br = r.section("bridge")
            val noteMax = r.int(br, "noteMaxChars", "bridge.noteMaxChars", NOTE_MAX_RANGE, DEFAULT.bridgeNoteMaxChars)
            val rangeDays = r.int(br, "maxRangeDays", "bridge.maxRangeDays", RANGE_DAYS_RANGE, DEFAULT.bridgeMaxRangeDays)
            val sync = r.sync(br)
            val sleepRules = r.sleepRules()
            val rhythm = r.rhythm()
            val presets = r.waterPresets()
            val col = r.section("collection")
            val pollHours = r.int(col, "pollIntervalHours", "collection.pollIntervalHours", POLL_RANGE, DEFAULT.pollIntervalHours)
            val lookback = r.int(col, "usageLookbackHours", "collection.usageLookbackHours", LOOKBACK_RANGE, DEFAULT.usageLookbackHours)
            val hc = r.section("health")
            val maxLatency = r.int(hc, "maxLatencyMinutes", "health.maxLatencyMinutes", LATENCY_RANGE, DEFAULT.maxLatencyMinutes)
            val history = r.int(hc, "historyDays", "health.historyDays", HISTORY_RANGE, DEFAULT.healthHistoryDays)
            val loc = r.section("location")
            val simplify = r.int(loc, "simplifyMeters", "location.simplifyMeters", SIMPLIFY_RANGE, DEFAULT.simplifyMeters)
            val snap = r.int(loc, "maxSnapMeters", "location.maxSnapMeters", SNAP_RANGE, DEFAULT.maxSnapMeters)
            val merge = r.int(loc, "stayMergeHours", "location.stayMergeHours", STAY_MERGE_RANGE, DEFAULT.stayMergeHours)
            return TrackingConfig(
                misTapMinutes = misTap, openLimitHoursDefault = openDefault, openLimitHoursByKey = byKey,
                sleepHeartbeatMinutes = heartbeat, stepReportLatencySeconds = latency, stepBucketSeconds = bucket,
                exclusivity = exclusivity, meal = meal, bridgeNoteMaxChars = noteMax, bridgeMaxRangeDays = rangeDays,
                sleepRules = sleepRules, rhythm = rhythm, waterPresetsMl = presets, pollIntervalHours = pollHours,
                usageLookbackHours = lookback, maxLatencyMinutes = maxLatency, healthHistoryDays = history,
                simplifyMeters = simplify, maxSnapMeters = snap, stayMergeHours = merge, relations = r.relations(), sync = sync,
            )
        }

        /** Reads assets/tracking.json once; problems are written to the log under tag "TrackingConfig". */
        fun load(context: Context): TrackingConfig {
            val text = runCatching { context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull()
            return parse(text) { Log.w("TrackingConfig", it) }
        }
    }
}
