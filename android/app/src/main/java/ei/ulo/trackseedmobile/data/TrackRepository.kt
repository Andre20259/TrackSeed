package ei.ulo.trackseedmobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Tracks from the TrackSeed backend, plus copies saved on the phone so a track can be set out without a
 * connection (R3). One JSON file per downloaded track.
 */
class TrackRepository(private val dir: File, private val api: Api) {
    init { dir.mkdirs() }

    data class TrackList(val tracks: List<TrackSummary>, val offlineReason: String? = null)

    /** The team's tracks; without a connection, the ones downloaded on this phone. */
    suspend fun list(): TrackList = withContext(Dispatchers.IO) {
        try {
            TrackList(TrackJson.summaries(api.get("/api/tracks")).map { it.copy(downloaded = file(it.id).exists()) })
        } catch (e: Exception) {
            TrackList(downloaded().map { it.summary }, offlineReason = message(e))
        }
    }

    data class Opened(val track: Track, val offlineReason: String? = null)

    /** The latest version from the server (also refreshing a downloaded copy), or the downloaded copy if offline. */
    suspend fun open(id: String): Opened = withContext(Dispatchers.IO) {
        try {
            val text = api.get("/api/tracks/${Api.segment(id)}")
            val track = TrackJson.track(text)
            if (file(id).exists()) file(id).writeText(text)
            Opened(track.withDownloaded())
        } catch (e: Exception) {
            val copy = downloaded(id) ?: throw IOException(message(e), e)
            Opened(copy, offlineReason = message(e))
        }
    }

    suspend fun download(id: String): Track = withContext(Dispatchers.IO) {
        val text = api.get("/api/tracks/${Api.segment(id)}")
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

    suspend fun sessions(): List<Session> = SessionJson.list(api.get("/api/sessions"))
    suspend fun session(id: String): Session = SessionJson.session(api.get("/api/sessions/${Api.segment(id)}"))
    suspend fun saveNotes(id: String, notes: String): Session =
        SessionJson.session(api.patch("/api/sessions/${Api.segment(id)}", JSONObject().put("notes", notes)))
    suspend fun deleteSession(id: String) {
        api.delete("/api/sessions/${Api.segment(id)}")
    }

    private fun Track.withDownloaded() = copy(summary = summary.copy(downloaded = file(summary.id).exists()))

    // Track ids come from the server; keep only safe characters in the file name.
    private fun file(id: String) = File(dir, id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    private fun message(e: Exception): String {
        android.util.Log.w("TrackSeed", "Request failed", e) // details in logcat
        return e.message ?: e.toString()
    }
}
