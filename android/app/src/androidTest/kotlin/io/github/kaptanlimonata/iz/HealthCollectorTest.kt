package io.github.kaptanlimonata.iz

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.SleepStage
import io.github.kaptanlimonata.iz.domain.StepDevice
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.domain.toEpochMinutes
import io.github.kaptanlimonata.iz.tracking.HealthChanges
import io.github.kaptanlimonata.iz.tracking.HealthCollector
import io.github.kaptanlimonata.iz.tracking.HealthSource
import io.github.kaptanlimonata.iz.tracking.TokenExpiredException
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Slice 5 through the collector and the repository (tracking.md sections 1, 5, 7): the token is taken before the
 * first read, changes continue from it (pages, updates, deletions, expiry), the watch's sleep never acts as a manual
 * sleep, steps, latency and corrections, the bridge.
 */
@RunWith(AndroidJUnit4::class)
class HealthCollectorTest {
    private val zone = ZoneId.systemDefault()
    private fun ms(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private fun t(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)
    private val d17 = LocalDate.of(2026, 12, 17)

    /** Health Connect in memory: records by id, a change log, tokens as positions in it. */
    private class FakeHealth : HealthSource {
        var granted = HealthType.entries.toSet()
        val steps = LinkedHashMap<String, StepRecord>(); val sleeps = LinkedHashMap<String, WatchSleep>()
        val log = ArrayList<Pair<String, Boolean>>()   // (id, deleted)
        var expired = false; var pageSize = 100; var calls = ArrayList<String>()
        fun put(r: StepRecord) { steps[r.id] = r; log += r.id to false }
        fun put(r: WatchSleep) { sleeps[r.id] = r; log += r.id to false }
        fun delete(id: String) { steps.remove(id); sleeps.remove(id); log += id to true }
        override fun available() = true
        override suspend fun granted() = granted
        override suspend fun changesToken(types: Set<HealthType>): String { calls += "token"; return log.size.toString() }
        override suspend fun changes(token: String): HealthChanges {
            calls += "changes"
            if (expired) throw TokenExpiredException()
            val from = token.toInt(); val to = minOf(log.size, from + pageSize)
            val part = log.subList(from, to)
            val ups = part.filter { !it.second }.map { it.first }.distinct()
            return HealthChanges(ups.mapNotNull { steps[it] }, ups.mapNotNull { sleeps[it] }, part.filter { it.second }.map { it.first }, to.toString(), to < log.size)
        }
        override suspend fun readSteps(fromMs: Long, toMs: Long) = steps.values.filter { it.endMs > fromMs && it.startMs < toMs }.also { calls += "read" }
        override suspend fun readSleeps(fromMs: Long, toMs: Long) = sleeps.values.filter { it.endMs > fromMs && it.startMs < toMs }
    }

    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val hc = FakeHealth()
    private var now = 0L
    private lateinit var collector: HealthCollector

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty(); repo.ensureBuiltins()
        collector = HealthCollector(repo, hc) { now }
    }

    @After fun close() = db.close()

    private val night = WatchSleep("s1", 0, 0, emptyList())
    private fun watchNight() = WatchSleep("s1", ms(16, 23, 30), ms(17, 7, 30), listOf(
        SleepStage(ms(16, 23, 30), ms(16, 23, 50), SleepStage.AWAKE_IN_BED), SleepStage(ms(16, 23, 50), ms(17, 7, 0), SleepStage.LIGHT)))

