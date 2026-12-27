package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.Markers
import ei.ulo.trackseedmobile.data.TrackJson
import ei.ulo.trackseedmobile.data.TrackType
import ei.ulo.trackseedmobile.data.Vec2
import ei.ulo.trackseedmobile.data.formatDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.json.JSONObject

/** The JSON below has the shape the TrackSeed backend sends (GET /api/tracks and /api/tracks/:id). */
class TrackJsonTest {
    private val track = """
        {"id":"acceleration2-1f3a","name":"acceleration2","type":"acceleration","coneCount":3,
         "uploadedAt":"2026-11-27T17:52:10.123Z",
         "cones":[{"id":1,"x":-0.3,"y":1.9,"colour":"big_orange","state":"planned"},
                  {"id":2,"x":5,"y":1.9,"colour":"blue","state":"planned"},
                  {"id":7,"x":80,"y":-1.9,"colour":"orange","state":"planned"}]}
    """.trimIndent()

    @Test
    fun readsATrackWithItsCones() {
        val t = TrackJson.track(track)
        assertEquals("acceleration2", t.summary.name)
        assertEquals(TrackType.Acceleration, t.summary.type)
        assertEquals(listOf(1, 2, 7), t.cones.map { it.id })
        assertEquals(ConeColor.BigOrange, t.cones[0].color)
        assertEquals(ConeColor.Orange, t.cones[2].color)
        assertEquals(-0.3f, t.cones[0].x)
        assertEquals(1, t.count(ConeColor.BigOrange))
    }

    @Test
    fun readsTheMarkersAndUsesTheDefaultsInOldCopies() {
        assertEquals(Markers(Vec2(0f, 0f), Vec2(3f, 0f)), TrackJson.track(track).markers)
        val moved = Markers(Vec2(1f, 2f), Vec2(11f, 2.5f))
        val sent = track.dropLast(1) + ""","markers":{"a":{"x":1,"y":2},"b":{"x":11,"y":2.5}}}"""
        assertEquals(moved, TrackJson.track(sent).markers)
        assertEquals(moved, TrackJson.markers(JSONObject().put("markers", TrackJson.write(moved))))
    }

    @Test
    fun readsTheTrackList() {
        val list = TrackJson.summaries(
            """[{"id":"a","name":"A","type":"skidpad","coneCount":64,"uploadedAt":"2026-11-25T18:40:55.598Z"}]""",
        )
        assertEquals(1, list.size)
        assertEquals("Skidpad · 64 cones", list[0].metaLine)
        assertEquals("25 Nov", list[0].uploadedDay)
    }

    @Test
    fun rejectsColoursAndTypesItDoesNotKnow() {
        assertThrows(IllegalArgumentException::class.java) { TrackJson.track(track.replace("\"blue\"", "\"red\"")) }
        assertThrows(IllegalArgumentException::class.java) { TrackJson.track(track.replace("\"acceleration\",", "\"drag\",")) }
    }

    @Test
    fun keepsAnUnexpectedDateAsText() {
        assertEquals("yesterday", formatDay("yesterday"))
    }
}
