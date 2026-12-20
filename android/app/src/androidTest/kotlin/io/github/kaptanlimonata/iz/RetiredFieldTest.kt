package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.PassiveOverride
import io.github.kaptanlimonata.iz.data.db.PassiveSample
import io.github.kaptanlimonata.iz.data.db.SourceCursor
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.HealthType
import io.github.kaptanlimonata.iz.domain.StepRecord
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.WatchSleep
import io.github.kaptanlimonata.iz.tracking.HealthChanges
import io.github.kaptanlimonata.iz.tracking.HealthCollector
import io.github.kaptanlimonata.iz.tracking.HealthSource
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A ready field the user retired (tracking.md section 1, "Kaldırılan hazır alan"; the data stays in the backup,
 * unseen): the heart rate field of an earlier version is archived, its samples and its correction stay
 * through every path (the ready fields, a Health Connect round with an old token, a deletion event, the full backup and
 * its restore), and the Hobby field comes once. Tests (a), (b) and (c) of the slice.
 */
@RunWith(AndroidJUnit4::class)
class RetiredFieldTest {
    private lateinit var db: IzDatabase
    private lateinit var repo: IzRepository
    private var heartId = 0L
    private val t0 = 1_797_000_000_000L
    private var now = t0 + 86_400_000L

    /** Health Connect with steps and sleep granted, as v0.5 sees it: one step record, no change but [deletions]. */
    private inner class Hc : HealthSource {
        val deletions = ArrayList<String>()
        var tokens = 0
        override fun available() = true
        override suspend fun granted() = HealthType.entries.filter { it.name == "STEPS" || it.name == "SLEEP" }.toSet()
        override suspend fun changesToken(types: Set<HealthType>): String { tokens++; return "fresh$tokens" }
        override suspend fun changes(token: String) = HealthChanges(deleted = deletions.toList(), next = token + "+")
        override suspend fun readSteps(fromMs: Long, toMs: Long) = listOf(StepRecord("steps1", now - 3_600_000L, now - 1_800_000L, 420, null))
        override suspend fun readSleeps(fromMs: Long, toMs: Long) = emptyList<WatchSleep>()
    }

    @Before fun open(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
        repo = IzRepository(db, TrackingConfig.DEFAULT)
        repo.seedIfEmpty()
        // an earlier version's heart rate field, visible, with two samples of one record and one correction
        heartId = db.trackerDao().insert(Tracker(name = "Nabız", type = TrackerType.PASSIVE, color = 0xFFFFD6DCL, icon = "heart", builtinKey = "heart_rate"))
        db.passiveDao().insertAll(listOf(
            PassiveSample(trackerId = heartId, startUtc = t0, endUtc = t0, zoneOffsetMin = 180, value = 61.0, kind = "heart_rate", externalId = "hr1@$t0"),
            PassiveSample(trackerId = heartId, startUtc = t0 + 60_000, endUtc = t0 + 60_000, zoneOffsetMin = 180, value = 63.0, kind = "heart_rate", externalId = "hr1@${t0 + 60_000}"),
        ))
        db.passiveOverrideDao().put(PassiveOverride(trackerId = heartId, kind = "heart_rate", externalId = "hr1@$t0", value = 60.0, addedBy = "user"))
    }

    @After fun close() = db.close()

    private suspend fun heartRows() = db.passiveDao().getAll(heartId).count { it.kind == "heart_rate" }
    private suspend fun heartOverrides() = db.passiveOverrideDao().getAll(heartId).size
    private suspend fun heartArchived() = db.trackerDao().getAll().single { it.builtinKey == "heart_rate" }.archived
    private suspend fun hobbies() = db.trackerDao().getAll().count { it.builtinKey == "hobby" }

    // (a)
    @Test fun theReadyFieldsArchiveHeartRateKeepItsRowsAndAddHobbyOnce(): Unit = runBlocking {
        repo.ensureBuiltins()
        assertTrue("heart rate archived", heartArchived())
        assertEquals(1, hobbies())
        repo.ensureBuiltins()
        assertEquals(1, hobbies())
        assertEquals(2, heartRows()); assertEquals(1, heartOverrides())
    }

    // (b)
    @Test fun anOldTokenIsRenewedAndADeletionLeavesTheHeartRows(): Unit = runBlocking {
        repo.ensureBuiltins()
        db.cursorDao().put(SourceCursor(IzRepository.HEALTH_CURSOR, t0, "HEART_RATE,SLEEP,STEPS|old"))
        // a stored list naming a type İz no longer reads is not a valid token
        assertNull("types of a token naming heart rate", repo.healthCursor().first)
        val hc = Hc()
        val collector = HealthCollector(repo, hc) { now }
        collector.poll()
        val token = db.cursorDao().get(IzRepository.HEALTH_CURSOR)!!.token!!
        assertNotEquals("HEART_RATE,SLEEP,STEPS|old", token)
        assertEquals("SLEEP,STEPS", token.substringBefore('|'))
        val steps = db.trackerDao().getAll().single { it.builtinKey == "steps" }
        assertEquals(1, db.passiveDao().getAll(steps.id).count { it.kind != "coverage" })
        assertEquals(2, heartRows())
        // Health Connect deletes the heart record: İz no longer reads heart rate, the rows stay
        hc.deletions += "hr1"; now += 60_000
        collector.poll()
        assertEquals(2, heartRows()); assertEquals(1, heartOverrides())
    }

    // (c)
    @Test fun theFullBackupCarriesTheRowsAndARestoreArchivesTheFieldAgain(): Unit = runBlocking {
        val text = Backup.export(db)   // the field is still visible here, as in an older version's backup
        assertTrue("the backup names the field", "\"heart_rate\"" in text)
        repo.ensureBuiltins()
        assertTrue(heartArchived())
        repo.restoreBackup(Backup.parse(text))
        val restored = db.trackerDao().getAll().single { it.builtinKey == "heart_rate" }
        heartId = restored.id
        assertTrue("archived after the restore", restored.archived)
        assertEquals(2, heartRows()); assertEquals(1, heartOverrides())
        assertTrue("a backup after carries the rows", Backup.export(db).split("\"heart_rate\"").size - 1 >= 3)
    }
}
