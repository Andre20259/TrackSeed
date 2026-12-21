package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.ar.ConeSpotter
import ei.ulo.trackseedmobile.ar.Detection
import ei.ulo.trackseedmobile.ar.GroundView
import ei.ulo.trackseedmobile.data.Alignment
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ConeSpotterTest {
    // A phone held upright 1.5 m above the ground (which is at -1), looking along world -Z and 30° down. Its sensor
    // lies on its side: the image's right (x axis) points to the bottom of the screen, its top (y axis) to the right.
    private val tilt = (PI / 6).toFloat()
    private val origin = floatArrayOf(2f, 0.5f, 3f)
    private val xAxis = floatArrayOf(0f, -cos(tilt), sin(tilt))
    private val yAxis = floatArrayOf(1f, 0f, 0f)
    private val zAxis = floatArrayOf(0f, sin(tilt), cos(tilt))
    private val alignment = Alignment(0.7f, Vec2(5f, -2f))
    private val view = GroundView(origin, xAxis, yAxis, zAxis, floatArrayOf(500f, 500f), floatArrayOf(320f, 240f), -1f, alignment)

    /** The pixel of a point in the world, computed the other way around. */
    private fun pixel(vararg world: Float): Vec2 {
        fun along(axis: FloatArray) = (0..2).sumOf { ((world[it] - origin[it]) * axis[it]).toDouble() }.toFloat()
        return Vec2(320 - 500 * along(xAxis) / along(zAxis), 240 + 500 * along(yAxis) / along(zAxis))
    }

    /** The box of a cone whose near edge is [ahead] metres in front of the phone and [side] to the right. */
    private fun box(ahead: Float, side: Float): Box {
        val foot = pixel(2 + side, -1f, 3 - ahead)
        return Box(foot.x - 60, foot.y - 20, foot.x, foot.y + 20)
    }

    @Test
    fun aConeIsMeasuredWhereItStands() {
        val at = view.standing(box(3f, 0f), 640, 480, ConeColor.Blue)!!
        val truth = alignment.toTrack(Vec2(2f, -3f + 3f + 0.114f))
        assertEquals(0f, (at - truth).length, 0.001f)
        // To the right of the middle, "half a base further" is along the line of sight.
        val aside = view.standing(box(3f, 0.6f), 640, 480, ConeColor.Blue)!!
        val edge = Vec2(0.6f, 3f)
        assertEquals(0f, (aside - alignment.toTrack(Vec2(2f, -3f) + edge * (1 + 0.114f / edge.length))).length, 0.001f)
    }

    @Test
    fun conesCutOffOrTooFarAwayAreNotMeasured() {
        assertNull(view.standing(Box(500f, 200f, 640f, 260f), 640, 480, ConeColor.Blue))
        assertNull(view.standing(Box(300f, 0f, 400f, 40f), 640, 480, ConeColor.Blue))
        assertNull(view.standing(box(6f, 0f), 640, 480, ConeColor.Blue))
        assertNull(view.standing(Box(0f, 200f, 10f, 240f), 640, 480, ConeColor.Blue)) // above the horizon
    }

    private val plan = listOf(Cone(0f, 0f, ConeColor.Blue, 1), Cone(0.6f, 0f, ConeColor.Yellow, 2))
    private fun seen(x: Float, color: ConeColor = ConeColor.Blue, score: Float = 0.8f) = Detection(color, score, Box(0f, 0f, 1f, 1f), Vec2(x, 0f))
    private val step = 200_000_000L

    @Test
    fun eachPlannedConeIsMatchedOnceClosestFirst() {
        val out = ConeSpotter().add(listOf(seen(0.35f), seen(0.55f), seen(5f), seen(0f).copy(at = null)), plan, 0)
        assertEquals(listOf(1, 2, null, null), out.map { it.coneId })
    }

    @Test
    fun severalImagesTogetherGiveOneMeasurement() {
        val spotter = ConeSpotter()
        spotter.add(listOf(seen(0.05f)), plan, 0)
        spotter.add(listOf(seen(0.06f, ConeColor.Yellow, 0.5f)), plan, step)
        assertTrue(spotter.steady().isEmpty())
        spotter.add(listOf(seen(0.07f)), plan, 2 * step)
        spotter.add(listOf(seen(0.29f)), plan, 3 * step) // one bad image
        val spot = spotter.steady().getValue(1)
        assertEquals(ConeColor.Blue, spot.color)
        assertEquals(0.07f, spot.at.x, 0.001f)
        spotter.add(emptyList(), plan, 20 * step)
        assertTrue(spotter.steady().isEmpty())
    }

    @Test
    fun aConeBeingCarriedIsNotMeasured() {
        val spotter = ConeSpotter()
        listOf(-0.9f, -0.7f, -0.5f, -0.3f, -0.1f).forEachIndexed { i, x -> spotter.add(listOf(seen(x)), plan, i * step) }
        assertTrue(spotter.steady().isEmpty())
    }
}
