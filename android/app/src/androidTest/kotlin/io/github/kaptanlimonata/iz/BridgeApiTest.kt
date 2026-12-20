package io.github.kaptanlimonata.iz

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/**
 * The provider's rules (architecture/claude-bridge.md sections 1-4; contract bridge/IzBridge/Phone/ProviderContract.cs):
 * reads, writes validated again in İz, a request applied once (bridge_log), updatedAt conflicts, undo by restore,
 * the full backup out and back in, and only the shell may call.
 */
@RunWith(AndroidJUnit4::class)
class BridgeApiTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private lateinit var api: BridgeApi
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = LocalDateTime.of(2026, 12, 17, 20, 0)

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT, FoodCatalog.parse(ctx.assets.open("foods.json").bufferedReader().readText()))
        repo.seedIfEmpty(); repo.ensureBuiltins()
        api = BridgeApi(db, repo, nowLocal = { now })
    }

    @After fun close() = db.close()

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private suspend fun id(key: String) = repo.allTrackers().single { it.builtinKey == key }.id
    private fun rid() = UUID.randomUUID().toString()
    private suspend fun apply(body: String): JsonObject {
        val r = json(body)["requestId"]!!.jsonPrimitive.content
        api.write("apply", body)
        return json(api.read(Uri.parse("content://x/result?request=$r")))
    }

    @Test fun readsTrackersFoodsProfileAndStatus(): Unit = runBlocking {
        val trackers = json(api.read(Uri.parse("content://x/trackers")))["trackers"]!!.jsonArray.map { it.jsonObject }
        assertTrue(trackers.any { it["builtinKey"]!!.jsonPrimitive.content == "meal" && it["type"]!!.jsonPrimitive.content == "SESSION" })
        val foods = json(api.read(Uri.parse("content://x/foods")))
        assertEquals(1, foods["version"]!!.jsonPrimitive.content.toInt())
        assertEquals(343, foods["foods"]!!.jsonArray.size)
        assertEquals("{}", api.read(Uri.parse("content://x/profile")))
        assertEquals("status_unavailable", json(api.read(Uri.parse("content://x/status?day=20439")))["error"]!!.jsonPrimitive.content)
    }

    /**
     * `status` is İz's own StatusRules on the records as they are now (status.md section 7), and the full backup export
     * carries it as a `status` part that a restore ignores (claude-bridge.md, `get_status` away from the phone).
     */
    @Test fun statusIsComputedOnEveryReadAndTravelsInTheBackup(): Unit = runBlocking {
        val texts = io.github.kaptanlimonata.iz.domain.StatusTexts.parse(ctx.assets.open("status_texts.json").bufferedReader().readText())
        val service = io.github.kaptanlimonata.iz.data.status.StatusService(repo, io.github.kaptanlimonata.iz.domain.StatusConfig(), texts, { io.github.kaptanlimonata.iz.data.status.StatusAccess.ALL })
        val api = BridgeApi(db, repo, nowLocal = { now }, status = service)
        // water: 24 baseline days of 1000 ml (20.11-13.12), then 2000 ml on the window's three days (14-16.12; the 17th is today)
        for (d in 0 until 24) repo.addWater(LocalDateTime.of(2026, 11, 20, 12, 0).plusDays(d.toLong()), 1000.0)
        for (d in 14..16) repo.addWater(LocalDateTime.of(2026, 12, d, 12, 0), 2000.0)
        repo.addWater(now, 3000.0)
        val st = json(api.read(Uri.parse("content://x/status?day=20804")))
        assertEquals("2026-12-17", st["day"]!!.jsonPrimitive.content)
        assertEquals("one dimension is fewer than minDimensions", "learning", st["level"]!!.jsonPrimitive.content)
        val water = st["measures"]!!.jsonArray.map { it.jsonObject }.single { it["key"]!!.jsonPrimitive.content == "water" }
        assertEquals("computed", water["state"]!!.jsonPrimitive.content)
        assertEquals(2000.0, water["r"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals(1000.0, water["M"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("MAD 0: the minSpread floor", 250.0, water["S"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("clipped", 3.0, water["s"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        val balance = st["dimensions"]!!.jsonArray.map { it.jsonObject }.single { it["key"]!!.jsonPrimitive.content == "balance" }
        assertEquals("marked_good", balance["level"]!!.jsonPrimitive.content)
        assertEquals("water+", balance["reason"]!!.jsonPrimitive.content)
        assertEquals("Son 3 günde her zamankinden 1.000 ml daha çok su içtin.", balance["sentence"]!!.jsonPrimitive.content)
        assertEquals("no_records", st["measures"]!!.jsonArray.map { it.jsonObject }.single { it["key"]!!.jsonPrimitive.content == "steps" }["noData"]!!.jsonPrimitive.content)
        assertTrue(st["computedAt"]!!.jsonPrimitive.content.isNotEmpty())
        // not stored: a new record changes the next read; no day means today
        repo.addWater(LocalDateTime.of(2026, 12, 16, 20, 0), 3000.0)
        val again = json(api.read(Uri.parse("content://x/status"))).let { o -> o["measures"]!!.jsonArray.map { it.jsonObject }.single { it["key"]!!.jsonPrimitive.content == "water" } }
        assertEquals(3000.0, again["r"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        // the backup carries the part; restore ignores it
        val text = api.read(Uri.parse("content://x/backup"))
        assertEquals("2026-12-17", json(text)["status"]!!.jsonObject["day"]!!.jsonPrimitive.content)
        api.write("restore", text)
        assertEquals(24 + 3 + 2, db.instantDao().getAll(id("water")).size)
    }

    /** The day summary gives the awake day's span (tracking.md section 8), the same function the app uses. */
    @Test fun theDaySummaryGivesTheAwakeDaySpan(): Unit = runBlocking {
        val sleep = id("sleep")
        repo.addSleep(sleep, LocalDateTime.of(2026, 12, 15, 23, 0), LocalDateTime.of(2026, 12, 16, 7, 0))
        repo.addSleep(sleep, LocalDateTime.of(2026, 12, 16, 23, 30), LocalDateTime.of(2026, 12, 17, 8, 0))
        repo.addSleep(sleep, LocalDateTime.of(2026, 12, 18, 0, 45), LocalDateTime.of(2026, 12, 18, 7, 30))
        val d17 = json(api.read(Uri.parse("content://x/day?day=20804")))
        assertEquals("2026-12-17T08:00", d17["awakeFrom"]!!.jsonPrimitive.content)
        assertEquals("the next bedtime, after midnight", "2026-12-18T00:45", d17["awakeTo"]!!.jsonPrimitive.content)
        val d19 = json(api.read(Uri.parse("content://x/day?day=20806")))
        assertEquals("no wake-up on the 19th", kotlinx.serialization.json.JsonNull, d19["awakeFrom"])
        assertEquals(kotlinx.serialization.json.JsonNull, d19["awakeTo"])
    }

    /**
     * A mood record's day in the day summary is derived from its time and the current wake-up (tracking.md
     * section 4), not the stored epochDay: a night entered after the record moves it to the awake day the screen shows.
     */
    @Test fun theDaySummaryPlacesMoodsOnTheirAwakeDay(): Unit = runBlocking {
        val mood = id("mood")
        repo.addMood(mood, io.github.kaptanlimonata.iz.domain.MoodPoint(0.3f, 0.1f), LocalDateTime.of(2026, 12, 18, 0, 30), "")   // no sleep yet: stored on the 18th
        repo.addSleep(id("sleep"), LocalDateTime.of(2026, 12, 16, 23, 30), LocalDateTime.of(2026, 12, 17, 8, 0))  // the night is entered later
        assertEquals(LocalDate.of(2026, 12, 17), repo.moodRhythmDays(mood, LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 19)).single().date)
        assertEquals(1, json(api.read(Uri.parse("content://x/day?day=20804")))["moods"]!!.jsonArray.size)
        assertEquals(0, json(api.read(Uri.parse("content://x/day?day=20805")))["moods"]!!.jsonArray.size)
    }

    @Test fun aSessionWithMealItemsIsCheckedAndComputedInIz(): Unit = runBlocking {
        val meal = id("meal")
        val req = rid()
        val body = """{"requestId":"$req","op":"insert","table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T12:30","endAt":"2026-12-17T12:50","note":"öğle","source":"manual","addedBy":"claude"},
            "children":{"meal_items":[{"position":0,"foodKey":"makarna","unit":"tabak","quantity":3,"grams":null,"kcal":1,"addedBy":"claude"}]}}"""
        val r = apply(body)
        assertEquals("applied", r["result"]!!.jsonPrimitive.content)
        val sid = r["rowId"]!!.jsonPrimitive.long
        val s = db.sessionDao().get(sid)!!
        assertEquals("claude", s.addedBy); assertEquals(29957760L + 750, s.startAt)
        val item = db.mealItemDao().forSession(sid).single()
        assertEquals(744.2, item.kcal, 0.0)   // computed by İz, not taken from the request
        assertEquals("claude", item.addedBy)
        // the same request again changes nothing and returns the first outcome
        api.write("apply", body)
        assertEquals(1, db.sessionDao().getAll(meal).size)
        assertEquals(sid, json(api.read(Uri.parse("content://x/result?request=$req")))["rowId"]!!.jsonPrimitive.long)
        // the day summary has it with its calories
        val day = json(api.read(Uri.parse("content://x/day?day=20804")))
        val mealDay = day["sessions"]!!.jsonArray.map { it.jsonObject }.single { it["builtinKey"]!!.jsonPrimitive.content == "meal" }
        assertEquals(744.2, mealDay["kcal"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(744.2, day["kcal"]!!.jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test fun invalidWritesAreRejected(): Unit = runBlocking {
        val meal = id("meal"); val weight = id("weight"); val mood = repo.allTrackers().firstOrNull { it.type.name == "MOOD" }?.id ?: 999
        val cases = listOf(
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T13:00","endAt":"2026-12-17T12:00"}""",       // end before start
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T21:00","endAt":"2026-12-17T21:30"}""",       // in the future
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-16T08:00","endAt":"2026-12-16T20:00"}""",       // longer than 6 hours
            """"table":"sessions","values":{"trackerId":$weight,"startAt":"2026-12-17T12:00","endAt":"2026-12-17T12:10"}""",     // not a session field
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T12:00","endAt":"2026-12-17T12:10","note":"${"x".repeat(501)}"}""",
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T12:00","endAt":"2026-12-17T12:10"},"children":{"meal_items":[{"foodKey":"yok_boyle","unit":"tabak","quantity":1}]}""",
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T12:00","endAt":"2026-12-17T12:10"},"children":{"meal_items":[{"foodKey":"makarna","unit":"su_bardagi","quantity":1}]}""",
            """"table":"sessions","values":{"trackerId":$meal,"startAt":"2026-12-17T12:00","endAt":"2026-12-17T12:10"},"children":{"meal_items":[{"foodKey":"makarna","unit":"tabak","quantity":0.3}]}""",
            """"table":"instant_entries","values":{"trackerId":$weight,"at":"2026-12-17T08:00","value":19.0}""",
            """"table":"mood_entries","values":{"trackerId":$mood,"epochDay":20439}""",                                              // mood is not writable
            """"table":"passive_samples","values":{"trackerId":$weight,"startUtc":1,"endUtc":1,"zoneOffsetMin":0,"kind":"steps"}""",
            """"table":"profile","values":{"heightCm":251.0}""",
        )
        for (c in cases) {
            val r = apply("""{"requestId":"${rid()}","op":"insert",$c}""")
            assertEquals(c, "rejected", r["result"]!!.jsonPrimitive.content)
        }
        assertTrue(db.sessionDao().getAll(meal).isEmpty())
        assertTrue(db.instantDao().getAll(weight).isEmpty())
    }

    @Test fun updatesAndDeletesNeedTheUpdatedAtThatWasRead(): Unit = runBlocking {
        val weight = id("weight")
        val ins = apply("""{"requestId":"${rid()}","op":"insert","table":"instant_entries","values":{"trackerId":$weight,"at":"2026-12-17T08:00","value":68.6,"note":""}}""")
        val rowId = ins["rowId"]!!.jsonPrimitive.long
        val row = json(api.read(Uri.parse("content://x/row?table=instant_entries&id=$rowId")))["row"]!!.jsonObject
        val read = row["updatedAt"]!!.jsonPrimitive.long
        // the user edits the record in between: the queued edit with the old updatedAt is a conflict
        db.instantDao().getAll(weight).single().let { db.openHelper.writableDatabase.execSQL("UPDATE instant_entries SET value = 72.6, updatedAt = updatedAt + 5 WHERE id = ${it.id}") }
        val conflict = apply("""{"requestId":"${rid()}","op":"update","table":"instant_entries","rowId":$rowId,"expectedUpdatedAt":$read,"values":{"value":73.0}}""")
        assertEquals("conflict", conflict["result"]!!.jsonPrimitive.content)
        assertEquals(72.6, db.instantDao().getAll(weight).single().value!!, 0.0)
        val fresh = json(api.read(Uri.parse("content://x/row?table=instant_entries&id=$rowId")))["row"]!!.jsonObject["updatedAt"]!!.jsonPrimitive.long
        assertEquals("applied", apply("""{"requestId":"${rid()}","op":"update","table":"instant_entries","rowId":$rowId,"expectedUpdatedAt":$fresh,"values":{"value":73.0,"addedBy":"claude"}}""")["result"]!!.jsonPrimitive.content)
        assertEquals(73.0, db.instantDao().getAll(weight).single().value!!, 0.0)
        assertEquals("rejected", apply("""{"requestId":"${rid()}","op":"update","table":"instant_entries","rowId":$rowId,"expectedUpdatedAt":${fresh + 1000},"values":{"value":400.0}}""").let {
            // the updatedAt moved again with the applied edit: first a conflict...
            assertEquals("conflict", it["result"]!!.jsonPrimitive.content)
            // ...and with the right one, the range check
            val now2 = json(api.read(Uri.parse("content://x/row?table=instant_entries&id=$rowId")))["row"]!!.jsonObject["updatedAt"]!!.jsonPrimitive.long
            apply("""{"requestId":"${rid()}","op":"update","table":"instant_entries","rowId":$rowId,"expectedUpdatedAt":$now2,"values":{"value":400.0}}""")
        }["result"]!!.jsonPrimitive.content)
        val last = json(api.read(Uri.parse("content://x/row?table=instant_entries&id=$rowId")))["row"]!!.jsonObject
        assertEquals("applied", apply("""{"requestId":"${rid()}","op":"delete","table":"instant_entries","rowId":$rowId,"expectedUpdatedAt":${last["updatedAt"]!!.jsonPrimitive.long}}""")["result"]!!.jsonPrimitive.content)
        assertTrue(db.instantDao().getAll(weight).isEmpty())
        // undo of the delete: the row comes back with its id
        assertEquals("applied", apply("""{"requestId":"${rid()}","op":"restore","table":"instant_entries","rowId":$rowId,"values":$last}""")["result"]!!.jsonPrimitive.content)
        assertEquals(rowId, db.instantDao().getAll(weight).single().id)
    }

    @Test fun aDeletedMealComesBackWithItsItems(): Unit = runBlocking {
        val meal = id("meal")
        val s = repo.addPastSession(meal, LocalDateTime.of(2026, 12, 17, 12, 0), null)
        repo.addMealItem(s, repo.foods().single { it.key == "ayran" }, "su_bardagi", 2.0)
        val node = json(api.read(Uri.parse("content://x/row?table=sessions&id=$s")))
        val row = node["row"]!!.jsonObject
        val children = node["children"]!!.jsonObject
        assertEquals(1, children["meal_items"]!!.jsonArray.size)
        apply("""{"requestId":"${rid()}","op":"delete","table":"sessions","rowId":$s,"expectedUpdatedAt":${row["updatedAt"]!!.jsonPrimitive.long}}""")
        assertNull(db.sessionDao().get(s)); assertTrue(db.mealItemDao().getAll().isEmpty())
        apply("""{"requestId":"${rid()}","op":"restore","table":"sessions","rowId":$s,"values":$row,"children":$children}""")
        assertEquals(s, db.sessionDao().get(s)!!.id)
        assertEquals(2.0, db.mealItemDao().forSession(s).single().quantity, 0.0)
    }

    @Test fun userRecordsAreNotOverwrittenAndRecordsAreRead(): Unit = runBlocking {
        val kilo = db.trackerDao().insert(io.github.kaptanlimonata.iz.data.db.Tracker(name = "Kahve", type = io.github.kaptanlimonata.iz.domain.TrackerType.NUMBER, color = 0, icon = "coffee"))
        repo.setValue(kilo, java.time.LocalDate.ofEpochDay(20439), 2.0)
        assertEquals("conflict", apply("""{"requestId":"${rid()}","op":"insert","table":"day_entries","values":{"trackerId":$kilo,"epochDay":20439,"value":3}}""")["result"]!!.jsonPrimitive.content)
        assertEquals("applied", apply("""{"requestId":"${rid()}","op":"insert","table":"day_entries","values":{"trackerId":$kilo,"epochDay":20440,"value":3}}""")["result"]!!.jsonPrimitive.content)
        val recs = json(api.read(Uri.parse("content://x/records?tracker=$kilo&from=20439&to=20440")))["records"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("user", "claude"), recs.sortedBy { it["epochDay"]!!.jsonPrimitive.long }.map { it["addedBy"]!!.jsonPrimitive.content })
        assertTrue(recs.all { it["table"]!!.jsonPrimitive.content == "day_entries" })
    }

    @Test fun theFullBackupGoesOutAndComesBack(): Unit = runBlocking {
        repo.addWeight(LocalDateTime.of(2026, 12, 17, 8, 0), 68.6)
        val text = api.read(Uri.parse("content://x/backup"))
        assertEquals(3, json(text)["version"]!!.jsonPrimitive.content.toInt())
        repo.addWeight(LocalDateTime.of(2026, 12, 17, 9, 0), 73.0)
        api.write("restore", text)
        assertEquals(listOf(68.6), db.instantDao().getAll(id("weight")).map { it.value })
        // a broken file changes nothing
        try { api.write("restore", "{\"version\":3"); fail("a broken backup is refused") } catch (_: IllegalArgumentException) {}
        assertEquals(listOf(68.6), db.instantDao().getAll(id("weight")).map { it.value })
    }

    @Test fun onlyTheShellMayCall() {
        // this test runs in İz's own process: its uid is İz's, not the shell's (2000)
        val uri = Uri.parse("content://${ctx.packageName}.bridge/trackers")
        try {
            ctx.contentResolver.openInputStream(uri)?.close()
            fail("a caller that is not the shell is refused")
        } catch (e: SecurityException) {
            assertTrue(e.message, "not shell" in e.message!!)
        }
    }

    @Test fun theFirstProfileUpdateCreatesTheRow(): Unit = runBlocking {
        // set_profile always sends an update of row 1 (IzTools.SetProfile); with no row yet it creates it
        val r = apply("""{"requestId":"${rid()}","op":"update","table":"profile","rowId":1,"expectedUpdatedAt":0,"values":{"heightCm":176.5}}""")
        assertEquals("applied", r["result"]!!.jsonPrimitive.content)
        assertEquals(176.5, db.profileDao().get()!!.heightCm!!, 0.0)
        // once it exists, the updatedAt rule holds
        assertEquals("conflict", apply("""{"requestId":"${rid()}","op":"update","table":"profile","rowId":1,"expectedUpdatedAt":0,"values":{"heightCm":182.0}}""")["result"]!!.jsonPrimitive.content)
    }

    @Test fun undoingAMealItemEditKeepsItsGramsFlag(): Unit = runBlocking {
        val s = repo.addPastSession(id("meal"), LocalDateTime.of(2026, 12, 17, 12, 0), null)
        val item = repo.addMealItem(s, repo.foods().single { it.key == "makarna" }, "tabak", 3.0)!!
        val before = json(api.read(Uri.parse("content://x/row?table=meal_items&id=${item.id}")))["row"]!!.jsonObject
        apply("""{"requestId":"${rid()}","op":"update","table":"meal_items","rowId":${item.id},"expectedUpdatedAt":${before["updatedAt"]!!.jsonPrimitive.long},"values":{"quantity":2}}""")
        assertEquals(314.0, db.mealItemDao().get(item.id)!!.grams!!, 0.0)
        // the bridge's undo sends the whole old row back (Bridge.Undo: values = old row without id and updatedAt)
        val now = db.mealItemDao().get(item.id)!!.updatedAt
        val old = JsonObject(before - "id" - "updatedAt")
        assertEquals("applied", apply("""{"requestId":"${rid()}","op":"update","table":"meal_items","rowId":${item.id},"expectedUpdatedAt":$now,"values":$old}""")["result"]!!.jsonPrimitive.content)
        val back = db.mealItemDao().get(item.id)!!
        assertEquals(3.0, back.quantity, 0.0); assertEquals(471.0, back.grams!!, 0.0); assertEquals(false, back.gramsEdited)
    }

    @Test fun anUnexpectedValueStillGetsAResult(): Unit = runBlocking {
        val weight = id("weight")
        val ins = apply("""{"requestId":"${rid()}","op":"insert","table":"instant_entries","values":{"trackerId":$weight,"at":"2026-12-17T08:00","value":68.6}}""")
        val rowId = ins["rowId"]!!.jsonPrimitive.long
        val upd = db.instantDao().get(rowId)!!.updatedAt
        val r = apply("""{"requestId":"${rid()}","op":"update","table":"instant_entries","rowId":$rowId,"expectedUpdatedAt":$upd,"values":{"addedBy":null}}""")
        assertEquals("rejected", r["result"]!!.jsonPrimitive.content)
    }

    @Test fun aReadRightAfterARestoreSeesTheRestoredData(): Unit = runBlocking {
        repo.addWeight(LocalDateTime.of(2026, 12, 17, 8, 0), 68.6)
        val text = api.read(Uri.parse("content://x/backup"))
        repo.addWeight(LocalDateTime.of(2026, 12, 17, 9, 0), 73.0)
        // the provider counts a write from the moment its pipe opens; a read waits for it
        BridgeApi.pendingWrites.incrementAndGet()
        val writer = Thread { Thread.sleep(500); runBlocking { api.write("restore", text) }; BridgeApi.pendingWrites.decrementAndGet() }
        writer.start()
        val after = json(api.read(Uri.parse("content://x/backup")))
        writer.join()
        assertEquals(1, after["tables"]!!.jsonObject["instant_entries"]!!.jsonArray.size)
    }

    /**
     * (d) The retired heart rate field through the bridge (tracking.md section 1, "Kaldırılan hazır alan"; claude-bridge.md
     * section 4): `trackers` does not list it, `records` refuses its id, `get_day` carries no `heartRate` and no
     * `relations.heart`, `access.health` names steps and sleep only, `correct_passive` refuses `heart_rate`.
     */
    @Test fun theRetiredHeartRateFieldIsNotOnTheBridge(): Unit = runBlocking {
        val heart = db.trackerDao().insert(io.github.kaptanlimonata.iz.data.db.Tracker(name = "Nabız", type = io.github.kaptanlimonata.iz.domain.TrackerType.PASSIVE, color = 0xFFFFD6DCL, icon = "heart", builtinKey = "heart_rate"))
        val at = LocalDateTime.of(2026, 12, 17, 9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        db.passiveDao().insert(io.github.kaptanlimonata.iz.data.db.PassiveSample(trackerId = heart, startUtc = at, endUtc = at, zoneOffsetMin = 180, value = 62.0, kind = "heart_rate", externalId = "hr1@$at"))
        repo.ensureBuiltins()
        val trackers = json(api.read(Uri.parse("content://x/trackers")))["trackers"]!!.jsonArray.map { it.jsonObject["builtinKey"]?.toString() }
        assertTrue(trackers.toString(), trackers.none { it == "\"heart_rate\"" })
        try {
            api.read(Uri.parse("content://x/records?tracker=$heart&from=20804&to=20804"))
            fail("records of the retired field were read")
        } catch (_: IllegalArgumentException) {}
        val full = BridgeApi(db, repo, nowLocal = { now }, relations = { io.github.kaptanlimonata.iz.data.relations.RelationsData(repo) to io.github.kaptanlimonata.iz.data.status.StatusAccess.ALL })
        val day = json(full.read(Uri.parse("content://x/day?day=20804")))
        assertTrue(day.keys.toString(), "heartRate" !in day)
        val rel = day["relations"]!!.jsonObject
        assertTrue(rel.keys.toString(), "heart" !in rel)
        assertEquals(listOf("SLEEP", "STEPS"), rel["access"]!!.jsonObject["health"]!!.jsonArray.map { it.jsonPrimitive.content }.sorted())
        val r = apply("""{"requestId":"${rid()}","op":"insert","table":"passive_overrides","values":{"trackerId":$heart,"kind":"heart_rate","externalId":"hr1@$at","value":70.0,"addedBy":"claude"}}""")
        assertEquals("rejected", r["result"]!!.jsonPrimitive.content)
        assertEquals(1, db.passiveDao().getAll(heart).size)
    }
}
