package ei.ulo.trackseedmobile.data

import org.json.JSONArray
import org.json.JSONObject

/** The team's cars, by the names the car classifier gives them. A new car has to be added here too. */
val CARS = listOf("T26", "T24", "T14", "T06")

/** A session as the backend reports it. [cones] is empty in the list. */
data class Session(
    val id: String,
    val trackName: String,
    val trackType: TrackType,
    val placer: String,
    val car: String,
    val notes: String,
    val toleranceCm: Double,
    val startedAt: String,
    /** null while the session is active. */
    val setupMin: Int?,
    val coneCount: Int,
    val placed: Int,
    val verified: Int,
    val corrected: Int,
    val wrongColour: Int,
    val missing: Int,
    val medianOffsetCm: Double?,
    val maxOffsetCm: Double?,
    val cones: List<Cone>,
)

object SessionJson {
    fun list(json: String): List<Session> = JSONArray(json).objects().map(::session)
    fun session(json: String): Session = session(JSONObject(json))

    private fun session(o: JSONObject) = Session(
        id = o.getString("id"),
        trackName = o.getString("trackName"),
        trackType = TrackJson.type(o.getString("trackType")),
        placer = o.getString("placer"),
        car = o.getString("car"),
        notes = o.getString("notes"),
        toleranceCm = o.getDouble("toleranceCm"),
        startedAt = o.getString("startedAt"),
        setupMin = if (o.isNull("setupMin")) null else o.getInt("setupMin"),
        coneCount = o.getInt("coneCount"),
        placed = o.getInt("conesPlaced"),
        verified = o.getInt("conesVerified"),
        corrected = o.getInt("conesCorrected"),
        wrongColour = o.getInt("wrongColour"),
        missing = o.getInt("missing"),
        medianOffsetCm = if (o.isNull("medianOffsetCm")) null else o.getDouble("medianOffsetCm"),
        maxOffsetCm = if (o.isNull("maxOffsetCm")) null else o.getDouble("maxOffsetCm"),
        cones = o.optJSONArray("cones")?.objects().orEmpty().map(TrackJson::cone),
    )
}
