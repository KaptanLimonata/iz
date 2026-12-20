package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.data.db.PassiveOverride
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.db.PlaceStay
import io.github.kaptanlimonata.iz.data.db.Profile
import io.github.kaptanlimonata.iz.data.db.Session
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.db.UserFood
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Backups of every version restore into the version 4 database (architecture/tracking.md section 7): version 1
 * (v0.2) and 2 (v0.3, a file the v0.3.1 code wrote) get addedBy "user" ("system" for Health Connect sessions);
 * version 3 is the flat dump with ids and round-trips every table, links included.
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private lateinit var db: IzDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private fun asset(name: String) =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test fun version1BackupRestoresIntoVersion4(): Unit = runBlocking {
        val file = Backup.parse(asset("backup_v1.json"))
        assertEquals(1, file.version)
        Backup.restore(db, file)

        val trackers = db.trackerDao().getAll()
        assertEquals(listOf("Uyku", "Konum", "Ruh hali", "Kilo", "Kahvaltı", "Şekerleme"), trackers.map { it.name })
        // the first sleep, location and mood tracker get their built-in key, as in the 2 → 3 migration
        assertEquals(listOf("sleep", "location", "mood", null, null, null), trackers.map { it.builtinKey })

        val sleep = db.sessionDao().getAll(trackers[0].id)
        assertEquals(3, sleep.size)
        assertEquals(listOf(29420000L, 29421400L, null), sleep.map { it.startAt }.sortedWith(nullsLast()))
        val complete = sleep.single { it.startAt == 29420000L }
        assertEquals(29420480L, complete.endAt); assertEquals("iyi", complete.note); assertFalse(complete.flagged)
        assertEquals(Session.SOURCE_MANUAL, complete.source)
        assertTrue(sleep.single { it.startAt == 29421400L }.let { it.flagged && it.endAt == null })
        assertTrue(sleep.single { it.startAt == null }.let { it.flagged && it.endAt == 29423000L })
        assertEquals(1, db.sessionDao().count(trackers[5].id))

        val loc = db.locationDao().getAll(trackers[1].id)
        assertEquals(listOf(20438, 20439), loc.map { it.epochDay })
        assertEquals("İzmir\u001FKayseri", loc[0].placesPacked); assertEquals("yol", loc[0].note)

        val moods = db.moodDao().getAll(trackers[2].id)
        assertEquals(listOf(0, 1), moods.map { it.slot })
        assertEquals(listOf(29432000L, 29432700L), moods.map { it.at })
        assertEquals(0.25f, moods[0].valence); assertEquals(-0.5f, moods[0].arousal); assertEquals("sabah", moods[0].note)

        assertEquals(68.6, db.dayEntryDao().get(trackers[3].id, 20439)!!.value!!, 0.0)
        assertEquals("kg", trackers[3].unit); assertEquals(70.0, trackers[3].target!!, 0.0)
        assertEquals("yumurta\u001Fpeynir", db.dayEntryDao().get(trackers[4].id, 20439)!!.text)
        assertEquals("yumurta\u001Fpeynir", trackers[4].choices); assertTrue(trackers[4].multiChoice)

        // every record of a version 1 file was entered by the user; the new parts stay empty
        assertEquals(setOf("user"), (sleep.map { it.addedBy } + moods.map { it.addedBy } + loc.map { it.addedBy }).toSet())
        assertNull(db.profileDao().get())
        assertTrue(db.userFoodDao().getAll().isEmpty())
    }

    @Test fun version2BackupRestoresIntoVersion4(): Unit = runBlocking {
        val file = Backup.parse(asset("backup_v2.json"))
        assertEquals(2, file.version)
        Backup.restore(db, file)

        val trackers = db.trackerDao().getAll()
        assertEquals(listOf("Uyku", "Konum", "Ruh hali", "Kilo", "Kahvaltı", "Şekerleme", "Su"), trackers.map { it.name })
        val sleep = db.sessionDao().getAll(trackers[0].id)
        assertEquals(4, sleep.size)
        val hc = sleep.single { it.source == "health_connect" }
        assertEquals("hc-1", hc.externalId); assertEquals("system", hc.addedBy)
        assertEquals(setOf("user"), sleep.filter { it.source == Session.SOURCE_MANUAL }.map { it.addedBy }.toSet())
        assertEquals(listOf("motion_sources", "motion", "night_steps"), db.passiveDao().getAll(trackers[0].id).map { it.kind })
        assertEquals(12.0, db.passiveDao().getAll(trackers[0].id).single { it.kind == "night_steps" }.value!!, 0.0)
        val water = db.instantDao().getAll(trackers[6].id).single()
        assertEquals(330.0, water.value!!, 0.0); assertEquals("user", water.addedBy)
        assertEquals(TrackerType.INSTANT, trackers[6].type)
    }

    /** A database with every table of schema 4 filled, links between them, and records added by Claude. */
    private suspend fun fillVersion4(): Map<String, Long> {
        Backup.restore(db, Backup.parse(asset("backup_v1.json")))
        val sleepId = db.trackerDao().getAll()[0].id
        val meal = db.trackerDao().insert(Tracker(name = "Yemek", type = TrackerType.SESSION, color = 1, icon = "coffee", builtinKey = "meal"))
        val steps = db.trackerDao().insert(Tracker(name = "Adım", type = TrackerType.PASSIVE, color = 2, icon = "steps", builtinKey = "steps"))
        val place = db.trackerDao().getAll()[1].id
        db.sessionDao().insert(Session(trackerId = sleepId, startAt = 5, endAt = 9, source = "health_connect", externalId = "hc-1", addedBy = "system", updatedAt = 11))
        val lunch = db.sessionDao().insert(Session(trackerId = meal, startAt = 29430000, endAt = 29430020, note = "öğle", addedBy = "claude", updatedAt = 12))
        val dinner = db.sessionDao().insert(Session(trackerId = meal, startAt = 29430500, endAt = 29430520, updatedAt = 13))
        val myPasta = db.userFoodDao().insert(UserFood(baseKey = "makarna", name = "Makarna", category = "pilav_makarna", kcalPer100g = 160.0, aliases = "kuskus", unitsJson = """[{"unit":"tabak","grams":200.0,"default":true}]""", updatedAt = 14))
        val soup = db.userFoodDao().insert(UserFood(name = "Annemin çorbası", category = "corbalar", unitsJson = """[{"unit":"kase","kcalPerUnit":180.0,"default":true}]""", addedBy = "claude", updatedAt = 15))
        db.mealItemDao().insertAll(
            listOf(
                MealItem(sessionId = lunch, position = 0, foodKey = "makarna", userFoodId = myPasta, name = "Makarna", unit = "tabak", quantity = 3.0, grams = 600.0, kcal = 960.0, kcalPer100g = 160.0, catalogVersion = 1, updatedAt = 16),
                MealItem(sessionId = lunch, position = 1, userFoodId = soup, name = "Annemin çorbası", unit = "kase", quantity = 1.0, kcal = 180.0, addedBy = "claude", updatedAt = 17),
                MealItem(sessionId = dinner, position = 0, foodKey = "ayran", name = "Ayran", unit = "su_bardagi", quantity = 1.0, grams = 200.0, kcal = 70.0, kcalPer100g = 35.0, gramsEdited = true, catalogVersion = 1, updatedAt = 18),
            )
        )
        db.profileDao().put(Profile(birthDate = 9000, heightCm = 176.5, updatedAt = 19))
        db.placeStayDao().insertAll(listOf(PlaceStay(trackerId = place, startUtc = 1, endUtc = 2, zoneOffsetMin = 180, kind = "stay", provinceCode = "38", province = "Kayseri", districtCode = "3808", district = "Melikgazi", source = "manual", updatedAt = 20)))
        db.passiveOverrideDao().put(PassiveOverride(trackerId = steps, kind = "steps", epochDay = 20439, value = 6000.0, addedBy = "claude", updatedAt = 21))
        db.passiveDao().insertAll(listOf(PassiveSample(trackerId = sleepId, startUtc = 1000, endUtc = 2000, zoneOffsetMin = 180, value = 3.0, kind = "night_steps")))
        db.instantDao().insertAll(listOf(InstantEntry(trackerId = steps, at = 100, value = 330.0, note = "su", addedBy = "claude", updatedAt = 22)))
        return mapOf("meal" to meal, "lunch" to lunch)
    }

    /** Every table's rows with ids replaced by what they point to, so two databases with other ids compare equal. */
    private suspend fun snapshot(): List<Any?> {
        val trackers = db.trackerDao().getAll()
        val name = trackers.associate { it.id to it.name }
        val foods = db.userFoodDao().getAll()
        val foodName = foods.associate { it.id to it.name }
        val sessions = trackers.flatMap { db.sessionDao().getAll(it.id) }
        val sessionKey = sessions.associate { it.id to (name[it.trackerId] to it.startAt) }
        return listOf(
            trackers.map { it.copy(id = 0) },
            sessions.map { it.copy(id = 0, trackerId = 0) to name[it.trackerId] }.toSet(),
            db.mealItemDao().getAll().map { it.copy(id = 0, sessionId = 0, userFoodId = null) to (sessionKey[it.sessionId] to foodName[it.userFoodId]) }.toSet(),
            foods.map { it.copy(id = 0) }.toSet(),
            db.profileDao().get(),
            trackers.map { t ->
                listOf(
                    db.instantDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                    db.passiveDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                    db.moodDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                    db.locationDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                    db.dayEntryDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                    db.placeStayDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                    db.passiveOverrideDao().getAll(t.id).map { it.copy(id = 0, trackerId = 0) },
                )
            },
        )
    }

    @Test fun version3RoundTripsEveryTableAndLink(): Unit = runBlocking {
        val ids = fillVersion4()
        val text = Backup.export(db)

        // the flat dump: ids, updatedAt and addedBy on every row, one list per table, no per-tracker parts
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(3, root["version"]!!.jsonPrimitive.content.toInt())
        val tables = root["tables"]!!.jsonObject
        assertEquals(
            setOf("sessions", "mood_entries", "instant_entries", "day_entries", "location_days", "passive_samples", "meal_items", "user_foods", "profile", "place_stays", "passive_overrides"),
            tables.keys,
        )
        val lunchRow = tables["sessions"]!!.jsonArray.map { it.jsonObject }.single { it["id"]!!.jsonPrimitive.content.toLong() == ids["lunch"] }
        assertEquals("claude", lunchRow["addedBy"]!!.jsonPrimitive.content)
        assertEquals("12", lunchRow["updatedAt"]!!.jsonPrimitive.content)
        assertEquals(ids["meal"].toString(), lunchRow["trackerId"]!!.jsonPrimitive.content)
        assertTrue(root["trackers"]!!.jsonArray.all { (it as JsonObject)["id"] != null && it["sessions"] == null })
        assertFalse("bridge_log is not backed up", "bridge_log" in tables.keys)

        val before = snapshot()
        // make the ids differ from the backup's: restore into a database that already has other rows
        db.trackerDao().insert(Tracker(name = "geçici", type = TrackerType.NUMBER, color = 0, icon = "tag"))
        db.userFoodDao().insert(UserFood(name = "geçici", category = "x", unitsJson = "[]"))
        val file = Backup.parse(text)
        assertEquals(3, file.version)
        Backup.restore(db, file)
        assertEquals(before, snapshot())
        // meal items point at the restored sessions and the user's foods, not at the old ids
        val lunch = db.sessionDao().getAll(db.trackerDao().getAll().single { it.builtinKey == "meal" }.id).single { it.note == "öğle" }
        val items = db.mealItemDao().forSession(lunch.id)
        assertEquals(listOf("Makarna", "Annemin çorbası"), items.map { it.name })
        assertEquals(listOf("Makarna", "Annemin çorbası"), items.map { db.userFoodDao().get(it.userFoodId!!)!!.name })
    }
}
