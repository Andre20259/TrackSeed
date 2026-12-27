package ei.ulo.trackseedmobile.data

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Tracks as the TrackSeed backend sends them (see TrackSeed/shared/messages.ts).
// Positions are metres in the track's frame: x east, y north.

/**
 * [wire] is the name in the backend's JSON; [scale] is the size on the map. [baseM] and [heightM] are the real
 * cone's base width and height (Formula Student: 228 × 325 mm, big orange 285 × 505 mm).
 */
enum class ConeColor(
    val color: Color, val label: String, val wire: String,
    val scale: Float = 1f, val baseM: Float = 0.228f, val heightM: Float = 0.325f,
) {
    Blue(Color(0xFF2563EB), "Blue", "blue"),
    Yellow(Color(0xFFEAB308), "Yellow", "yellow"),
    Orange(Color(0xFFF97316), "Small orange", "orange"),
    BigOrange(Color(0xFFF97316), "Big orange", "big_orange", scale = 1.6f, baseM = 0.285f, heightM = 0.505f),
}

enum class TrackType(val label: String, val short: String) {
    Skidpad("Skidpad", "Skidpad"),
    Acceleration("Acceleration", "Accel."),
    Autocross("Autocross", "Autocross"),
    Trackdrive("Trackdrive", "Trackdrive"),
}

/** The server decides the state; see ConeState in shared/messages.ts. */
enum class ConeState(val wire: String) {
    Planned("planned"), Placed("placed"), Verified("verified"), WrongColour("wrong_colour"), Missing("missing");

    /** Something is wrong that the placer can fix. */
    val problem get() = this == Placed || this == WrongColour
}

data class Cone(
    val x: Float,
    val y: Float,
    val color: ConeColor,
    val id: Int = 0,
    val state: ConeState = ConeState.Planned,
    val offsetCm: Float? = null,
    val foundColor: ConeColor? = null,
) {
    fun samePlan(o: Cone) = x == o.x && y == o.y && color == o.color
}

data class TrackSummary(
    val id: String,
    val name: String,
    val type: TrackType,
    val coneCount: Int,
    val uploadedAt: String,
    /** Saved on this phone, so it can be used without a connection. */
    val downloaded: Boolean = false,
    val lengthM: Int? = null,
    val activeSessionId: String? = null,
) {
    val metaLine: String get() = listOfNotNull(type.label, "$coneCount cones", lengthText).joinToString(" · ")
    val lengthText: String? get() = lengthM?.let { if (it >= 1000) String.format(Locale.US, "≈ %.1f km", it / 1000.0) else "≈ $it m" }
    val uploadedDay: String get() = formatDay(uploadedAt)
}

/** Where the printed markers A and B lie on the track. Chosen in the dashboard; the defaults are the server's. */
data class Markers(val a: Vec2 = Vec2(0f, 0f), val b: Vec2 = Vec2(3f, 0f)) {
    val apart get() = (b - a).length
}

data class Track(val summary: TrackSummary, val cones: List<Cone>, val markers: Markers = Markers()) {
    fun count(color: ConeColor) = cones.count { it.color == color }
}

/** "2026-11-25T18:40:55.598Z" -> "25 Nov". Falls back to the raw text if the date is unexpected. */
fun formatDay(iso: String): String =
    runCatching { OffsetDateTime.parse(iso).format(DateTimeFormatter.ofPattern("d MMM", Locale.UK)) }.getOrDefault(iso)

/** Reads the backend's JSON. Throws [IllegalArgumentException] for anything the app does not understand. */
object TrackJson {
    fun summaries(json: String): List<TrackSummary> = JSONArray(json).objects().map(::summary)

    fun track(json: String): Track = track(JSONObject(json))

    fun track(o: JSONObject) = Track(summary(o), o.getJSONArray("cones").objects().map(::cone), markers(o))

    /** The markers of a track or saved session; copies from before the dashboard could move them have none. */
    fun markers(o: JSONObject): Markers = o.optJSONObject("markers")?.let { Markers(point(it.getJSONObject("a")), point(it.getJSONObject("b"))) } ?: Markers()

    fun write(m: Markers): JSONObject = JSONObject().put("a", write(m.a)).put("b", write(m.b))

    private fun point(o: JSONObject) = Vec2(o.getDouble("x").toFloat(), o.getDouble("y").toFloat())
    private fun write(v: Vec2) = JSONObject().put("x", v.x.toDouble()).put("y", v.y.toDouble())

    fun cone(c: JSONObject) = Cone(
        c.getDouble("x").toFloat(), c.getDouble("y").toFloat(), color(c.getString("colour")), c.getInt("id"),
        state = c.optString("state", "planned").let { s ->
            ConeState.entries.firstOrNull { it.wire == s } ?: throw IllegalArgumentException("Unknown cone state \"$s\"")
        },
        offsetCm = if (c.has("offsetCm")) c.getDouble("offsetCm").toFloat() else null,
        foundColor = if (c.has("foundColour")) color(c.getString("foundColour")) else null,
    )

    /** The inverse of [cone], for the copy kept on the phone. */
    fun write(c: Cone): JSONObject = JSONObject()
        .put("id", c.id).put("x", c.x.toDouble()).put("y", c.y.toDouble()).put("colour", c.color.wire).put("state", c.state.wire)
        .putOpt("offsetCm", c.offsetCm?.toDouble()).putOpt("foundColour", c.foundColor?.wire)

    fun type(wire: String) = TrackType.entries.firstOrNull { it.name.equals(wire, ignoreCase = true) }
        ?: throw IllegalArgumentException("Unknown track type \"$wire\"")

    private fun summary(o: JSONObject) = TrackSummary(
        id = o.getString("id"),
        name = o.getString("name"),
        type = type(o.getString("type")),
        coneCount = o.getInt("coneCount"),
        uploadedAt = o.getString("uploadedAt"),
        lengthM = if (o.has("lengthM")) o.getInt("lengthM") else null,
        activeSessionId = if (o.has("activeSessionId")) o.getString("activeSessionId") else null,
    )

    private fun color(wire: String) = ConeColor.entries.firstOrNull { it.wire == wire }
        ?: throw IllegalArgumentException("Unknown cone colour \"$wire\"")
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
