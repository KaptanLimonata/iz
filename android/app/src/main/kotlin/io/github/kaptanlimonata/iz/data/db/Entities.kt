package io.github.kaptanlimonata.iz.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.kaptanlimonata.iz.domain.Aggregation
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Default of every `addedBy` column (architecture/tracking.md section 7). */
const val ADDED_BY_USER = "user"
const val ADDED_BY_CLAUDE = "claude"
const val ADDED_BY_SYSTEM = "system"

/** `sessions.source` of a record read from Health Connect. */
const val SOURCE_HEALTH_CONNECT = "health_connect"

/** One statistic the user keeps ("Uyku", "Konum", "Kilo", ...). */
@Serializable
@Entity(tableName = "trackers")
data class Tracker(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TrackerType,
    /** ARGB colour used for this tracker's numbers and charts. */
    val color: Long,
    /** Key of a [io.github.kaptanlimonata.iz.domain.TrackerIcon]. */
    val icon: String,
    /** NUMBER: unit label ("kg", "adım"); empty for other types. */
    val unit: String = "",
    /** NUMBER: decimals shown. */
    val decimals: Int = 1,
    /** RATING: top of the scale (5 or 10). */
    val ratingMax: Int = 10,
    /** CHOICE: options, packed with [io.github.kaptanlimonata.iz.domain.LIST_SEPARATOR]. */
    val choices: String = "",
    /** CHOICE: whether more than one option may be picked per day. */
    val multiChoice: Boolean = false,
    /** NUMBER/DURATION: how to summarise a period. */
    val aggregation: Aggregation = Aggregation.SUM,
    /** NUMBER/DURATION: optional daily target (e.g. 8000 steps, 30 min). */
    val target: Double? = null,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Key of a built-in tracker ([io.github.kaptanlimonata.iz.domain.BuiltinKey]); null for trackers the user defined. */
    val builtinKey: String? = null,
)

/** One value per day for the generic tracker types. */
@Serializable
@Entity(
    tableName = "day_entries",
    indices = [Index(value = ["trackerId", "epochDay"], unique = true)],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class DayEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    /** LocalDate as epoch day. */
    val epochDay: Int,
    /** NUMBER: value; DURATION: minutes; BOOLEAN: 1/0; RATING: score. */
    val value: Double? = null,
    /** CHOICE: selected option(s), packed. */
    val text: String = "",
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Who entered the record: [ADDED_BY_USER], "claude" (bridge) or "system" (İz itself: imports, Health Connect). */
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
)

/**
 * One start/stop session of any session tracker (sleep, reading, meal, ...). Either side may be unknown:
 * [endAt] null and not [flagged] = still running; [flagged] = half session (one side was never entered).
 */
@Serializable
@Entity(
    tableName = "sessions",
    indices = [Index("trackerId"), Index("startAt"), Index("endAt"), Index(value = ["source", "externalId"], unique = true)],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    /** Naive local date-time in epoch minutes (see TimeUtil). Null = unknown start. */
    val startAt: Long? = null,
    /** Null = still running or unknown end. */
    val endAt: Long? = null,
    val flagged: Boolean = false,
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Where the session came from: [SOURCE_MANUAL] or "health_connect". */
    @ColumnInfo(defaultValue = SOURCE_MANUAL) val source: String = SOURCE_MANUAL,
    /** Record id in the external source; unique together with [source]. Null for manual sessions. */
    val externalId: String? = null,
    /** Meal: what was eaten. */
    @ColumnInfo(defaultValue = "") val text: String = "",
    /** Meal: estimated calories (kcal), entered by the user. */
    val value: Double? = null,
    /** Meal: photo path relative to the app's file area. */
    val photo: String? = null,
    /** Who entered the record: [ADDED_BY_USER], "claude" (bridge) or "system" (İz itself: imports, Health Connect). */
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
) {
    companion object {
        const val SOURCE_MANUAL = "manual"
    }
}

/** One mood measurement: a point on the valence × arousal grid, stored with its fixed-palette HSV colour. */
@Serializable
@Entity(
    tableName = "mood_entries",
    indices = [Index(value = ["trackerId", "epochDay"]), Index("at")],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class MoodEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val epochDay: Int,
    /** Records from v0.2: 0 = morning, 1 = evening. From database version 3 on: 10 + position in the day's rhythm. */
    val slot: Int,
    /** When the measurement was taken (naive local epoch minutes). */
    val at: Long,
    val valence: Float,
    val arousal: Float,
    val hue: Float,
    val sat: Float,
    val value: Float,
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Who entered the record: [ADDED_BY_USER], "claude" (bridge) or "system" (İz itself: imports, Health Connect). */
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
)

