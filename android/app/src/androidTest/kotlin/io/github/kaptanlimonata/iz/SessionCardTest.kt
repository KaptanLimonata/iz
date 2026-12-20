package io.github.kaptanlimonata.iz

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.tracking.SessionCards
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * One card per running session other than sleep (architecture/tracking.md section 3): two sessions, two
 * cards; a card swiped away comes back; its button ends the session; an ended session's card goes.
 */
@RunWith(AndroidJUnit4::class)
class SessionCardTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo: IzRepository get() = ctx.appContainer.repository
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private suspend fun id(key: String) = repo.allTrackers().single { it.builtinKey == key }.id
    private fun now(): LocalDateTime = LocalDateTime.now().withSecond(0).withNano(0)
    private fun cards(): Map<Int, String> = nm.activeNotifications.filter { it.tag == SessionCards.TAG }
        .associate { it.id to it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString() }

    private fun waitFor(what: String, timeoutMs: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(100) }
        throw AssertionError("timed out: $what")
    }

    private suspend fun clear() {
        for (k in listOf("reading", "work", "shower")) repo.getTracker(id(k))?.let { repo.clearRecords(it) }
    }

    @Before fun setUp(): Unit = runBlocking {
        if (Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        repo.seedIfEmpty(); repo.ensureBuiltins()
        clear()
        waitFor("no cards before the test") { cards().isEmpty() }
    }

    @After fun tearDown(): Unit = runBlocking {
        clear()
        device.pressHome()
    }

    @Test fun twoSessionsShowTwoCardsAndEndingOneRemovesIt(): Unit = runBlocking {
        repo.startSession(id("work"), now().minusMinutes(30))
        repo.startSession(id("reading"), now().minusMinutes(10))
        waitFor("two cards") { cards().size == 2 }
        assertEquals(setOf(id("work").toInt(), id("reading").toInt()), cards().keys)
        repo.endSession(id("work"), now())
        val reading = id("reading").toInt()
        waitFor("work's card goes") { cards().keys == setOf(reading) }
    }

    /** Editing a session record on the field's page re-syncs the cards like starting and ending do. */
    @Test fun deletingOrClosingARunningSessionOnItsPageRemovesItsCard(): Unit = runBlocking {
        val reading = id("reading")
        repo.startSession(reading, now().minusMinutes(10))
        waitFor("reading's card") { cards().keys == setOf(reading.toInt()) }
        val s = repo.getSleeps(reading).single()
        repo.deleteSession(s.id)
        waitFor("deleting the running session takes its card") { cards().isEmpty() }
        repo.startSession(reading, now().minusMinutes(5))
        waitFor("a new card") { cards().keys == setOf(reading.toInt()) }
        val again = repo.getSleeps(reading).single()
        repo.updateSession(again.id, again.bedAt, now(), "")
        waitFor("closing it on its page takes its card") { cards().isEmpty() }
    }

    @Test fun aSwipedCardComesBack(): Unit = runBlocking {
        repo.startSession(id("shower"), now().minusMinutes(5))
        waitFor("card posted") { cards().size == 1 }
        device.openNotification()
        val title = device.wait(Until.findObject(By.text(cards().values.single())), 5000)
        assertNotNull("card visible in the shade", title)
        val b = title.visibleBounds
        device.swipe(b.left + 10, b.centerY(), device.displayWidth - 10, b.centerY(), 20)
        Thread.sleep(1500)
        waitFor("card shown again after the swipe") { cards().size == 1 }
    }

    @Test fun theCardButtonEndsTheSession(): Unit = runBlocking {
        repo.startSession(id("reading"), now().minusMinutes(20))
        waitFor("card posted") { cards().size == 1 }
        device.openNotification()
        // a silent card under other notifications is shown collapsed, without its button: a swipe down on it expands it
        if (device.wait(Until.findObject(By.text(SessionCards.END_LABEL)), 2000) == null) {
            val title = device.wait(Until.findObject(By.text(cards().values.single())), 5000)
            assertNotNull("card visible in the shade", title)
            val b = title.visibleBounds
            device.swipe(b.centerX(), b.centerY(), b.centerX(), b.centerY() + 400, 20)
        }
        val end = device.wait(Until.findObject(By.text(SessionCards.END_LABEL)), 5000)
            ?: device.wait(Until.findObject(By.text(SessionCards.END_LABEL.uppercase())), 2000)
        assertNotNull("end button visible", end)
        end.click()
        waitFor("session ended") { runBlocking { repo.runningSessions(now()).none { it.first.builtinKey == "reading" } } }
        waitFor("card removed") { cards().isEmpty() }
    }

    @Test fun aCardGoesWhenItsSessionPassesItsOpenLimit(): Unit = runBlocking {
        // a shower started 6 hours less a minute ago (openLimitHours.default = 6): it stops running in about a minute
        repo.startSession(id("shower"), now().minusHours(6).plusMinutes(1))
        waitFor("card posted") { cards().size == 1 }
        waitFor("card removed at the open limit", timeoutMs = 150_000) { cards().isEmpty() }
    }
}
