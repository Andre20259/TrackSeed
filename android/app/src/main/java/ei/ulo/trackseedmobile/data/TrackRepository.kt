package ei.ulo.trackseedmobile.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Tracks from the TrackSeed backend, plus copies saved on the phone so a track can be set out without a
 * connection (R3). shortcut: one JSON file per downloaded track; move to Room when placements are stored too.
 */
class TrackRepository(context: Context) {
    private val prefs = context.getSharedPreferences("trackseed", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "tracks").apply { mkdirs() }

    /** Backend address, changed in Settings. */
    var serverUrl: String
        get() = prefs.getString("server", null) ?: DEFAULT_SERVER
        set(value) = prefs.edit { putString("server", value.trim().trimEnd('/')) }

    data class TrackList(val tracks: List<TrackSummary>, val offlineReason: String? = null)

    /** The team's tracks; without a connection, the ones downloaded on this phone. */
    suspend fun list(): TrackList = withContext(Dispatchers.IO) {
        try {
            TrackList(TrackJson.summaries(get("/api/tracks")).map { it.copy(downloaded = file(it.id).exists()) })
        } catch (e: Exception) {
            TrackList(downloaded().map { it.summary }, offlineReason = message(e))
        }
    }

    data class Opened(val track: Track, val offlineReason: String? = null)

    /** The latest version from the server (also refreshing a downloaded copy), or the downloaded copy if offline. */
    suspend fun open(id: String): Opened = withContext(Dispatchers.IO) {
        try {
            val text = get("/api/tracks/${URLEncoder.encode(id, "UTF-8")}")
            val track = TrackJson.track(text)
            if (file(id).exists()) file(id).writeText(text)
            Opened(track.withDownloaded())
        } catch (e: Exception) {
            val copy = downloaded(id) ?: throw IOException(message(e), e)
            Opened(copy, offlineReason = message(e))
        }
    }

    suspend fun download(id: String): Track = withContext(Dispatchers.IO) {
        val text = get("/api/tracks/${URLEncoder.encode(id, "UTF-8")}")
        val track = TrackJson.track(text) // only save what the app can read
        file(id).writeText(text)
        track.withDownloaded()
    }

    fun removeDownload(id: String) {
        file(id).delete()
    }

    /** Tracks saved on this phone, newest first. */
    fun downloaded(): List<Track> =
        dir.listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { f -> runCatching { TrackJson.track(f.readText()).withDownloaded() }.getOrNull() }
            .sortedByDescending { it.summary.uploadedAt }

    fun downloaded(id: String): Track? =
        file(id).takeIf { it.exists() }?.let { f -> runCatching { TrackJson.track(f.readText()).withDownloaded() }.getOrNull() }

    fun downloadedBytes(): Long = dir.listFiles().orEmpty().sumOf { it.length() }

    private fun Track.withDownloaded() = copy(summary = summary.copy(downloaded = file(summary.id).exists()))

    // Track ids come from the server; keep only safe characters in the file name.
    private fun file(id: String) = File(dir, id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    private fun get(path: String): String {
        val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 5_000
        conn.readTimeout = 10_000
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val body = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                val msg = Regex("\"message\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
                throw IOException(msg ?: "The server answered $code")
            }
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }

    private fun message(e: Exception): String {
        android.util.Log.w("TrackSeed", "Request to $serverUrl failed", e) // details in logcat
        return when (e) {
            is java.net.ConnectException, is java.net.SocketTimeoutException, is java.net.UnknownHostException ->
                "Can't reach the server at $serverUrl"
            else -> e.message ?: e.toString()
        }
    }

    companion object {
        // Reaches the PC through "adb reverse tcp:3000 tcp:3000", on the emulator and on a USB phone.
        // (The emulator's 10.0.2.2 alias timed out on the Pixel 9 emulator image.)
        const val DEFAULT_SERVER = "http://127.0.0.1:3000"
    }
}
