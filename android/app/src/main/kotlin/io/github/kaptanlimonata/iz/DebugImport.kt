package io.github.kaptanlimonata.iz

import android.content.Context
import android.util.Log
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Debug-only convenience: text diaries dropped into the app's external "import" folder
 * (adb push ... /sdcard/Android/data/<pkg>/files/import/) are imported on start, then deleted.
 */
object DebugImport {
    fun run(context: Context) {
        val dir = context.getExternalFilesDir("import") ?: return
        val sleep = File(dir, "sleep.txt"); val loc = File(dir, "location.txt")
        if (!sleep.exists() && !loc.exists()) return
        val repo = context.appContainer.repository
        CoroutineScope(Dispatchers.IO).launch {
            repo.seedIfEmpty()
            val trackers = repo.allTrackers()
            if (sleep.exists()) trackers.firstOrNull { it.type == TrackerType.SLEEP }?.let {
                val r = repo.importSleepText(it.id, sleep.readText(), LocalDateTime.now(), replace = true)
                Log.i("DebugImport", "sleep: $r"); sleep.delete()
            }
            if (loc.exists()) trackers.firstOrNull { it.type == TrackerType.LOCATION }?.let {
                val r = repo.importLocationText(it.id, loc.readText(), LocalDate.now(), replace = true)
                Log.i("DebugImport", "location: $r"); loc.delete()
            }
        }
    }
}
