package io.github.kaptanlimonata.iz.tracking

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * "Fiziksel aktivite" (ACTIVITY_RECOGNITION) for the wake-up step detector (architecture/tracking.md section 5):
 * asked in the permissions flow (`ui/settings/Permissions.kt`); without it night motion goes on with
 * significant motion only. Below Android 10 the step detector needs no runtime permission.
 */
object ActivityPermission {
    fun stepsAllowed(sdk: Int, granted: Boolean): Boolean = sdk < 29 || granted

    fun granted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 29 || context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun stepsAllowed(context: Context): Boolean = stepsAllowed(Build.VERSION.SDK_INT, granted(context))
}
