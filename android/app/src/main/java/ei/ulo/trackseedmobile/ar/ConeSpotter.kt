package ei.ulo.trackseedmobile.ar

import ei.ulo.trackseedmobile.data.Alignment
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.Vec2

/** Farther away than this, a small error in the image or the aim moves the measured point by many centimetres. */
private const val MAX_RANGE_M = 5f

/** A seen cone farther than this from every planned one belongs to none of them. */
private const val MAX_MATCH_M = 1f

/** The centre of a cone when the near edge of its base is at [edge], half a base closer. Null when too far to measure. */
fun coneCentre(camera: Vec2, edge: Vec2, color: ConeColor): Vec2? {
    val away = edge - camera
    return if (away.length > MAX_RANGE_M) null else if (away.length < 0.05f) edge else edge + away * (color.baseM / 2 / away.length)
}

/**
 * The camera when it took one image. [origin] and the axes are ARCore's camera pose (looking along -[zAxis]);
 * [focal] and [centre] are in pixels of the camera image, which lies on its side: the right of it is the floor.
 */
class GroundView(
    private val origin: FloatArray,
    private val xAxis: FloatArray,
    private val yAxis: FloatArray,
    private val zAxis: FloatArray,
    private val focal: FloatArray,
    private val centre: FloatArray,
    private val groundHeight: Float,
    private val alignment: Alignment,
) {
    /**
     * Where the cone in [box] stands on the track. Null when its foot is not in the picture or it is too far away.
     * shortcut: takes the lowest line of the box as the foot, so tilting the phone sideways or something in front of
     * the cone shifts it; compare the box with the cone's real size if the field test shows such errors.
     */
    fun standing(box: Box, width: Int, height: Int, color: ConeColor): Vec2? {
        if (box.right > width - EDGE || box.top < EDGE || box.bottom > height - EDGE) return null
        val x = (box.right - centre[0]) / focal[0]
        val y = -((box.top + box.bottom) / 2 - centre[1]) / focal[1]
        val ray = FloatArray(3) { xAxis[it] * x + yAxis[it] * y - zAxis[it] }
        if (ray[1] > -0.05f) return null // at the horizon or above it
        val t = (groundHeight - origin[1]) / ray[1]
        if (t <= 0) return null
        val edge = Vec2(origin[0] + ray[0] * t, -(origin[2] + ray[2] * t))
        return coneCentre(alignment.toTrack(Vec2(origin[0], -origin[2])), alignment.toTrack(edge), color)
    }

    private companion object {
        const val EDGE = 4 // pixels; a box this close to the border is probably cut off
    }
}

/** What stands at the place of one planned cone, according to the last few images together. */
data class Spot(val color: ConeColor, val confidence: Float, val at: Vec2)

/** Tells which planned cone each seen cone is, and combines several images into one steady measurement. */
class ConeSpotter {
    private class Sample(val time: Long, val color: ConeColor, val score: Float, val at: Vec2)

    private val samples = mutableMapOf<Int, List<Sample>>()

    /** Adds the cones of one image, taken at [time] (ns), and gives them back with their [Detection.coneId]. */
    fun add(seen: List<Detection>, plan: List<Cone>, time: Long): List<Detection> {
        val ids = arrayOfNulls<Int>(seen.size)
        // The closest pairs first, and each planned cone only once: cones at the start line stand close together.
        seen.indices.flatMap { i -> seen[i].at?.let { at -> plan.map { Triple(i, it.id, (Vec2(it.x, it.y) - at).length) } }.orEmpty() }
            .filter { it.third <= MAX_MATCH_M }.sortedBy { it.third }
            .forEach { (i, id, _) -> if (ids[i] == null && id !in ids) ids[i] = id }
        val named = seen.mapIndexed { i, d -> d.copy(coneId = ids[i]) }
        named.forEach { d ->
            if (d.coneId != null && d.at != null) samples[d.coneId] = (samples[d.coneId].orEmpty() + Sample(time, d.color, d.score, d.at)).takeLast(IMAGES)
        }
        samples.entries.removeIf { time - it.value.last().time > MAX_AGE_NS }
        return named
    }

    /** The planned cones where a cone stands still, by id. One being carried or put down is not here yet. */
    fun steady(): Map<Int, Spot> = buildMap {
        samples.forEach { (id, all) ->
            val middle = Vec2(all.map { it.at.x }.sorted()[all.size / 2], all.map { it.at.y }.sorted()[all.size / 2])
            if (all.count { (it.at - middle).length <= SPREAD_M } < NEEDED) return@forEach
            val (color, votes) = all.groupBy { it.color }.maxBy { (_, v) -> v.sumOf { it.score.toDouble() } }
            put(id, Spot(color, votes.map { it.score }.average().toFloat(), middle))
        }
    }

    private companion object {
        const val IMAGES = 5
        const val NEEDED = 3
        const val SPREAD_M = 0.1f
        const val MAX_AGE_NS = 2_000_000_000L
    }
}
