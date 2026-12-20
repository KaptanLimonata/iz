package io.github.kaptanlimonata.iz.sync

import java.net.HttpURLConnection
import java.net.URL

/**
 * The one place İz opens a connection (architecture/claude-bridge.md section 7, "İz'de"; criterion 3 of the release
 * check): one POST of a gzip round to the paired address, the platform's HttpsURLConnection (an http address only in
 * the debug build's emulator trial), no redirects followed, the target only from [SyncStore].
 */
class HttpsTransport(private val connectMs: Int, private val readMs: Int) : SyncTransport {
    override fun post(url: String, key: String, gzipBody: ByteArray): SyncResponse {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.requestMethod = "POST"
            c.doOutput = true
            c.useCaches = false
            c.setFixedLengthStreamingMode(gzipBody.size)
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Content-Encoding", "gzip")
            c.outputStream.use { it.write(gzipBody) }
            val code = c.responseCode
            val body = if (code == 200) c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8) else ""
            return SyncResponse(code, body)
        } finally {
            c.disconnect()
        }
    }
}
