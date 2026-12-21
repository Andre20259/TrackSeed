package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.ar.Fit
import ei.ulo.trackseedmobile.ar.readDetections
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.ConeColor
import org.junit.Assert.assertEquals
import org.junit.Test

class ConeDetectorTest {
    // A 1280 x 960 picture is halved to 640 x 480, with an 80 px bar above and below.
    private val fit = Fit(1280, 960)

    @Test
    fun boxesAreInPixelsOfThePicture() {
        val cone = readDetections(floatArrayOf(100f, 180f, 120f, 210f, 0.9f, 1f), fit).single()
        assertEquals(ConeColor.Yellow, cone.color)
        assertEquals(Box(200f, 200f, 240f, 260f), cone.box)
    }

    @Test
    fun unsureRowsAndASecondColourForOneConeAreDropped() {
        val rows = floatArrayOf(
            100f, 180f, 120f, 210f, 0.5f, 2f, // the same cone as the next row, but less sure
            100f, 180f, 120f, 212f, 0.8f, 3f,
            300f, 180f, 320f, 210f, 0.7f, 0f,
            400f, 180f, 420f, 210f, 0.1f, 0f, // too unsure
        )
        assertEquals(listOf(ConeColor.BigOrange, ConeColor.Blue), readDetections(rows, fit).map { it.color })
    }

    @Test
    fun turningABoxLeftUndoesTurningItRight() {
        val box = Box(10f, 20f, 30f, 60f)
        assertEquals(box, box.turnedRight(480).turnedLeft(480))
    }
}
