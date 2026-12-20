package io.github.kaptanlimonata.iz

import android.database.Cursor
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.MIGRATION_2_3
import io.github.kaptanlimonata.iz.data.db.MIGRATION_3_4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A database written by v0.2 (schema version 2, built from schemas/.../2.json) is migrated to version 3, and one
 * written by v0.3 (schema 3) to version 4. Every table's row count and sample rows are compared before and after
 * (architecture/tracking.md section 7).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), IzDatabase::class.java)

    /** v0.2 data: every tracker type, sleep with complete, half (bed only, wake only) and running sessions. */
    private fun SupportSQLiteDatabase.fillVersion2() {
        val trackers = listOf(
            "1, 'Uyku', 'SLEEP'", "2, 'Konum', 'LOCATION'", "3, 'Ruh hali', 'MOOD'", "4, 'Kilo', 'NUMBER'",
            "5, 'Okuma', 'DURATION'", "6, 'Spor', 'BOOLEAN'", "7, 'Enerji', 'RATING'", "8, 'Kahvaltı', 'CHOICE'",
            "9, 'Şekerleme', 'SLEEP'",
        )
        for (t in trackers) {
            execSQL(
                "INSERT INTO trackers (id, name, type, color, icon, unit, decimals, ratingMax, choices, multiChoice, aggregation, target, sortOrder, archived, createdAt) " +
                    "VALUES ($t, 4288585374, 'tag', 'kg', 1, 10, 'yumurta' || char(31) || 'peynir', 0, 'SUM', NULL, 0, 0, 1765000000000)"
            )
        }
        // sleep: complete, bed-only half session, wake-only half session, a running session
        execSQL("INSERT INTO sleep_sessions (id, trackerId, bedAt, wakeAt, flagged, note, updatedAt) VALUES (11, 1, 29420000, 29420480, 0, 'iyi', 1765000000001)")
        execSQL("INSERT INTO sleep_sessions (id, trackerId, bedAt, wakeAt, flagged, note, updatedAt) VALUES (12, 1, 29421400, NULL, 1, '', 1765000000002)")
        execSQL("INSERT INTO sleep_sessions (id, trackerId, bedAt, wakeAt, flagged, note, updatedAt) VALUES (13, 1, NULL, 29423000, 1, '', 1765000000003)")
        execSQL("INSERT INTO sleep_sessions (id, trackerId, bedAt, wakeAt, flagged, note, updatedAt) VALUES (14, 1, 29424000, NULL, 0, 'sürüyor', 1765000000004)")
        execSQL("INSERT INTO sleep_sessions (id, trackerId, bedAt, wakeAt, flagged, note, updatedAt) VALUES (15, 9, 29424100, 29424160, 0, '', 1765000000005)")
        // mood: morning and evening of one day
        execSQL("INSERT INTO mood_entries (id, trackerId, epochDay, slot, at, valence, arousal, hue, sat, value, note, updatedAt) VALUES (21, 3, 20439, 0, 29432000, 0.25, -0.5, 120.5, 0.4, 0.8, 'sabah', 1765000000006)")
        execSQL("INSERT INTO mood_entries (id, trackerId, epochDay, slot, at, valence, arousal, hue, sat, value, note, updatedAt) VALUES (22, 3, 20439, 1, 29432700, -0.75, 0.5, 10.0, 0.9, 0.6, '', 1765000000007)")
        // location: a journey day and a single place
        execSQL("INSERT INTO location_days (id, trackerId, epochDay, places, note, updatedAt) VALUES (31, 2, 20438, 'İzmir' || char(31) || 'Kayseri', 'yol', 1765000000008)")
        execSQL("INSERT INTO location_days (id, trackerId, epochDay, places, note, updatedAt) VALUES (32, 2, 20439, 'Kayseri', '', 1765000000009)")
        // one value per generic type
        execSQL("INSERT INTO day_entries (id, trackerId, epochDay, value, text, note, updatedAt) VALUES (41, 4, 20439, 68.6, '', 'sabah', 1765000000010)")
        execSQL("INSERT INTO day_entries (id, trackerId, epochDay, value, text, note, updatedAt) VALUES (42, 5, 20439, 45.0, '', '', 1765000000011)")
        execSQL("INSERT INTO day_entries (id, trackerId, epochDay, value, text, note, updatedAt) VALUES (43, 6, 20439, 1.0, '', '', 1765000000012)")
        execSQL("INSERT INTO day_entries (id, trackerId, epochDay, value, text, note, updatedAt) VALUES (44, 7, 20439, 8.0, '', '', 1765000000013)")
        execSQL("INSERT INTO day_entries (id, trackerId, epochDay, value, text, note, updatedAt) VALUES (45, 8, 20439, NULL, 'yumurta', '', 1765000000014)")
    }

    private fun SupportSQLiteDatabase.count(table: String): Int = query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    private fun SupportSQLiteDatabase.rows(sql: String): List<List<String?>> = query(sql).use { c ->
        val out = ArrayList<List<String?>>()
        while (c.moveToNext()) out += (0 until c.columnCount).map { i -> if (c.getType(i) == Cursor.FIELD_TYPE_NULL) null else c.getString(i) }
        out
    }

    private fun SupportSQLiteDatabase.tables(): Set<String> =
        rows("SELECT name FROM sqlite_master WHERE type = 'table'").map { it[0]!! }.toSet()

    private fun SupportSQLiteDatabase.indices(table: String): Set<String> =
        rows("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = '$table' AND name NOT LIKE 'sqlite_%'").map { it[0]!! }.toSet()

    @Test
    fun migrate2To3KeepsEveryRecord() {
        val before: Map<String, Any>
        helper.createDatabase(dbName, 2).use { db ->
            db.fillVersion2()
            before = mapOf(
                "trackers" to db.count("trackers"), "sleep_sessions" to db.count("sleep_sessions"),
                "mood_entries" to db.count("mood_entries"), "location_days" to db.count("location_days"), "day_entries" to db.count("day_entries"),
                "trackerRows" to db.rows("SELECT id, name, type, color, icon, unit, decimals, ratingMax, choices, multiChoice, aggregation, target, sortOrder, archived, createdAt FROM trackers ORDER BY id"),
                "sleepRows" to db.rows("SELECT id, trackerId, bedAt, wakeAt, flagged, note, updatedAt FROM sleep_sessions ORDER BY id"),
                "moodRows" to db.rows("SELECT * FROM mood_entries ORDER BY id"),
                "locationRows" to db.rows("SELECT * FROM location_days ORDER BY id"),
                "dayRows" to db.rows("SELECT * FROM day_entries ORDER BY id"),
            )
        }

        // validateDroppedTables = true: the result must equal schema 3 exactly (tables, columns, indices, foreign keys)
        helper.runMigrationsAndValidate(dbName, 3, true, MIGRATION_2_3).use { db ->
            assertEquals(before["trackers"], db.count("trackers"))
            assertEquals(before["sleep_sessions"], db.count("sessions"))
            assertEquals(before["mood_entries"], db.count("mood_entries"))
            assertEquals(before["location_days"], db.count("location_days"))
            assertEquals(before["day_entries"], db.count("day_entries"))
            assertEquals(0, db.count("instant_entries"))
            assertEquals(0, db.count("passive_samples"))
            assertEquals(0, db.count("source_cursors"))

            // all v0.2 columns unchanged; builtinKey only on the first sleep, location and mood tracker
            assertEquals(before["trackerRows"], db.rows("SELECT id, name, type, color, icon, unit, decimals, ratingMax, choices, multiChoice, aggregation, target, sortOrder, archived, createdAt FROM trackers ORDER BY id"))
            assertEquals(
                listOf(listOf("1", "sleep"), listOf("2", "location"), listOf("3", "mood")),
                db.rows("SELECT id, builtinKey FROM trackers WHERE builtinKey IS NOT NULL ORDER BY id"),
            )
            assertNull(db.rows("SELECT builtinKey FROM trackers WHERE id = 9")[0][0])

            // sleep rows moved with the same id, times, flag, note and update time; source manual, meal columns empty
            assertEquals(before["sleepRows"], db.rows("SELECT id, trackerId, startAt, endAt, flagged, note, updatedAt FROM sessions ORDER BY id"))
            assertEquals(
                List(5) { listOf("manual", null, "", null, null) },
                db.rows("SELECT source, externalId, text, value, photo FROM sessions ORDER BY id"),
            )
            assertFalse("sleep_sessions dropped", "sleep_sessions" in db.tables())

            assertEquals(before["moodRows"], db.rows("SELECT * FROM mood_entries ORDER BY id"))
            assertEquals(before["locationRows"], db.rows("SELECT * FROM location_days ORDER BY id"))
            assertEquals(before["dayRows"], db.rows("SELECT * FROM day_entries ORDER BY id"))

            assertEquals(setOf("index_mood_entries_trackerId_epochDay", "index_mood_entries_at"), db.indices("mood_entries"))
            assertEquals(setOf("index_sessions_trackerId", "index_sessions_startAt", "index_sessions_endAt", "index_sessions_source_externalId"), db.indices("sessions"))
            // new sessions continue after the highest migrated id
            db.execSQL("INSERT INTO sessions (trackerId, startAt, endAt, flagged, note, updatedAt) VALUES (1, 1, 2, 0, '', 0)")
            assertEquals("16", db.rows("SELECT MAX(id) FROM sessions")[0][0])
            db.execSQL("DELETE FROM sessions WHERE id = 16")
        }

        // the app's own database class opens the migrated file and reads it through the DAOs
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(ctx, IzDatabase::class.java, dbName).addMigrations(MIGRATION_2_3, MIGRATION_3_4).build()
        try {
            runBlocking {
                val sleeps = room.sessionDao().getAll(1)
                assertEquals(listOf(11L, 12L, 13L, 14L), sleeps.map { it.id })
                assertEquals(29420000L, sleeps[0].startAt); assertEquals(29420480L, sleeps[0].endAt); assertEquals("iyi", sleeps[0].note)
                assertTrue(sleeps[1].flagged); assertNull(sleeps[1].endAt)
                assertNull(sleeps[2].startAt); assertEquals(29423000L, sleeps[2].endAt)
                assertFalse(sleeps[3].flagged); assertNull(sleeps[3].endAt)
                assertEquals("sleep", room.trackerDao().get(1)!!.builtinKey)
                val moods = room.moodDao().getAll(3)
                assertEquals(listOf(0, 1), moods.map { it.slot })
                assertEquals(0.25f, moods[0].valence); assertEquals(-0.5f, moods[0].arousal)
                assertEquals("İzmir\u001FKayseri", room.locationDao().get(2, 20438)!!.placesPacked)
                assertEquals(68.6, room.dayEntryDao().get(4, 20439)!!.value!!, 0.0)
                assertEquals("yumurta", room.dayEntryDao().get(8, 20439)!!.text)
            }
        } finally {
            room.close()
        }
    }

    /** v0.3 data in schema 3: manual and Health Connect sessions, night samples, water, moods of both kinds, cursors. */
    private fun SupportSQLiteDatabase.fillVersion3() {
        val trackers = listOf(
            "1, 'Uyku', 'SLEEP', 'sleep'", "2, 'Konum', 'LOCATION', 'location'", "3, 'Ruh hali', 'MOOD', 'mood'",
            "4, 'Kilo', 'NUMBER', NULL", "5, 'Su', 'INSTANT', NULL",
        )
        for (t in trackers) {
            execSQL(
                "INSERT INTO trackers (id, name, type, builtinKey, color, icon, unit, decimals, ratingMax, choices, multiChoice, aggregation, target, sortOrder, archived, createdAt) " +
                    "VALUES ($t, 4288585374, 'tag', '', 1, 10, '', 0, 'SUM', NULL, 0, 0, 1765000000000)"
            )
        }
        execSQL("INSERT INTO sessions (id, trackerId, startAt, endAt, flagged, note, updatedAt, source, externalId, text, value, photo) VALUES (11, 1, 29420000, 29420480, 0, 'iyi', 1765000000001, 'manual', NULL, '', NULL, NULL)")
        execSQL("INSERT INTO sessions (id, trackerId, startAt, endAt, flagged, note, updatedAt, source, externalId, text, value, photo) VALUES (12, 1, NULL, 29423000, 1, '', 1765000000002, 'manual', NULL, '', NULL, NULL)")
        execSQL("INSERT INTO sessions (id, trackerId, startAt, endAt, flagged, note, updatedAt, source, externalId, text, value, photo) VALUES (13, 1, 29424000, 29424400, 0, '', 1765000000003, 'health_connect', 'hc-1', '', NULL, NULL)")
        execSQL("INSERT INTO mood_entries (id, trackerId, epochDay, slot, at, valence, arousal, hue, sat, value, note, updatedAt) VALUES (21, 3, 20439, 0, 29432000, 0.25, -0.5, 120.5, 0.4, 0.8, 'sabah', 1765000000006)")
        execSQL("INSERT INTO mood_entries (id, trackerId, epochDay, slot, at, valence, arousal, hue, sat, value, note, updatedAt) VALUES (22, 3, 20440, 11, 29433700, -0.75, 0.5, 10.0, 0.9, 0.6, '', 1765000000007)")
        execSQL("INSERT INTO location_days (id, trackerId, epochDay, places, note, updatedAt) VALUES (31, 2, 20438, 'İzmir' || char(31) || 'Kayseri', 'yol', 1765000000008)")
        execSQL("INSERT INTO day_entries (id, trackerId, epochDay, value, text, note, updatedAt) VALUES (41, 4, 20439, 68.6, '', 'sabah', 1765000000010)")
        execSQL("INSERT INTO instant_entries (id, trackerId, at, value, note, updatedAt) VALUES (51, 5, 29432100, 330.0, 'su', 1765000000011)")
        execSQL("INSERT INTO passive_samples (id, trackerId, startUtc, endUtc, zoneOffsetMin, value, kind, externalId, lat, lng) VALUES (61, 1, 1765000000000, 1765000000000, 180, 1.0, 'motion', NULL, NULL, NULL)")
        execSQL("INSERT INTO passive_samples (id, trackerId, startUtc, endUtc, zoneOffsetMin, value, kind, externalId, lat, lng) VALUES (62, 1, 1765000060000, 1765000090000, 180, 12.0, 'night_steps', NULL, NULL, NULL)")
        execSQL("INSERT INTO passive_samples (id, trackerId, startUtc, endUtc, zoneOffsetMin, value, kind, externalId, lat, lng) VALUES (63, 1, 1764990000000, 1764990000000, 180, 7.0, 'motion_sources', NULL, NULL, NULL)")
        execSQL("INSERT INTO source_cursors (source, lastReadUtc, token) VALUES ('usage', 1765000000000, NULL)")
    }

    @Test
    fun migrate3To4KeepsEveryRecordAndAddsAddedBy() {
        val name = "migration-3-4.db"
        val tables = listOf("trackers", "sessions", "mood_entries", "location_days", "day_entries", "instant_entries", "passive_samples", "source_cursors")
        val before = HashMap<String, List<List<String?>>>()
        helper.createDatabase(name, 3).use { db ->
            db.fillVersion3()
            for (t in tables) before[t] = db.rows("SELECT * FROM $t ORDER BY 1")
        }

        helper.runMigrationsAndValidate(name, 4, true, MIGRATION_3_4).use { db ->
            val withAddedBy = setOf("sessions", "mood_entries", "location_days", "day_entries", "instant_entries")
            for (t in tables) {
                // every v0.3 column unchanged (addedBy is the last column of the five tables that get it)
                val cols = if (t in withAddedBy) db.rows("SELECT * FROM $t ORDER BY 1").map { it.dropLast(1) } else db.rows("SELECT * FROM $t ORDER BY 1")
                assertEquals(t, before[t], cols)
            }
            for (t in withAddedBy - "sessions") assertEquals(t, setOf("user"), db.rows("SELECT DISTINCT addedBy FROM $t").map { it[0] }.toSet())
            // Health Connect sessions were entered by İz itself
            assertEquals(listOf(listOf("11", "user"), listOf("12", "user"), listOf("13", "system")), db.rows("SELECT id, addedBy FROM sessions ORDER BY id"))
            for (t in listOf("meal_items", "user_foods", "profile", "place_stays", "passive_overrides", "bridge_log")) assertEquals(t, 0, db.count(t))
            // a row inserted without addedBy gets the default
            db.execSQL("INSERT INTO instant_entries (trackerId, at, value, note, updatedAt) VALUES (5, 1, 200.0, '', 0)")
            assertEquals("user", db.rows("SELECT addedBy FROM instant_entries WHERE at = 1")[0][0])
        }

        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(ctx, IzDatabase::class.java, name).addMigrations(MIGRATION_2_3, MIGRATION_3_4).build()
        try {
            runBlocking {
                val sleeps = room.sessionDao().getAll(1)
                assertEquals(listOf("user", "user", "system"), sleeps.sortedBy { it.id }.map { it.addedBy })
                assertEquals(3, room.passiveDao().getAll(1).size)
                assertEquals(listOf(200.0, 330.0), room.instantDao().getAll(5).map { it.value })
            }
        } finally {
            room.close()
        }
    }
}
