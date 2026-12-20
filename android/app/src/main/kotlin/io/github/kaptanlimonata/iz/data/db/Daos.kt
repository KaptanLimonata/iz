package io.github.kaptanlimonata.iz.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackerDao {
    @Query("SELECT * FROM trackers WHERE archived = 0 ORDER BY sortOrder, id")
    fun observeActive(): Flow<List<Tracker>>

    @Query("SELECT * FROM trackers ORDER BY sortOrder, id")
    suspend fun getAll(): List<Tracker>

    @Query("SELECT * FROM trackers WHERE id = :id")
    fun observe(id: Long): Flow<Tracker?>

    @Query("SELECT * FROM trackers WHERE id = :id")
    suspend fun get(id: Long): Tracker?

    @Query("SELECT COUNT(*) FROM trackers")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(sortOrder), 0) + 1 FROM trackers")
    suspend fun nextSortOrder(): Int

    @Insert
    suspend fun insert(t: Tracker): Long

    @Update
    suspend fun update(t: Tracker)

    @Query("UPDATE trackers SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Int)

    @Delete
    suspend fun delete(t: Tracker)
}

@Dao
interface DayEntryDao {
    @Query("SELECT * FROM day_entries WHERE trackerId = :trackerId ORDER BY epochDay DESC")
    fun observeAll(trackerId: Long): Flow<List<DayEntry>>

    @Query("SELECT * FROM day_entries WHERE trackerId = :trackerId ORDER BY epochDay")
    suspend fun getAll(trackerId: Long): List<DayEntry>

    @Query("SELECT * FROM day_entries WHERE trackerId = :trackerId AND epochDay = :epochDay")
    suspend fun get(trackerId: Long, epochDay: Int): DayEntry?

    @Query("SELECT * FROM day_entries WHERE id = :id")
    suspend fun byId(id: Long): DayEntry?

    @Query("SELECT * FROM day_entries WHERE trackerId = :trackerId AND epochDay BETWEEN :from AND :to ORDER BY epochDay")
    fun observeRange(trackerId: Long, from: Int, to: Int): Flow<List<DayEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: DayEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<DayEntry>)

    @Query("DELETE FROM day_entries WHERE trackerId = :trackerId AND epochDay = :epochDay")
    suspend fun delete(trackerId: Long, epochDay: Int)

    @Query("DELETE FROM day_entries WHERE trackerId = :trackerId")
    suspend fun deleteAll(trackerId: Long)
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions WHERE trackerId = :trackerId ORDER BY COALESCE(startAt, endAt) DESC")
    fun observeAll(trackerId: Long): Flow<List<Session>>

    @Query("SELECT * FROM sessions WHERE trackerId = :trackerId ORDER BY COALESCE(startAt, endAt)")
    suspend fun getAll(trackerId: Long): List<Session>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun get(id: Long): Session?

    @Query("SELECT * FROM sessions WHERE trackerId = :trackerId ORDER BY COALESCE(startAt, endAt) DESC LIMIT 1")
    suspend fun latest(trackerId: Long): Session?

    /** The latest end among the sessions of all trackers of [type] (sleep: the last wake-up). */
    @Query("SELECT MAX(endAt) FROM sessions WHERE trackerId IN (SELECT id FROM trackers WHERE type = :type)")
    suspend fun latestEnd(type: String): Long?

    @Query("SELECT COUNT(*) FROM sessions WHERE trackerId = :trackerId")
    suspend fun count(trackerId: Long): Int

    @Query("SELECT * FROM sessions WHERE source = :source AND externalId = :externalId")
    suspend fun byExternal(source: String, externalId: String): Session?

    @Query("DELETE FROM sessions WHERE source = :source AND externalId = :externalId")
    suspend fun deleteExternal(source: String, externalId: String)

    @Query("DELETE FROM sessions WHERE trackerId = :trackerId AND startAt >= :fromMin AND startAt < :toMin")
    suspend fun deleteRange(trackerId: Long, fromMin: Long, toMin: Long)

    @Insert
    suspend fun insert(s: Session): Long

    @Insert
    suspend fun insertAll(sessions: List<Session>)

    @Update
    suspend fun update(s: Session)

    @Delete
    suspend fun delete(s: Session)

    @Query("DELETE FROM sessions WHERE trackerId = :trackerId")
    suspend fun deleteAll(trackerId: Long)
}

