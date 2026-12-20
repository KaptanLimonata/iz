package io.github.kaptanlimonata.iz

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.kaptanlimonata.iz.reminders.ReminderScheduler
import io.github.kaptanlimonata.iz.ui.design.AndroidHaptics
import io.github.kaptanlimonata.iz.ui.design.ConstellationTheme
import io.github.kaptanlimonata.iz.ui.design.Feedback
import io.github.kaptanlimonata.iz.ui.design.SoundOut
import io.github.kaptanlimonata.iz.ui.design.UiPrefs
import io.github.kaptanlimonata.iz.ui.nav.HealthRationaleRoute
import io.github.kaptanlimonata.iz.ui.nav.IzNavHost
import io.github.kaptanlimonata.iz.ui.nav.MoodEntryRoute

/** The actions Health Connect opens İz's rationale with (Android 14 and later, older); the manifest's activity-alias entries. */
private val HEALTH_RATIONALE_ACTIONS = setOf("android.intent.action.VIEW_PERMISSION_USAGE", "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE")

class MainActivity : ComponentActivity() {
    private var deepLink by mutableStateOf<Any?>(null)
    private var deepLinkKey by mutableLongStateOf(0L)

    /** The sound this activity plays through: the process's one pool (SoundPoolLifetimeTest reads it). */
    internal lateinit var sound: SoundOut
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readDeepLink(intent)
        val prefs = UiPrefs(this)
        sound = appContainer.sound
        val feedback = Feedback(sound, AndroidHaptics(this)) { prefs.settings }
        setContent { ConstellationTheme(feedback) { IzNavHost(deepLink = deepLink, deepLinkKey = deepLinkKey) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readDeepLink(intent)
    }

    /**
     * Health Connect opens what İz reads and why; a mood notification opens a new measurement, its day and place in the
     * rhythm come from its time (tracking.md section 4).
     */
    private fun readDeepLink(intent: Intent?) {
        if (intent == null) return
        val route: Any = if (intent.action in HEALTH_RATIONALE_ACTIONS) HealthRationaleRoute
        else intent.getLongExtra(ReminderScheduler.EXTRA_TRACKER, -1L).takeIf { it > 0L }?.let { MoodEntryRoute(it) } ?: return
        deepLink = route
        deepLinkKey = System.nanoTime()
    }
}
