package io.github.kaptanlimonata.iz

import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log

/**
 * Plays "another app on the phone" against the release bridge provider: started with
 * `am start -n io.github.kaptanlimonata.iz.debug.test/io.github.kaptanlimonata.iz.BridgeProbeActivity`, it runs in the test APK's own process
 * and uid, tries to read and write content://io.github.kaptanlimonata.iz.bridge, and logs the outcome under tag IzBridgeProbe.
 */
class BridgeProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tag = "IzBridgeProbe"
        Log.i(tag, "uid=${android.os.Process.myUid()} DUMP held: ${checkSelfPermission("android.permission.DUMP") == PackageManager.PERMISSION_GRANTED}")
        val uri = Uri.parse("content://io.github.kaptanlimonata.iz.bridge/trackers")
        try {
            contentResolver.openInputStream(uri)?.use { Log.i(tag, "read: ALLOWED ${it.readBytes().size} bytes") }
        } catch (e: Exception) { Log.i(tag, "read: DENIED ${e.javaClass.simpleName}: ${e.message}") }
        try {
            contentResolver.openOutputStream(Uri.parse("content://io.github.kaptanlimonata.iz.bridge/apply"))?.use { it.write("{}".toByteArray()) }
            Log.i(tag, "write: ALLOWED")
        } catch (e: Exception) { Log.i(tag, "write: DENIED ${e.javaClass.simpleName}: ${e.message}") }
        finish()
    }
}
