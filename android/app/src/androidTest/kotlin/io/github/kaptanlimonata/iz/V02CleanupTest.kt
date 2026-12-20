package io.github.kaptanlimonata.iz

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.db.DayEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.LocationDay
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.MoodPoint
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.util.UUID

/**
 * The provider's half of the v0.2 cleanup (architecture/tracking.md section 1 "v0.2 temizliği", claude-bridge.md B5):
 * a read-only list and counts, a delete that runs only when the counts of step 1 still hold and a backup digest
 * comes with it (one transaction, bridge_log), and the return of fields with their records.
 */
@RunWith(AndroidJUnit4::class)
class V02CleanupTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private lateinit var api: BridgeApi
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val sha = "a".repeat(64)
    private var coffee = 0L; private var sport = 0L; private var oldPlace = 0L; private var place = 0L

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty(); repo.ensureBuiltins()
        // v0.2 as it is on the phone: generic fields with daily values, manual place days, sleep and mood
        coffee = db.trackerDao().insert(Tracker(name = "Kahve", type = TrackerType.NUMBER, color = 1, icon = "cup"))
        sport = db.trackerDao().insert(Tracker(name = "Spor yaptım", type = TrackerType.BOOLEAN, color = 2, icon = "run"))
        oldPlace = db.trackerDao().insert(Tracker(name = "Eski konum", type = TrackerType.LOCATION, color = 3, icon = "pin"))
        place = repo.allTrackers().single { it.builtinKey == "location" }.id
        for (d in 0 until 3) db.dayEntryDao().upsert(DayEntry(trackerId = coffee, epochDay = 20400 + d, value = 2.0 + d))
        for (d in 0 until 2) db.dayEntryDao().upsert(DayEntry(trackerId = sport, epochDay = 20400 + d, value = 1.0))
        for (d in 0 until 2) db.locationDao().upsert(LocationDay(trackerId = place, epochDay = 20400 + d, placesPacked = "A"))
        db.locationDao().upsert(LocationDay(trackerId = oldPlace, epochDay = 20400, placesPacked = "B"))
        val sleep = repo.allTrackers().single { it.builtinKey == "sleep" }.id
        repo.addSleep(sleep, LocalDateTime.of(2026, 1, 1, 23, 0), LocalDateTime.of(2026, 1, 2, 7, 0))
        repo.addSleep(sleep, LocalDateTime.of(2026, 1, 2, 23, 0), LocalDateTime.of(2026, 1, 3, 7, 0))
        val mood = repo.allTrackers().single { it.builtinKey == "mood" }.id
        repo.addMood(mood, MoodPoint(0.2f, 0.1f), LocalDateTime.of(2026, 1, 2, 10, 0), "")
        repo.addMood(mood, MoodPoint(-0.2f, 0.3f), LocalDateTime.of(2026, 1, 3, 10, 0), "")
        api = BridgeApi(db, repo)
    }

    @After fun close() = db.close()

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private suspend fun list() = json(api.read(Uri.parse("content://x/cleanup")))
    private suspend fun delete(ids: List<Long>, counts: JsonObject, digest: String = sha): JsonObject {
        val id = UUID.randomUUID().toString()
        api.write("cleanup", buildJsonObject {
            put("requestId", id); put("trackerIds", JsonArray(ids.map { JsonPrimitive(it) })); put("backupSha256", digest); put("counts", counts)
        }.toString())
        return json(api.read(Uri.parse("content://x/result?request=$id")))
    }
    private suspend fun ids(l: JsonObject) = l["candidates"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.long }

    @Test fun theListShowsTheV02SetWithCountsAndRecordsAndChangesNothing(): Unit = runBlocking {
        val l = list()
        val c = l["candidates"]!!.jsonArray.map { it.jsonObject }.associateBy { it["name"]!!.jsonPrimitive.content }
        assertEquals(setOf("Kahve", "Spor yaptım", "Eski konum", "Konum"), c.keys)
        assertEquals(3, c["Kahve"]!!["records"]!!.jsonPrimitive.int)
        assertEquals("the ready place field stays; only its days go", false, c["Konum"]!!["removesField"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(true, c["Eski konum"]!!["removesField"]!!.jsonPrimitive.content.toBoolean())
        val counts = l["counts"]!!.jsonObject
        assertEquals(5, counts["day_entries"]!!.jsonPrimitive.int); assertEquals(3, counts["location_days"]!!.jsonPrimitive.int)
        assertEquals(5, l["records"]!!.jsonObject["day_entries"]!!.jsonArray.size)
        val kept = l["protected"]!!.jsonObject
        assertEquals(2, kept["sessions"]!!.jsonPrimitive.int); assertEquals(2, kept["mood_entries"]!!.jsonPrimitive.int)
        assertEquals(5, db.dayEntryDao().getAll(coffee).size + db.dayEntryDao().getAll(sport).size)
    }

    @Test fun theDeleteRemovesTheSetInOneTransactionAndKeepsTheRest(): Unit = runBlocking {
        val l = list()
        val before = l["protected"]!!.jsonObject
        val r = delete(ids(l), l["counts"]!!.jsonObject)
        assertEquals(r.toString(), "applied", r["result"]!!.jsonPrimitive.content)
        assertNull(db.trackerDao().get(coffee)); assertNull(db.trackerDao().get(sport)); assertNull(db.trackerDao().get(oldPlace))
        assertNotNull("the ready place field stays", db.trackerDao().get(place))
        assertEquals(0, db.locationDao().getAll(place).size)
        val after = list()
        assertEquals(before, after["protected"]!!.jsonObject)
        assertTrue(after["candidates"]!!.jsonArray.map { it.jsonObject["records"]!!.jsonPrimitive.int }.all { it == 0 })
        assertTrue(r["message"]!!.jsonPrimitive.content.contains(sha))
    }

    @Test fun aRecordAddedAfterTheListIsRefusedAndNothingIsDeleted(): Unit = runBlocking {
        val l = list()
        db.dayEntryDao().upsert(DayEntry(trackerId = coffee, epochDay = 20410, value = 1.0))
        val r = delete(ids(l), l["counts"]!!.jsonObject)
        assertEquals("rejected", r["result"]!!.jsonPrimitive.content)
        assertEquals(4, db.dayEntryDao().getAll(coffee).size)
        assertEquals(2, db.locationDao().getAll(place).size)
    }

    @Test fun aFieldOutsideTheSetOrABadDigestIsRefused(): Unit = runBlocking {
        val l = list()
        val sleep = repo.allTrackers().single { it.builtinKey == "sleep" }.id
        assertEquals("rejected", delete(ids(l) + sleep, l["counts"]!!.jsonObject)["result"]!!.jsonPrimitive.content)
        assertEquals("rejected", delete(ids(l), l["counts"]!!.jsonObject, digest = "nope")["result"]!!.jsonPrimitive.content)
        assertEquals("rejected", delete(emptyList(), l["counts"]!!.jsonObject)["result"]!!.jsonPrimitive.content)
        assertNotNull(db.trackerDao().get(coffee)); assertEquals(2, repo.getSleeps(sleep).size)
    }

    @Test fun aPartOfTheSetCanBeLeftOut(): Unit = runBlocking {
        val l = list()
        assertEquals("applied", delete(listOf(coffee), l["counts"]!!.jsonObject)["result"]!!.jsonPrimitive.content)
        assertNull(db.trackerDao().get(coffee)); assertNotNull(db.trackerDao().get(sport)); assertEquals(2, db.locationDao().getAll(place).size)
    }

    @Test fun restoreTrackersBringsFieldsBackWithTheirRecordsOnce(): Unit = runBlocking {
        val backup = json(api.read(Uri.parse("content://x/backup")))
        val l = list()
        delete(ids(l), l["counts"]!!.jsonObject)
        val tables = backup["tables"]!!.jsonObject
        val chosen = backup["trackers"]!!.jsonArray.map { it.jsonObject }.filter { it["name"]!!.jsonPrimitive.content in setOf("Kahve", "Konum") }
        val chosenIds = chosen.map { it["id"]!!.jsonPrimitive.long }.toSet()
        fun rows(t: String) = JsonArray(tables[t]!!.jsonArray.filter { it.jsonObject["trackerId"]!!.jsonPrimitive.long in chosenIds })
        val body = { id: String -> buildJsonObject { put("requestId", id); put("trackers", JsonArray(chosen)); put("day_entries", rows("day_entries")); put("location_days", rows("location_days")) }.toString() }
        for (round in 1..2) {
            val id = UUID.randomUUID().toString()
            api.write("restore-trackers", body(id))
            assertEquals("applied", json(api.read(Uri.parse("content://x/result?request=$id")))["result"]!!.jsonPrimitive.content)
        }
        val back = repo.allTrackers().filter { it.name == "Kahve" }
        assertEquals("once, though sent twice", 1, back.size)
        assertEquals(listOf(2.0, 3.0, 4.0), db.dayEntryDao().getAll(back.single().id).map { it.value })
        assertEquals("the ready field gets its days back, not a second field", 1, repo.allTrackers().count { it.type == TrackerType.LOCATION })
        assertEquals(2, db.locationDao().getAll(place).size)
        assertNull("not chosen: stays away", repo.allTrackers().firstOrNull { it.name == "Spor yaptım" })
    }
}
