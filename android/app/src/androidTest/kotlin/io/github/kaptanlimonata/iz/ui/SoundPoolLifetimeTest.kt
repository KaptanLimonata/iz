package io.github.kaptanlimonata.iz.ui

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.MainActivity
import io.github.kaptanlimonata.iz.ui.design.SoundOut
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * İz's sound pool lives once per process: a pool left to the garbage collector is released by its finalizer,
 * and a finalizer that takes over 10 s kills the process (`SoundPool.finalize() timed out`).
 * Recreating the activity (rotation, theme, every screen test's launch) keeps the one pool and loads no sounds again.
 */
@RunWith(AndroidJUnit4::class)
class SoundPoolLifetimeTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun recreating_the_activity_keeps_one_sound_pool() {
        PermissionCatalog.markFirstLaunchDone(ctx)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val seen = mutableListOf<SoundOut>()
            scenario.onActivity { seen += it.sound }
            repeat(3) {
                scenario.recreate()
                scenario.onActivity { seen += it.sound }
            }
            assertEquals(4, seen.size)
            seen.forEach { assertSame("every activity plays through the process's one pool", seen[0], it) }
        }
        // a second launch of the activity, as each screen test does, still finds the same pool
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var again: SoundOut? = null
            scenario.onActivity { again = it.sound }
            ActivityScenario.launch(MainActivity::class.java).use { second ->
                second.onActivity { assertSame(again, it.sound) }
            }
        }
    }
}
