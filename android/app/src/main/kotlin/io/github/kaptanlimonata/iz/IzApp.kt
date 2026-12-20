package io.github.kaptanlimonata.iz

import android.app.Application
import android.content.Context
import android.util.Log
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.FoodCatalog
import io.github.kaptanlimonata.iz.reminders.MoodRhythmReminder
import io.github.kaptanlimonata.iz.reminders.ReminderScheduler
import io.github.kaptanlimonata.iz.sync.Sync
import io.github.kaptanlimonata.iz.tracking.HealthCollector
import io.github.kaptanlimonata.iz.tracking.PassiveCollector
import io.github.kaptanlimonata.iz.tracking.SessionCards
import io.github.kaptanlimonata.iz.tracking.SleepCard
import io.github.kaptanlimonata.iz.tracking.SleepService
import io.github.kaptanlimonata.iz.tracking.TrackingConfig
import io.github.kaptanlimonata.iz.ui.design.AndroidSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Application-wide singletons; a small hand-rolled container instead of a DI framework. */
class AppContainer(private val context: Context) {
    val database: IzDatabase by lazy { IzDatabase.build(context) }
    /**
     * The process's one sound pool: every activity plays through it, so recreating an activity loads nothing again and
     * leaves no pool to the garbage collector, whose finalizer releasing it can overrun 10 s and kill the process. Built
     * on first use (the activity), not when an alarm or the sync wakes the process; it lives until the process ends.
     */
    val sound: AndroidSound by lazy { AndroidSound(context) }
    val repository: IzRepository by lazy {
        IzRepository(database, TrackingConfig.load(context), loadCatalog(context)).also { repo ->
            // Every sleep change re-derives the mood rhythm's alarms from the current wake-up (see MoodRhythmReminder).
            MoodRhythmReminder.forApp(context, repo).attach()
            // A running sleep session keeps the sleep card service in the foreground; every sleep change re-checks it.
            SleepService.attach(context, repo)
            // every running session other than sleep has its card (tracking.md section 3)
            SessionCards.attach(context, repo)
            // every session start and end reads the screen events too (tracking.md section 5)
            PassiveCollector.attach(context, repo)
            // and Health Connect, without making the session wait on it (tracking.md section 5)
            HealthCollector.attach(context, repo)
            // the tailnet sync's rounds: after changes, while in front, in the background (claude-bridge.md section 7)
            Sync.attach(context, repo)
        }
    }
}

/** assets/foods.json (tracking.md section 1, "Yemek"); a food that fails the audit is left out and logged. */
private fun loadCatalog(context: Context): FoodCatalog {
    val text = runCatching { context.assets.open("foods.json").bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrDefault("")
    return FoodCatalog.parse(text).also { c -> c.problems.forEach { Log.w("FoodCatalog", it) } }
}

class IzApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderScheduler.ensureChannel(this)
        SleepCard.ensureChannel(this)
        SessionCards.ensureChannel(this)
        CoroutineScope(Dispatchers.IO).launch {
            // a running session whose card service was stopped (process killed) gets it back when the app opens
            SleepService.sync(this@IzApp, container.repository)
            SessionCards.sync(this@IzApp, container.repository)
            // app start: a collection round and the next collection alarm (tracking.md section 5, "Ne zaman")
            PassiveCollector.pollAndReschedule(this@IzApp)
        }
        if (BuildConfig.DEBUG) DebugImport.run(this)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as IzApp).container
