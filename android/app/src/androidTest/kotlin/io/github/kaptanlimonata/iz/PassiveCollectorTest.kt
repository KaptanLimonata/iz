package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.net.Uri
import io.github.kaptanlimonata.iz.bridge.BridgeApi
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.backup.Csv
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.ScreenEvent
import io.github.kaptanlimonata.iz.domain.ScreenEventType
import io.github.kaptanlimonata.iz.tracking.AccessState
import io.github.kaptanlimonata.iz.tracking.BatterySource
import io.github.kaptanlimonata.iz.tracking.PassiveCollector
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import io.github.kaptanlimonata.iz.tracking.UsageSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
import java.time.ZoneOffset

/**
 * The passive sources through the collector and the repository (tracking.md sections 1, 5, 7): screen intervals
 * and unlocks from usage events with coverage and a cursor, charging changes, notification hours, corrections, the
 * bridge's day summary and the CSV.
 */
@RunWith(AndroidJUnit4::class)
class PassiveCollectorTest {
    private val zone = ZoneOffset.ofHours(3)
    private fun ms(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m).toInstant(zone).toEpochMilli()
    private val d17 = LocalDate.of(2026, 12, 17)
    private val d18 = LocalDate.of(2026, 12, 18)

    private class FakeUsage : UsageSource {
        val events = ArrayList<ScreenEvent>()
        var fail = false
        override fun events(fromMs: Long, toMs: Long): List<ScreenEvent> {
            if (fail) throw IllegalStateException("usage service down")
            return events.filter { it.atMs in (fromMs + 1)..toMs }
        }
    }
    private class FakeBattery : BatterySource { var plugged: Boolean? = false; override fun plugged() = plugged }
    private class FakeAccess : AccessState { var usage = true; var notifications = true; override fun usage() = usage; override fun notifications() = notifications }

    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private val usage = FakeUsage()
    private val battery = FakeBattery()
    private val access = FakeAccess()
    private var now = 0L
    private lateinit var collector: PassiveCollector

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty()
        collector = PassiveCollector(repo, usage, battery, access, { now }, { zone })
    }

    @After fun close() = db.close()

    private suspend fun screenId() = repo.allTrackers().single { it.builtinKey == BuiltinKey.SCREEN }.id
    private suspend fun rows(kind: String) = db.passiveDao().getAll(screenId()).filter { it.kind == kind }
    private fun on(day: Int, h: Int, m: Int) = ScreenEvent(ms(day, h, m), ScreenEventType.ON)
    private fun off(day: Int, h: Int, m: Int) = ScreenEvent(ms(day, h, m), ScreenEventType.OFF)

    @Test fun thePassiveFieldsExistBeforeTheFirstWrite(): Unit = runBlocking {
        now = ms(17, 12); collector.poll()
        val t = repo.allTrackers().filter { it.builtinKey in setOf("screen", "notifications", "charging") }
        assertEquals(setOf("screen", "notifications", "charging"), t.map { it.builtinKey }.toSet())
        assertTrue("charging is an invisible helper", t.single { it.builtinKey == "charging" }.archived)
        collector.poll()
        assertEquals(3, repo.allTrackers().count { it.builtinKey in setOf("screen", "notifications", "charging") })
    }

    @Test fun pollsContinueFromTheCursorWithoutLosingOrRepeating(): Unit = runBlocking {
        usage.events += listOf(on(17, 10, 0), off(17, 10, 20), on(17, 11, 50))
        now = ms(17, 12); collector.poll()
        usage.events += listOf(off(17, 12, 10), on(17, 23, 50), off(18, 0, 20))
        now = ms(18, 1); collector.poll()
        val days = repo.passiveDays("screen_on", d17, d18, zone)
        assertEquals(20.0 + 20 + 10, days.single { it.date == d17 }.value!!, 1e-9)   // 20 + (11:50-12:10) + 10 before midnight
        assertEquals(20.0, days.single { it.date == d18 }.value!!, 1e-9)
        // the same range read again (a cursor lost by a restore) replaces its rows
        db.query("DELETE FROM source_cursors", null).use { it.moveToFirst() }
        collector.poll()
        assertEquals(50.0, repo.passiveDays("screen_on", d17, d17, zone).single().value!!, 1e-9)
    }

    @Test fun withoutUsageAccessNothingIsCollectedAndTheDayIsNotZero(): Unit = runBlocking {
        access.usage = false
        usage.events += listOf(on(17, 10, 0), off(17, 10, 20))
        now = ms(17, 12); collector.poll()
        assertTrue(rows("screen_on").isEmpty())
        assertNull(repo.passiveDays("screen_on", d17, d17, zone).single().value)
        // with access and no events the covered day is 0
        access.usage = true; usage.events.clear()
        now = ms(17, 13); collector.poll()
        assertEquals(0.0, repo.passiveDays("screen_on", d17, d17, zone).single().value!!, 0.0)
    }

    @Test fun chargingIsWrittenWhenItChanges(): Unit = runBlocking {
        val charging = { runBlocking { db.passiveDao().getAll(repo.allTrackers().single { it.builtinKey == "charging" }.id).map { it.value } } }
        now = ms(17, 10); collector.poll()
        now = ms(17, 11); collector.poll()
        battery.plugged = true; now = ms(17, 12); collector.poll()
        battery.plugged = null; now = ms(17, 13); collector.poll()   // no sticky broadcast: nothing written
        assertEquals(listOf(0.0, 1.0), charging())
    }

    @Test fun notificationsAreCountedPerHourAndCoverageSeparatesZeroFromUnknown(): Unit = runBlocking {
        repo.listenerBound(ms(17, 9))
        repo.countNotification(ms(17, 10, 5)); repo.countNotification(ms(17, 10, 40)); repo.countNotification(ms(17, 11, 1))
        repo.listenerUnbound(ms(17, 12))
        val nid = repo.allTrackers().single { it.builtinKey == "notifications" }.id
        assertEquals(listOf(2.0, 1.0), db.passiveDao().getAll(nid).filter { it.kind == "notifications" }.map { it.value })
        assertEquals(3.0, repo.passiveDays("notifications", d17, d17, zone).single().value!!, 0.0)
        assertNull("the listener was not bound on the 18th", repo.passiveDays("notifications", d18, d18, zone).single().value)
        // privacy: a row carries only kind, times and a number
        assertTrue(db.passiveDao().getAll(nid).all { it.externalId == null && it.lat == null && it.lng == null })
    }

    @Test fun correctionsTakeThePlaceOfTheSourceAndCanBeReverted(): Unit = runBlocking {
        usage.events += listOf(on(17, 10, 0), off(17, 10, 20))
        now = ms(17, 12); collector.poll()
        assertNull(repo.setPassiveOverride("screen_on", d17, 90.0, "claude"))
        val day = repo.passiveDays("screen_on", d17, d17, zone).single()
        assertEquals(20.0, day.source!!, 0.0); assertEquals(90.0, day.value!!, 0.0); assertEquals("claude", day.addedBy)
        // a new poll of the same day leaves the correction alone
        now = ms(17, 13); collector.poll()
        assertEquals(90.0, repo.passiveDays("screen_on", d17, d17, zone).single().value!!, 0.0)
        assertNotNull(repo.setPassiveOverride("screen_on", d17, 1441.0, "user"))
        assertNotNull(repo.setPassiveOverride("unlock", d17, 3.0, "user"))
        repo.revertPassiveOverride("screen_on", d17)
        assertEquals(20.0, repo.passiveDays("screen_on", d17, d17, zone).single().value!!, 0.0)
    }

    @Test fun aFailingPollDoesNotStopASession(): Unit = runBlocking {
        usage.fail = true
        now = ms(17, 12); collector.poll()   // logs, does not throw
        repo.ensureBuiltins()
        val reading = repo.allTrackers().single { it.builtinKey == "reading" }.id
        repo.startSession(reading, LocalDateTime.of(2026, 12, 17, 12, 0))
        assertEquals(1, repo.runningSessions(LocalDateTime.of(2026, 12, 17, 12, 5)).size)
    }

    @Test fun aRestoreForgetsTheCursor(): Unit = runBlocking {
        now = ms(17, 12); collector.poll()
        assertEquals(1, db.query("SELECT COUNT(*) FROM source_cursors", null).use { it.moveToFirst(); it.getInt(0) })
        repo.restoreBackup(Backup.parse(Backup.export(db)))
        assertEquals(0, db.query("SELECT COUNT(*) FROM source_cursors", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun theBridgeDaySummaryAndTheCsvCarryTheTotals(): Unit = runBlocking {
        usage.events += listOf(on(17, 10, 0), off(17, 10, 20), ScreenEvent(ms(17, 10, 1), ScreenEventType.UNLOCK))
        now = ms(17, 12); collector.poll()
        repo.setPassiveOverride("screen_on", d17, 30.0, "user")
        val api = BridgeApi(db, repo, nowLocal = { LocalDateTime.of(2026, 12, 17, 20, 0) }, zone = { zone })
        val passive = Json.parseToJsonElement(api.read(Uri.parse("content://x/day?day=${d17.toEpochDay()}"))).jsonObject["passive"]!!.jsonObject
        assertEquals("""{"source":20.0,"value":30.0,"addedBy":"user"}""", passive["screen_on"].toString())
        assertEquals("""{"source":1.0,"value":1.0,"addedBy":null}""", passive["unlock"].toString())
        assertEquals("""{"source":null,"value":null,"addedBy":null}""", passive["notifications"].toString())
        val csv = Csv.export(db, repo.getTracker(screenId())!!, zone).removePrefix("﻿").trimEnd().split("\r\n")
        assertEquals("tarih;tur;kaynak_degeri;duzeltilmis_deger;ekleyen", csv[0])
        assertEquals(listOf("2026-12-17;screen_on;20;30;user", "2026-12-17;unlock;1;;"), csv.drop(1))
    }

    /** A fresh install: the app start's collection round runs before the first screen seeds sleep and location. */
    @Test fun aFirstRoundOnAnEmptyDatabaseDoesNotStopSleepAndLocationFromBeingSeeded(): Unit = runBlocking {
        val fresh = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        try {
            val r = IzRepository(fresh, TrackingConfig.DEFAULT)
            now = ms(17, 12); PassiveCollector(r, usage, battery, access, { now }, { zone }).poll()
            r.seedIfEmpty()
            val keys = r.allTrackers().mapNotNull { it.builtinKey }
            assertTrue(keys.toString(), keys.containsAll(listOf("sleep", "location", "screen", "notifications", "charging")))
        } finally { fresh.close() }
    }
}
