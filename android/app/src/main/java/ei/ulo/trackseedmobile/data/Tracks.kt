package ei.ulo.trackseedmobile.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Tracks as the TrackSeed backend sends them (see TrackSeed/shared/messages.ts).
// Positions are metres in the track's frame: origin at marker A, x east, y north.

data class TrackSummary(
    val id: String,
    val name: String,
    val type: TrackType,
    val coneCount: Int,
    val uploadedAt: String,
    /** Saved on this phone, so it can be used without a connection. */
    val downloaded: Boolean = false,
) {
    val metaLine: String get() = "${type.label} · $coneCount cones"
    val uploadedDay: String get() = formatDay(uploadedAt)
}

data class Track(val summary: TrackSummary, val cones: List<Cone>) {
    fun count(color: ConeColor) = cones.count { it.color == color }
}

/** "2026-11-25T18:40:55.598Z" -> "25 Nov". Falls back to the raw text if the date is unexpected. */
fun formatDay(iso: String): String =
    runCatching { OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("d MMM", Locale.UK)) }.getOrDefault(iso)

/** Reads the backend's JSON. Throws [IllegalArgumentException] for anything the app does not understand. */
object TrackJson {
    fun summaries(json: String): List<TrackSummary> {
        val arr = JSONArray(json)
        return List(arr.length()) { summary(arr.getJSONObject(it)) }
    }

    fun track(json: String): Track {
        val o = JSONObject(json)
        val arr = o.getJSONArray("cones")
        val cones = List(arr.length()) { i ->
            val c = arr.getJSONObject(i)
            Cone(c.getDouble("x").toFloat(), c.getDouble("y").toFloat(), color(c.getString("colour")), c.getInt("id"))
        }
        return Track(summary(o), cones)
    }

    private fun summary(o: JSONObject) = TrackSummary(
        id = o.getString("id"),
        name = o.getString("name"),
        type = TrackType.entries.firstOrNull { it.name.equals(o.getString("type"), ignoreCase = true) }
            ?: throw IllegalArgumentException("Unknown track type \"${o.getString("type")}\""),
        coneCount = o.getInt("coneCount"),
        uploadedAt = o.getString("uploadedAt"),
    )

    private fun color(wire: String) = ConeColor.entries.firstOrNull { it.wire == wire }
        ?: throw IllegalArgumentException("Unknown cone colour \"$wire\"")
}