    @Test fun theTokenIsTakenBeforeTheFirstReadAndChangesContinueFromIt(): Unit = runBlocking {
        hc.put(StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH))
        now = ms(17, 12); collector.poll()
        assertEquals(listOf("token", "read"), hc.calls.take(2))
        hc.put(StepRecord("w2", ms(17, 12), ms(17, 13), 500, StepDevice.WATCH))
        hc.put(StepRecord("w1", ms(17, 10), ms(17, 11), 1200, StepDevice.WATCH))     // an update of w1
        hc.pageSize = 1                                                                // two pages
        now = ms(17, 14); collector.poll()
        assertEquals(1700.0, repo.stepsDays(d17, d17, zone).single().value!!, 1e-9)
        hc.delete("w2"); now = ms(17, 15); collector.poll()
        assertEquals(1200.0, repo.stepsDays(d17, d17, zone).single().value!!, 1e-9)
        assertNull("a day without step records is missing, not 0", repo.stepsDays(d17.plusDays(1), d17.plusDays(1), zone).single().value)
    }

    @Test fun anExpiredTokenOrChangedGrantsReadTheWindowAgainWithoutDoubling(): Unit = runBlocking {
        hc.put(StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH))
        now = ms(17, 12); collector.poll()
        hc.expired = true; now = ms(17, 13); collector.poll()
        hc.expired = false
        hc.granted = setOf(HealthType.STEPS); now = ms(17, 14); collector.poll()      // sleep's grant withdrawn
        assertEquals(1000.0, repo.stepsDays(d17, d17, zone).single().value!!, 1e-9)
        assertEquals(3, hc.calls.count { it == "token" })
    }

    @Test fun aRestoreForgetsTheCursorAndTheNextRoundReadsAgain(): Unit = runBlocking {
        hc.put(StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH))
        now = ms(17, 12); collector.poll()
        repo.restoreBackup(Backup.parse(Backup.export(db)))
        now = ms(17, 13); collector.poll()
        assertEquals(1000.0, repo.stepsDays(d17, d17, zone).single().value!!, 1e-9)
        assertEquals(2, hc.calls.count { it == "token" })
    }

    @Test fun theWatchSleepIsNeverAManualSleep(): Unit = runBlocking {
        val sleepId = repo.allTrackers().single { it.builtinKey == "sleep" }.id
        repo.addSleep(sleepId, t(15, 23), t(16, 7))
        val before = Triple(repo.latestWakeUp(), repo.allSleeps().size, repo.runningSessions(t(17, 8)))
        hc.put(watchNight()); hc.put(WatchSleep("s2", ms(17, 13), System.currentTimeMillis() + 3_600_000L, emptyList()))   // one still "running"
        now = ms(17, 12); collector.poll()
        assertEquals(before, Triple(repo.latestWakeUp(), repo.allSleeps().size, repo.runningSessions(t(17, 8))))
        val reading = repo.allTrackers().single { it.builtinKey == "reading" }.id
        assertEquals(io.github.kaptanlimonata.iz.domain.StartDecision.Allow(emptyList()), repo.startSession(reading, t(17, 14)))
        assertTrue(repo.allTrackers().single { it.builtinKey == "watch_sleep" }.archived)
    }

    @Test fun theWatchGivesSleepDurationAndLatencyToAManualSleep(): Unit = runBlocking {
        val sleepId = repo.allTrackers().single { it.builtinKey == "sleep" }.id
        repo.addSleep(sleepId, t(16, 23, 10), t(17, 7, 40))
        val sleep = repo.getSleeps(sleepId).single()
        assertNull("no watch data: saat verisi yok", repo.watchSleepMinutes(sleep))
        hc.put(watchNight()); now = ms(17, 12); collector.poll()
        assertEquals(430.0, repo.watchSleepMinutes(sleep)!!, 1e-9)    // 23:50-07:00
        assertEquals(40L, repo.sleepLatency(sleep))
        assertEquals(430L, repo.sleepNights(sleepId).single().sleepMinutes)
        assertEquals(510L, repo.sleepNights(sleepId).single().timeInBedMinutes)
        // a correction moves the record; a hidden record is no watch data
        assertNull(repo.setWatchSleepOverride("s1", t(17, 0, 0).toEpochMinutes(), t(17, 7, 0).toEpochMinutes(), false, "user"))
        assertEquals(420.0, repo.watchSleepMinutes(sleep)!!, 1e-9)
        assertNull(repo.setWatchSleepOverride("s1", null, null, true, "claude"))
        assertNull(repo.watchSleepMinutes(sleep))
        repo.revertRecordOverride("watch_sleep", "s1")
        assertEquals(430.0, repo.watchSleepMinutes(sleep)!!, 1e-9)
    }

    @Test fun stepsAreCorrectedPerDay(): Unit = runBlocking {
        hc.put(StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH))
        now = ms(17, 12); collector.poll()
        assertNull(repo.setPassiveOverride("steps", d17, 8000.0, "claude"))
        assertEquals(listOf(1000.0 to 8000.0), repo.stepsDays(d17, d17, zone).map { it.source to it.value })
        assertNotNull(repo.setPassiveOverride("steps", d17, 100001.0, "claude"))
    }

    @Test fun theBridgeShowsTheDayAndRefusesToEditAWatchRecord(): Unit = runBlocking {
        hc.put(StepRecord("w1", ms(17, 10), ms(17, 11), 1000, StepDevice.WATCH)); hc.put(watchNight())
        now = ms(17, 12); collector.poll()
        val api = BridgeApi(db, repo, nowLocal = { t(17, 20) })
        val day = Json.parseToJsonElement(api.read(Uri.parse("content://x/day?day=${d17.toEpochDay()}"))).jsonObject
        assertEquals("""{"source":1000.0,"value":1000.0,"addedBy":null}""", day["passive"]!!.jsonObject["steps"].toString())
        assertEquals("430.0", day["watchSleep"]!!.jsonObject["sleepMinutes"]!!.jsonPrimitive.content)
        val watch = db.sessionDao().byExternal("health_connect", "s1")!!
        val r = Json.parseToJsonElement(run {
            val id = java.util.UUID.randomUUID().toString()
            api.write("apply", """{"requestId":"$id","op":"delete","table":"sessions","rowId":${watch.id},"expectedUpdatedAt":${watch.updatedAt}}""")
            api.read(Uri.parse("content://x/result?request=$id"))
        }).jsonObject
        assertEquals("rejected", r["result"]!!.jsonPrimitive.content)
        assertNotNull(db.sessionDao().byExternal("health_connect", "s1"))
    }
}