@Dao
interface InstantDao {
    @Query("SELECT * FROM instant_entries WHERE trackerId = :trackerId ORDER BY at")
    suspend fun getAll(trackerId: Long): List<InstantEntry>

    @Query("SELECT * FROM instant_entries WHERE trackerId = :trackerId ORDER BY at")
    fun observeAll(trackerId: Long): Flow<List<InstantEntry>>

    @Insert
    suspend fun insert(e: InstantEntry): Long

    @Query("SELECT * FROM instant_entries WHERE id = :id")
    suspend fun get(id: Long): InstantEntry?

    @Update
    suspend fun update(e: InstantEntry)

    @Delete
    suspend fun delete(e: InstantEntry)

    @Insert
    suspend fun insertAll(entries: List<InstantEntry>)

    @Query("DELETE FROM instant_entries WHERE trackerId = :trackerId")
    suspend fun deleteAll(trackerId: Long)
}

@Dao
interface PassiveDao {
    @Query("SELECT * FROM passive_samples WHERE trackerId = :trackerId ORDER BY startUtc")
    suspend fun getAll(trackerId: Long): List<PassiveSample>

    @Insert
    suspend fun insert(sample: PassiveSample): Long

    @Insert
    suspend fun insertAll(samples: List<PassiveSample>)

    @Query("DELETE FROM passive_samples WHERE trackerId = :trackerId")
    suspend fun deleteAll(trackerId: Long)

    @Query("SELECT * FROM passive_samples WHERE trackerId = :trackerId AND kind = :kind ORDER BY startUtc DESC, id DESC LIMIT 1")
    suspend fun latest(trackerId: Long, kind: String): PassiveSample?

    @Query("SELECT * FROM passive_samples WHERE trackerId = :trackerId AND kind = :kind AND startUtc = :startUtc LIMIT 1")
    suspend fun at(trackerId: Long, kind: String, startUtc: Long): PassiveSample?

    @Query("DELETE FROM passive_samples WHERE trackerId = :trackerId AND kind IN (:kinds) AND startUtc >= :fromUtc AND startUtc < :toUtc")
    suspend fun deleteRange(trackerId: Long, kinds: List<String>, fromUtc: Long, toUtc: Long)

    @Update
    suspend fun update(sample: PassiveSample)

    /**
     * The rows of one Health Connect record: its steps row (`<device>:<id>`), an earlier version's heart samples
     * (`<id>@<time>`), its sleep stages (`<id>`). Rows of a field whose built-in key is in [retired] stay (tracking.md
     * section 1, "Kaldırılan hazır alan": no path deletes them).
     */
    @Query("DELETE FROM passive_samples WHERE (externalId = :id OR externalId LIKE '%:' || :id OR externalId LIKE :id || '@%') AND trackerId NOT IN (SELECT id FROM trackers WHERE builtinKey IN (:retired))")
    suspend fun deleteRecord(id: String, retired: List<String>)

    @Query("SELECT * FROM passive_samples WHERE kind = :kind AND externalId = :externalId ORDER BY startUtc")
    suspend fun byExternal(kind: String, externalId: String): List<PassiveSample>
}

/** Where polling of each source stopped (`source_cursors`). */
@Dao
interface CursorDao {
    @Query("SELECT * FROM source_cursors WHERE source = :source")
    suspend fun get(source: String): SourceCursor?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(c: SourceCursor)

    @Query("DELETE FROM source_cursors")
    suspend fun deleteAll()
}

@Dao
interface MoodDao {
    @Query("SELECT * FROM mood_entries WHERE trackerId = :trackerId ORDER BY epochDay DESC, slot DESC")
    fun observeAll(trackerId: Long): Flow<List<MoodEntry>>

    @Query("SELECT * FROM mood_entries WHERE trackerId = :trackerId ORDER BY epochDay, slot")
    suspend fun getAll(trackerId: Long): List<MoodEntry>

