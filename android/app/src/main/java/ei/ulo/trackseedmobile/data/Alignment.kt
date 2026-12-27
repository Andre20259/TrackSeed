package ei.ulo.trackseedmobile.data

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A point or direction on the ground, in metres. */
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Float) = Vec2(x * k, y * k)
    val length get() = hypot(x, y)
    val angle get() = atan2(y, x)
}

/**
 * Places the track on the real ground: a rotation by [heading] (radians, counter-clockwise seen from above) and a
 * shift. "Ground" coordinates are ARCore's world seen from above: x = world X, y = -world Z.
 */
data class Alignment(val heading: Float, val shift: Vec2) {
    fun toGround(track: Vec2) = rotate(track, heading) + shift
    fun toTrack(ground: Vec2) = rotate(ground - shift, -heading)

    /**
     * Corrects drift after seeing a marker again: the marker's place on the track goes where it is seen now. The
     * heading stays, because one marker's own rotation is too noisy to aim a whole track with.
     */
    fun seenAgain(track: Vec2, ground: Vec2) = copy(shift = ground - rotate(track, heading))

    /**
     * Corrects drift like [seenAgain], and also a part of the turn it shows since a marker at [from], [walkedM] ago.
     * shortcut: 1° of turn and 2 cm + 3% of the walk are guesses of ARCore's error; replace them with field measurements.
     */
    fun corrected(track: Vec2, ground: Vec2, from: Vec2, walkedM: Float): Alignment {
        val line = track - from
        if (line.length < 1f) return seenAgain(track, ground)
        val turn = turnTo(ground - toGround(from), rotate(line, heading)) * PI.toFloat() / 180f
        val byTurn = 0.0175f * line.length
        val byWalk = 0.02f + 0.03f * walkedM
        val part = byTurn * byTurn / (byTurn * byTurn + byWalk * byWalk)
        return copy(heading = heading + turn * part).seenAgain(track, ground)
    }

    companion object {
        /** From two markers: A fixes the position, the direction from A to B the heading. */
        fun from(trackA: Vec2, groundA: Vec2, trackB: Vec2, groundB: Vec2): Alignment {
            val heading = (groundB - groundA).angle - (trackB - trackA).angle
            return Alignment(heading, groundA - rotate(trackA, heading))
        }

        private fun rotate(v: Vec2, a: Float) = Vec2(v.x * cos(a) - v.y * sin(a), v.x * sin(a) + v.y * cos(a))
    }
}

/** Degrees to turn right (clockwise) from looking along [facing] to face [target]; from -180 up to 180. */
fun turnTo(facing: Vec2, target: Vec2): Float {
    val d = (facing.angle - target.angle) * 180f / PI.toFloat()
    return ((d + 540f) % 360f) - 180f
}
