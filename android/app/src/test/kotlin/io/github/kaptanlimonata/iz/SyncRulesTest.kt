package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.data.backup.BackupDump
import io.github.kaptanlimonata.iz.data.backup.BackupTables
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.sync.SyncConfig
import io.github.kaptanlimonata.iz.sync.SyncRules
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tailnet sync's pure rules (architecture/claude-bridge.md section 7): the paired target, the retry wait, the
 * backup digest, the expectedBefore comparison and the sync numbers of tracking.json.
 */
class SyncRulesTest {
    private val host = "pc-test.tailnet-test" + ".ts" + ".net"   // a synthetic name, split so no source holds it whole

    @Test fun pairingTakesOnlyHttpsToATailnetNameAndAPortInRange() {
        val ok = SyncRules.target(host, 8443)
        assertEquals("https://$host:8443/phone/sync", ok.url)
        assertNull(ok.error)
        assertTrue(SyncRules.target("10.0.2.2", 47803).error != null)                    // release: not a tailnet name
        assertTrue(SyncRules.target("PC.tailnet" + ".ts" + ".net", 8443).error != null)    // MagicDNS names are lower case
        assertTrue(SyncRules.target("pc" + ".ts" + ".net", 8443).error != null)            // the tailnet part is missing
        assertTrue(SyncRules.target("a.b.c" + ".ts" + ".net", 8443).error != null)
        assertTrue(SyncRules.target(host + ".evil.example", 8443).error != null)
        assertTrue(SyncRules.target("http://$host", 8443).error != null)                   // a scheme is not a name
        assertTrue(SyncRules.target(host, 0).error != null)
        assertTrue(SyncRules.target(host, 65536).error != null)
        // the debug build widens it through its own hook, never the release rule
        val debug = SyncRules.target("10.0.2.2", 47803) { h, p -> if (h == "10.0.2.2") "http://$h:$p/phone/sync" else null }
        assertEquals("http://10.0.2.2:47803/phone/sync", debug.url)
    }

    @Test fun aFailedRoundWaitsDoublingFromTheRetryUpToTheInterval() {
        val c = SyncConfig(syncRetryMinutes = 5, syncIntervalMinutes = 30)
        assertEquals(listOf(5, 10, 20, 30, 30), (1..5).map { SyncRules.retryMinutes(it, c) })
    }

    private fun tracker(id: Long) = Tracker(id = id, name = "Su", type = TrackerType.INSTANT, color = 0xFF000000, icon = "water", createdAt = 1)
    private fun water(id: Long, v: Double) = InstantEntry(id = id, trackerId = 1, at = 100 + id, value = v, updatedAt = 5)
    private fun dump(at: String, entries: List<InstantEntry>) = BackupDump(exportedAt = at, trackers = listOf(tracker(2), tracker(1)), tables = BackupTables(instantEntries = entries))

    @Test fun theDigestDependsOnTheDataOnlyNotOnTheTimeOrTheOrder() {
        val a = SyncRules.digest(dump("2026-12-18T10:00", listOf(water(1, 250.0), water(2, 300.0))))
        val b = SyncRules.digest(dump("2026-12-18T11:30", listOf(water(2, 300.0), water(1, 250.0))))
        assertEquals(a, b)
        assertEquals(64, a.length)
        assertTrue(a.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(a, SyncRules.digest(dump("2026-12-18T10:00", listOf(water(1, 250.0), water(2, 301.0)))))
    }

    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun expectedBeforeComparesFieldByFieldAndNumbersByValue() {
        val row = """{"row":{"id":7,"note":"öğle yemeği","grams":471.0,"kcal":744.2,"addedBy":"user","updatedAt":12},"children":{"meal_items":[{"id":1,"position":0}]}}"""
        assertTrue(SyncRules.sameRow(obj(row), obj(row)))
        // the PC re-serializes numbers: 471.0 may come back as 471, 1e2 as 100
        assertTrue(SyncRules.sameRow(obj(row.replace("471.0", "471")), obj(row)))
        assertFalse(SyncRules.sameRow(obj(row.replace("744.2", "744.3")), obj(row)))
        assertFalse(SyncRules.sameRow(obj(row.replace("öğle yemeği", "öğle")), obj(row)))
        assertFalse(SyncRules.sameRow(obj(row.replace("\"updatedAt\":12", "\"updatedAt\":13")), obj(row)))
        assertFalse(SyncRules.sameRow(obj(row.replace("{\"id\":1,\"position\":0}", "")), obj(row)))      // a child gone
        assertFalse(SyncRules.sameRow(obj(row.replace(",\"addedBy\":\"user\"", "")), obj(row)))         // a field gone
        assertFalse(SyncRules.sameRow(obj(row.replace("471.0", "\"471.0\"")), obj(row)))                // a string is not a number
        assertTrue(SyncRules.sameRow(obj("""{"row":{"a":null},"children":{}}"""), obj("""{"row":{"a":null},"children":{}}""")))
        assertFalse(SyncRules.sameRow(obj("""{"row":{"a":null},"children":{}}"""), obj("""{"row":{"a":0},"children":{}}""")))
    }

    @Test fun theSyncNumbersAreReadWithTheirRanges() {
        val d = SyncConfig()
        assertEquals(listOf(7, 120, 60, 30, 5, 5, 50 * 1024 * 1024, 30, 60),
            listOf(d.syncDays, d.syncDebounceSeconds, d.foregroundSyncSeconds, d.syncIntervalMinutes, d.syncRetryMinutes, d.syncMaxRounds, d.syncMaxBytes,
                d.syncConnectTimeoutSeconds, d.syncReadTimeoutSeconds))
        val log = ArrayList<String>()
        val c = TrackingConfig.parse("""{"bridge":{"syncDays":3,"syncDebounceSeconds":10,"foregroundSyncSeconds":600,"syncIntervalMinutes":15,"syncRetryMinutes":60,"syncMaxRounds":2,"syncMaxBytes":1048576,"syncConnectTimeoutSeconds":5,"syncReadTimeoutSeconds":300}}""") { log += it }.sync
        assertEquals(SyncConfig(3, 10, 600, 15, 60, 2, 1048576, 5, 300), c)
        assertTrue(log.toString(), log.isEmpty())
        val bad = TrackingConfig.parse("""{"bridge":{"syncDays":0,"syncDebounceSeconds":9,"foregroundSyncSeconds":29,"syncIntervalMinutes":14,"syncRetryMinutes":61,"syncMaxRounds":0,"syncMaxBytes":1000,"syncConnectTimeoutSeconds":4,"syncReadTimeoutSeconds":301}}""") { log += it }.sync
        assertEquals(d, bad)
        assertEquals(9, log.size)
    }

    @Test fun theShippedTrackingJsonHasTheSyncNumbers() {
        val text = java.io.File("src/main/assets/tracking.json").readText()
        val log = ArrayList<String>()
        val c = TrackingConfig.parse(text) { log += it }
        assertTrue(log.toString(), log.isEmpty())
        val bridge = Json.parseToJsonElement(text).jsonObject["bridge"]!!.jsonObject
        for (k in listOf("syncDays", "syncDebounceSeconds", "foregroundSyncSeconds", "syncIntervalMinutes", "syncRetryMinutes", "syncMaxRounds", "syncMaxBytes", "phonePort", "servePort", "syncMaxOps",
                "syncConnectTimeoutSeconds", "syncReadTimeoutSeconds", "pairWaitSeconds", "pairPollSeconds"))
            assertTrue("bridge.$k", bridge.containsKey(k))
        assertEquals(SyncConfig(), c.sync)
    }
}