    @Query("SELECT * FROM mood_entries WHERE trackerId = :trackerId AND epochDay = :epochDay AND slot = :slot")
    suspend fun get(trackerId: Long, epochDay: Int, slot: Int): MoodEntry?

    @Query("SELECT COUNT(*) FROM mood_entries WHERE trackerId = :trackerId")
    suspend fun count(trackerId: Long): Int

    @Query("SELECT * FROM mood_entries WHERE id = :id")
    suspend fun byId(id: Long): MoodEntry?

    @Delete
    suspend fun deleteRow(e: MoodEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: MoodEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<MoodEntry>)

    @Query("DELETE FROM mood_entries WHERE trackerId = :trackerId AND epochDay = :epochDay AND slot = :slot")
    suspend fun delete(trackerId: Long, epochDay: Int, slot: Int)

    @Query("DELETE FROM mood_entries WHERE trackerId = :trackerId")
    suspend fun deleteAll(trackerId: Long)
}

@Dao
interface LocationDao {
    @Query("SELECT * FROM location_days WHERE trackerId = :trackerId ORDER BY epochDay DESC")
    fun observeAll(trackerId: Long): Flow<List<LocationDay>>

    @Query("SELECT * FROM location_days WHERE trackerId = :trackerId ORDER BY epochDay")
    suspend fun getAll(trackerId: Long): List<LocationDay>

    @Query("SELECT * FROM location_days WHERE trackerId = :trackerId AND epochDay = :epochDay")
    suspend fun get(trackerId: Long, epochDay: Int): LocationDay?

    @Query("SELECT * FROM location_days WHERE id = :id")
    suspend fun byId(id: Long): LocationDay?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(d: LocationDay): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(days: List<LocationDay>)

    @Query("DELETE FROM location_days WHERE trackerId = :trackerId AND epochDay = :epochDay")
    suspend fun delete(trackerId: Long, epochDay: Int)

    @Query("DELETE FROM location_days WHERE trackerId = :trackerId")
    suspend fun deleteAll(trackerId: Long)

    @Transaction
    suspend fun replaceAll(trackerId: Long, days: List<LocationDay>) {
        deleteAll(trackerId)
        upsertAll(days)
    }
}

@Dao
interface MealItemDao {
    @Query("SELECT * FROM meal_items WHERE sessionId = :sessionId ORDER BY position")
    suspend fun forSession(sessionId: Long): List<MealItem>

    @Query("SELECT * FROM meal_items WHERE sessionId = :sessionId ORDER BY position")
    fun observeForSession(sessionId: Long): Flow<List<MealItem>>

    @Query("SELECT * FROM meal_items ORDER BY id")
    suspend fun getAll(): List<MealItem>

    @Query("SELECT * FROM meal_items WHERE id = :id")
    suspend fun get(id: Long): MealItem?

    /** Items with the start of their session (naive local epoch minutes), for favourites and the last-quantity default. */
    @Query("SELECT m.*, s.startAt AS sessionStart FROM meal_items m JOIN sessions s ON s.id = m.sessionId WHERE s.startAt IS NOT NULL AND s.startAt >= :fromMinute")
    suspend fun withStartSince(fromMinute: Long): List<MealItemAt>

    @Query("SELECT m.*, s.startAt AS sessionStart FROM meal_items m JOIN sessions s ON s.id = m.sessionId WHERE s.startAt IS NOT NULL AND ((:foodKey IS NOT NULL AND m.foodKey = :foodKey) OR (:userFoodId IS NOT NULL AND m.userFoodId = :userFoodId)) ORDER BY s.startAt DESC, m.position DESC LIMIT 1")
    suspend fun latestOf(foodKey: String?, userFoodId: Long?): MealItemAt?

    @Insert
    suspend fun insert(item: MealItem): Long

    @Insert
    suspend fun insertAll(items: List<MealItem>)

    @Update
    suspend fun update(item: MealItem)

    @Delete
    suspend fun delete(item: MealItem)
}

/** A meal item and the start of its session. */
data class MealItemAt(
    @androidx.room.Embedded val item: MealItem,
    val sessionStart: Long,
)

@Dao
interface UserFoodDao {
    @Query("SELECT * FROM user_foods ORDER BY id")
    suspend fun getAll(): List<UserFood>

