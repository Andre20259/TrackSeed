package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.data.Alignment
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.Dataset
import ei.ulo.trackseedmobile.data.Vec2
import ei.ulo.trackseedmobile.data.turnTo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipInputStream

class AlignmentTest {
    private val a = Vec2(0f, 0f)

    private fun assertAt(x: Float, y: Float, actual: Vec2) {
        assertEquals(x, actual.x, 0.001f)
        assertEquals(y, actual.y, 0.001f)
    }

    @Test
    fun putsTheTrackWhereTheMarkersAre() {
        // B is 10 m along the track's x axis, and was seen straight "up": the track is turned 90° to the left.
        val t = Alignment.from(a, Vec2(3f, 1f), Vec2(10f, 0f), Vec2(3f, 11f))
        assertAt(3f, 1f, t.toGround(a))
        assertAt(1f, 6f, t.toGround(Vec2(5f, 2f)))
        assertAt(5f, 2f, t.toTrack(Vec2(1f, 6f)))
    }

    @Test
    fun aMeasuredDistanceSlightlyOffDoesNotStretchTheTrack() {
        val t = Alignment.from(a, a, Vec2(10f, 0f), Vec2(10.1f, 0f))
        assertAt(5f, 0f, t.toGround(Vec2(5f, 0f)))
    }

    @Test
    fun seeingAMarkerAgainMovesTheTrackWithoutTurningIt() {
        val t = Alignment.from(a, a, Vec2(10f, 0f), Vec2(0f, 10f)).seenAgain(Vec2(10f, 0f), Vec2(0.2f, 10.1f))
        assertAt(0.2f, 10.1f, t.toGround(Vec2(10f, 0f)))
        assertAt(0.2f, 0.1f, t.toGround(a))
    }

    @Test
    fun theArrowPointsTheShortWayRound() {
        assertEquals(90f, turnTo(Vec2(0f, 1f), Vec2(1f, 0f)), 0.01f)
        assertEquals(-90f, turnTo(Vec2(0f, 1f), Vec2(-1f, 0f)), 0.01f)
        assertEquals(20f, turnTo(Vec2(-1f, -0.17633f), Vec2(-1f, 0.17633f)), 0.01f) // across ±180°
    }

    @Test
    fun trainingPicturesGetAYoloLabelInTheUprightImage() {
        // In the sideways camera image (640 × 480) the cone is at the right, halfway up: upright (480 × 640), at the bottom.
        val box = Box(400f, 190f, 600f, 290f).turnedRight(480)
        assertEquals(Box(190f, 400f, 290f, 600f), box)
        assertEquals("1 0.50000 0.78125 0.20833 0.31250\n", Dataset.label(480, 640, ConeColor.Yellow, box))

        val data = Dataset(Files.createTempDirectory("dataset").toFile())
        data.add("a", byteArrayOf(1, 2), 480, 640, ConeColor.Yellow, box)
        val zip = ByteArrayOutputStream().also(data::export).toByteArray()
        val names = ZipInputStream(ByteArrayInputStream(zip)).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertEquals(listOf("classes.txt", "README.txt", "cones/a.jpg", "cones/a.txt"), names)
        assertEquals(1, data.count)
    }
}