/** Where the user was on a day: an ordered list of places (more than one = a journey). */
@Serializable
@Entity(
    tableName = "location_days",
    indices = [Index(value = ["trackerId", "epochDay"], unique = true)],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class LocationDay(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val epochDay: Int,
    /** Packed ordered list of place names. */
    @SerialName("places") @ColumnInfo(name = "places") val placesPacked: String,
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Who entered the record: [ADDED_BY_USER], "claude" (bridge) or "system" (İz itself: imports, Health Connect). */
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
)

/** A value at one moment (water drunk, ...). */
@Serializable
@Entity(
    tableName = "instant_entries",
    indices = [Index(value = ["trackerId", "at"])],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class InstantEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    /** Naive local epoch minutes. */
    val at: Long,
    /** Water: millilitres; weight: kilograms. */
    val value: Double? = null,
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Who entered the record: [ADDED_BY_USER], "claude" (bridge) or "system" (İz itself: imports, Health Connect). */
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
)

/** A value the app collected by itself. Times are instants (UTC epoch ms) with the zone offset at that moment. */
@Serializable
@Entity(
    tableName = "passive_samples",
    indices = [Index(value = ["trackerId", "startUtc"])],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class PassiveSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val startUtc: Long,
    /** Equal to [startUtc] for a point sample. */
    val endUtc: Long,
    val zoneOffsetMin: Int,
    val value: Double? = null,
    /** "screen_on", "unlock", "notifications", "plugged", "motion", "light", "steps", "heart_rate", "place". */
    val kind: String,
    /** Record id in the source (Health Connect, imported file); the same record is written once. */
    val externalId: String? = null,
    /** "place" only. */
    val lat: Double? = null,
    val lng: Double? = null,
)

/** Where polling of one source stopped. */
@Serializable
@Entity(tableName = "source_cursors")
data class SourceCursor(
    @PrimaryKey val source: String,
    val lastReadUtc: Long? = null,
    /** Health Connect changes token. */
    val token: String? = null,
)

/** One food of a meal session (tracking.md section 1 "Yemek"): values as they were when it was saved. */
@Serializable
@Entity(
    tableName = "meal_items",
    indices = [Index("sessionId"), Index("userFoodId")],
    foreignKeys = [
        ForeignKey(entity = Session::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = UserFood::class, parentColumns = ["id"], childColumns = ["userFoodId"], onDelete = ForeignKey.SET_NULL),
    ],
)
data class MealItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** Order within the session. */
    val position: Int,
    /** Key of the ready catalog (foods.json); null for a food the user added. */
    val foodKey: String? = null,
    /** The user's catalog row in force when the item was saved. */
    val userFoodId: Long? = null,
    val name: String,
    val unit: String,
    val quantity: Double,
    /** Null when the food has no gram weight (entered with kcal per unit). */
    val grams: Double? = null,
    val kcal: Double,
    /** Null for a food entered with kcal per unit. */
    val kcalPer100g: Double? = null,
    @ColumnInfo(defaultValue = "0") val gramsEdited: Boolean = false,
    val catalogVersion: Int? = null,
    val note: String? = null,
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** The user's catalog row: a food the user added ([baseKey] null) or the user's edit of a ready food ([baseKey] its key). */
@Serializable
@Entity(tableName = "user_foods", indices = [Index(value = ["baseKey"], unique = true)])
data class UserFood(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val baseKey: String? = null,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    val name: String,
    val category: String,
    val kcalPer100g: Double? = null,
    /** Synonyms for search, comma separated. */
    @ColumnInfo(defaultValue = "") val aliases: String = "",
    /** Units as JSON: [{"unit","grams","kcalPerUnit","default"}]; read and range-checked by the catalog code. */
    val unitsJson: String,
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** "Benim bilgilerim": the single row (id 1) of birth date and height (tracking.md section 1 "Profil ve kilo"). */
@Serializable
@Entity(tableName = "profile")
data class Profile(
    @PrimaryKey val id: Long = ID,
    /** Epoch day. */
    val birthDate: Long? = null,
    val heightCm: Double? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val ID = 1L
    }
}

/** A stay in a district or a journey (tracking.md section 1 "Konum"); no coordinates are kept. */
@Serializable
@Entity(
    tableName = "place_stays",
    indices = [Index(value = ["trackerId", "startUtc"]), Index(value = ["source", "externalId"], unique = true)],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class PlaceStay(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val startUtc: Long,
    val endUtc: Long,
    val zoneOffsetMin: Int? = null,
    /** "stay" or "travel". */
    val kind: String,
    val provinceCode: String? = null,
    val province: String? = null,
    val districtCode: String? = null,
    val district: String? = null,
    /** Travel: district codes passed, comma separated. */
    val passedDistricts: String? = null,
    /** "timeline" or "manual". */
    val source: String,
    val externalId: String? = null,
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** A hand correction of a passive value; the source value is never changed. */
@Serializable
@Entity(
    tableName = "passive_overrides",
    indices = [Index(value = ["trackerId", "kind", "epochDay", "externalId"], unique = true)],
    foreignKeys = [ForeignKey(entity = Tracker::class, parentColumns = ["id"], childColumns = ["trackerId"], onDelete = ForeignKey.CASCADE)],
)
data class PassiveOverride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    /** "steps", "screen_on", "notifications", "heart_rate", "watch_sleep". */
    val kind: String,
    /** Daily totals: the day. */
    val epochDay: Int? = null,
    /** Heart rate sample or watch sleep record: the source record id. */
    val externalId: String? = null,
    val value: Double? = null,
    /** Watch sleep: naive local epoch minutes. */
    val startAt: Long? = null,
    val endAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    val note: String? = null,
    @ColumnInfo(defaultValue = ADDED_BY_USER) val addedBy: String = ADDED_BY_USER,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** A bridge request İz has handled; the same request id is never applied twice (claude-bridge.md section 2). */
@Serializable
@Entity(tableName = "bridge_log")
data class BridgeLog(
    @PrimaryKey val requestId: String,
    /** UTC epoch ms. */
    val appliedAt: Long,
    val tableName: String,
    val rowId: Long? = null,
    /** "applied", "conflict" or "rejected". */
    val result: String,
    /** Why a request was rejected or conflicted; returned with the result. */
    val message: String? = null,
)