    @Query("SELECT * FROM user_foods WHERE id = :id")
    suspend fun get(id: Long): UserFood?

    @Query("SELECT * FROM user_foods WHERE baseKey = :baseKey")
    suspend fun forBase(baseKey: String): UserFood?

    @Query("DELETE FROM user_foods")
    suspend fun deleteAll()

    @Insert
    suspend fun insert(f: UserFood): Long

    @Update
    suspend fun update(f: UserFood)

    @Delete
    suspend fun delete(f: UserFood)
}

/** The single profile row; every write goes to id 1 (tracking.md section 1 "Profil ve kilo"). */
@Dao
abstract class ProfileDao {
    @Query("SELECT * FROM profile WHERE id = 1")
    abstract suspend fun get(): Profile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun replace(p: Profile)

    @Query("DELETE FROM profile WHERE id <> 1")
    protected abstract suspend fun deleteOthers()

    @Query("DELETE FROM profile")
    abstract suspend fun deleteAll()

    @Transaction
    open suspend fun put(p: Profile) {
        replace(p.copy(id = Profile.ID))
        deleteOthers()
    }
}

@Dao
interface PlaceStayDao {
    @Query("SELECT * FROM place_stays WHERE trackerId = :trackerId ORDER BY startUtc")
    suspend fun getAll(trackerId: Long): List<PlaceStay>

    @Insert
    suspend fun insertAll(stays: List<PlaceStay>)

    @Insert
    suspend fun insert(stay: PlaceStay): Long

    @Query("SELECT * FROM place_stays WHERE id = :id")
    suspend fun get(id: Long): PlaceStay?

    @Delete
    suspend fun delete(stay: PlaceStay)

    @Query("SELECT * FROM place_stays WHERE trackerId = :trackerId ORDER BY startUtc")
    fun observeAll(trackerId: Long): Flow<List<PlaceStay>>

    /** The Timeline rows a new import replaces: those of its source that overlap its span. The user's own stays stay. */
    @Query("DELETE FROM place_stays WHERE trackerId = :trackerId AND source = 'timeline' AND endUtc > :fromUtc AND startUtc < :toUtc")
    suspend fun deleteTimelineOverlapping(trackerId: Long, fromUtc: Long, toUtc: Long)
}

/**
 * Hand corrections of passive values. SQLite treats NULLs as distinct, so the unique index
 * (trackerId, kind, epochDay, externalId) does not stop two corrections of one daily total (externalId NULL)
 * or of one sample (epochDay NULL); [put] replaces the correction of the same target instead.
 */
@Dao
abstract class PassiveOverrideDao {
    @Query("SELECT * FROM passive_overrides WHERE trackerId = :trackerId ORDER BY id")
    abstract suspend fun getAll(trackerId: Long): List<PassiveOverride>

    @Query("SELECT * FROM passive_overrides WHERE trackerId = :trackerId AND kind = :kind AND epochDay IS :epochDay AND externalId IS :externalId")
    abstract suspend fun forTarget(trackerId: Long, kind: String, epochDay: Int?, externalId: String?): PassiveOverride?

    @Insert
    protected abstract suspend fun insert(o: PassiveOverride): Long

    @Query("SELECT * FROM passive_overrides WHERE id = :id")
    abstract suspend fun byId(id: Long): PassiveOverride?

    @Update
    abstract suspend fun update(o: PassiveOverride)

    @Insert
    abstract suspend fun insertAll(list: List<PassiveOverride>)

    @Delete
    abstract suspend fun delete(o: PassiveOverride)

    /** Writes the correction of a target, replacing an earlier one; returns its id. */
    @Transaction
    open suspend fun put(o: PassiveOverride): Long {
        val old = forTarget(o.trackerId, o.kind, o.epochDay, o.externalId)
        return if (old == null) insert(o.copy(id = 0)) else { update(o.copy(id = old.id)); old.id }
    }
}

@Dao
interface BridgeLogDao {
    @Query("SELECT * FROM bridge_log WHERE requestId = :requestId")
    suspend fun get(requestId: String): BridgeLog?

    @Insert
    suspend fun insert(entry: BridgeLog)
}
