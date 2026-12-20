package io.github.kaptanlimonata.iz.bridge

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.relations.RelationsData
import io.github.kaptanlimonata.iz.data.status.StatusAccess
import io.github.kaptanlimonata.iz.data.status.StatusService
import io.github.kaptanlimonata.iz.sync.Sync
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException
import kotlin.concurrent.thread

/**
 * The Claude bridge's door into İz (architecture/claude-bridge.md section 1, way A): exported, guarded by
 * `android.permission.DUMP` in the manifest, and here by the caller's uid, which must be the shell's (2000): only
 * `adb shell content read|write` reaches it. Data moves only as streams: a read writes the path's JSON to a pipe,
 * a write reads the request from a pipe ([BridgeApi]). Nothing the caller sends reaches a command line.
 */
class BridgeProvider : ContentProvider() {
    private val api by lazy {
        context!!.appContainer.let { c ->
            // the bridge writes to the ready fields (a meal, a weight): they exist before its first request
            runBlocking { c.repository.ensureBuiltins() }
            BridgeApi(c.database, c.repository, status = StatusService.fromAssets(context!!, c.repository),
                relations = { RelationsData(c.repository) to StatusAccess.current(context!!) },
                pairing = Sync.pairing(context!!))
        }
    }

    override fun onCreate(): Boolean = true

    private fun checkCaller() {
        val uid = Binder.getCallingUid()
        if (uid != SHELL_UID) throw SecurityException("İz bridge: caller uid $uid is not shell")
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkCaller()
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        if (mode.startsWith("r")) {
            val text = try { runBlocking { api.read(uri) } } catch (e: Exception) {
                readEnd.close(); writeEnd.close()
                Log.w(TAG, "read ${uri.path}: ${e.message}")
                throw FileNotFoundException("${uri.path}: ${e.message}")
            }
            thread(name = "iz-bridge-read") {
                // the reader may go away mid-stream (cable out, `| head`): a broken pipe ends this read, not the app
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                } catch (e: java.io.IOException) {
                    Log.w(TAG, "read ${uri.path}: reader closed early (${e.message})")
                }
            }
            return readEnd
        }
        val path = uri.path?.trim('/') ?: ""
        BridgeApi.pendingWrites.incrementAndGet()
        thread(name = "iz-bridge-write") {
            try {
                val body = ParcelFileDescriptor.AutoCloseInputStream(readEnd).use { it.readBytes().toString(Charsets.UTF_8) }
                runBlocking { api.write(path, body) }
            } catch (e: Exception) {
                Log.w(TAG, "write $path: ${e.message}")
            } finally {
                BridgeApi.pendingWrites.decrementAndGet()
            }
        }
        return writeEnd
    }

    override fun getType(uri: Uri): String = "application/json"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? { checkCaller(); return null }
    override fun insert(uri: Uri, values: ContentValues?): Uri? { checkCaller(); throw UnsupportedOperationException("use content write") }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int { checkCaller(); throw UnsupportedOperationException("use content write") }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int { checkCaller(); throw UnsupportedOperationException("use content write") }

    companion object {
        /** android.os.Process.SHELL_UID: the uid of `adb shell`. */
        const val SHELL_UID = 2000
        private const val TAG = "IzBridge"
    }
}
