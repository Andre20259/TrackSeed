package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.ar.Marker
import ei.ulo.trackseedmobile.ar.MarkerMap
import ei.ulo.trackseedmobile.ar.MarkerNote.Result
import ei.ulo.trackseedmobile.ar.Seen
import ei.ulo.trackseedmobile.ar.heading
import ei.ulo.trackseedmobile.ar.steady
import ei.ulo.trackseedmobile.ar.turnedPose
import ei.ulo.trackseedmobile.data.Alignment
import ei.ulo.trackseedmobile.data.Markers
import ei.ulo.trackseedmobile.data.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI

class MarkerMapTest {
    private val start = Alignment(0.5f, Vec2(2f, 1f))
    private val map = MarkerMap(Markers())

    private fun assertAt(expected: Vec2, actual: Vec2) = assertEquals(0f, (actual - expected).length, 0.001f)

    @Test
    fun anExtraMarkerIsRememberedAndLaterCorrectsTheDrift() {
        val c = start.toGround(Vec2(4f, 5f))
        val (same, saved) = map.look(Marker.C, c, start, 3f, lost = false, force = false)
        assertEquals(start, same)
        assertEquals(Result.Saved, saved.result)
        // ARCore drifted 30 cm: the same marker now seems to lie elsewhere, and the track goes with it.
        val drift = Vec2(0.3f, 0f)
        val (new, note) = map.look(Marker.C, c + drift, start, 12f, lost = false, force = false)
        assertEquals(Result.Corrected, note.result)
        assertEquals(0.3f, note.meters, 0.001f)
        assertAt(start.toGround(Vec2(1f, 1f)) + drift, new!!.toGround(Vec2(1f, 1f)))
    }

    @Test
    fun anExtraMarkerIsNotRememberedWhenThePositionIsUncertain() {
        assertNull(map.look(Marker.C, Vec2(1f, 1f), start, 11f, lost = false, force = false).first)
        assertNull(map.look(Marker.C, Vec2(1f, 1f), start, 1f, lost = true, force = false).first)
        assertNull(map.place(Marker.C))
    }

    @Test
    fun aMarkerThatWasMovedIsOnlyUsedWhenAsked() {
        val b = start.toGround(Vec2(3f, 0f)) + Vec2(0f, 1.5f)
        assertEquals(Result.TooFarOff, map.look(Marker.B, b, start, 5f, lost = false, force = false).second.result)
        assertAt(b, map.look(Marker.B, b, start, 5f, lost = false, force = true).first!!.toGround(Vec2(3f, 0f)))
    }

    @Test
    fun measuringNoiseDoesNotMoveTheTrack() =
        assertEquals(start, map.look(Marker.A, start.shift + Vec2(0.01f, 0f), start, 5f, lost = false, force = false).first)

    @Test
    fun aFarMarkerAlsoTurnsTheTrackBackPartly() {
        // ARCore turned by 2° between two markers 20 m apart, after a short walk.
        val truth = Alignment(0.5f + (2 * PI / 180).toFloat(), Vec2(2f, 1f))
        val far = Vec2(20f, 0f)
        val new = start.corrected(far, truth.toGround(far), Vec2(0f, 0f), 20f)
        assertAt(truth.toGround(far), new.toGround(far))
        val fixed = (new.heading - start.heading) / (truth.heading - start.heading)
        assertEquals(0.24f, fixed, 0.03f)
        // Markers close together say nothing useful about the turn.
        assertEquals(start.heading, start.corrected(Vec2(0.5f, 0f), Vec2(2f, 2f), Vec2(0f, 0f), 1f).heading, 0f)
    }

    @Test
    fun theAnchorTurnsLikeTheTrack() {
        for (heading in listOf(0.5f, -2.9f, 3f)) {
            val track = Alignment(heading, Vec2(0f, 0f))
            val pose = turnedPose(Vec2(2f, 1f), 0f, heading)
            val p = pose.transformPoint(floatArrayOf(4f, 0f, -5f)) // the point (4, 5) seen from the anchor
            assertAt(track.toGround(Vec2(4f, 5f)) + Vec2(2f, 1f), Vec2(p[0], -p[2]))
            assertEquals(heading, pose.heading(), 0.001f)
        }
    }

    @Test
    fun looksThatDoNotAgreeAreNotUsed() {
        val still = List(15) { Seen(Vec2(1f + it % 3 * 0.005f, 2f), 0f) }
        assertAt(Vec2(1.005f, 2f), steady(still)!!.at)
        assertAt(Vec2(1.005f, 2f), steady(still.dropLast(1) + Seen(Vec2(9f, 9f), 0f))!!.at) // one bad frame
        assertNull(steady(List(15) { Seen(Vec2(1f + it * 0.01f, 2f), 0f) }))
    }
}
