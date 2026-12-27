package ei.ulo.trackseedmobile

import ei.ulo.trackseedmobile.data.Api
import ei.ulo.trackseedmobile.data.ConeCheck
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.LiveSession
import ei.ulo.trackseedmobile.data.Markers
import ei.ulo.trackseedmobile.data.SessionJson
import ei.ulo.trackseedmobile.data.TrackJson
import ei.ulo.trackseedmobile.data.Vec2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.time.Instant

/**
 * The phone's session and its offline queue. The last tests need a running backend without a database:
 * `npm start` in backend/ without DATABASE_URL, then TRACKSEED_TEST_SERVER=http://127.0.0.1:3000 ./gradlew testDebugUnitTest
 */
class LiveSessionTest {
    private val dir = Files.createTempDirectory("session").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = System.getenv("TRACKSEED_TEST_SERVER")
    private var address = NOWHERE
    private fun phone() = LiveSession(dir, Api({ address }, { "" }))

    @After
    fun stop() = scope.cancel()

    private val track = TrackJson.track(
        """{"id":"t1","name":"T","type":"acceleration","coneCount":2,"uploadedAt":"2026-12-15T10:00:00Z",
           "cones":[{"id":1,"x":0,"y":1.5,"colour":"blue","state":"planned"},{"id":2,"x":0,"y":-1.5,"colour":"yellow","state":"planned"}]}""",
    )

    @Test
    fun judgesConesWithoutAConnectionAndRemembersThemAfterARestart() {
        val live = phone()
        live.begin(track, "Ana", 25)
        assertEquals(ConeState.Verified, live.confirm(1, Vec2(0.1f, 1.5f), ConeCheck(ConeColor.Blue))?.state)
        assertEquals(ConeState.Placed, live.confirm(1, Vec2(0.3f, 1.5f), ConeCheck(ConeColor.Blue))?.state)
        assertEquals(ConeState.WrongColour, live.confirm(2, Vec2(0f, -1.5f), ConeCheck(ConeColor.Blue))?.state)
        assertNull(live.confirm(99, Vec2(0f, 0f), ConeCheck(ConeColor.Blue)))

        val again = phone().state.value
        assertEquals(live.state.value.session, again.session)
        assertEquals(4, again.waiting)
        assertEquals(2, again.session?.problems?.size)
    }

    @Test
    fun anUnreadableFileIsKeptAside() {
        dir.resolve("live.json").writeText("{broken")
        assertNull(phone().state.value.session)
        assertTrue(dir.resolve("live.unreadable.json").exists())
    }

    private fun http(method: String, path: String, body: String? = null): String =
        (URL(server!! + path).openConnection() as HttpURLConnection).run {
            requestMethod = method
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toByteArray()) }
            }
            inputStream.use { it.readBytes().decodeToString() }
        }

    private fun uploaded() = JSONObject(
        http("POST", "/api/tracks", """{"name":"Phone test","type":"acceleration","cones":[{"x":0,"y":1.5,"colour":"blue"},{"x":0,"y":-1.5,"colour":"yellow"}]}"""),
    ).let { TrackJson.track(http("GET", "/api/tracks/${it.getString("id")}")) }

    private suspend fun LiveSession.until(what: (LiveSession.State) -> Boolean) = withTimeout(20_000) { state.first(what) }

    @Test
    fun sendsWhatWasDoneOfflineOnceConnectedAndFollowsTheDashboard() = runBlocking {
        assumeTrue("needs TRACKSEED_TEST_SERVER", server != null)
        val t = uploaded()
        val live = phone()
        live.start(scope)
        live.begin(t, "Ana", 25)
        live.confirm(1, Vec2(0.06f, 1.58f), ConeCheck(ConeColor.Blue, "model", 0.9))
        delay(1500)
        assertFalse(live.state.value.connected)
        assertEquals(2, live.state.value.waiting)

        address = server!!
        val id = live.until { it.connected && it.waiting == 0 }.session!!.id
        assertEquals(listOf("verified", "planned"), cones(t.summary.id))

        // A cone moved in the dashboard reaches the phone in under a second (H3).
        val sent = System.nanoTime()
        http("PUT", "/api/tracks/${t.summary.id}/cones", """[{"id":1,"x":0,"y":1.5,"colour":"blue"},{"id":2,"x":4,"y":-1.5,"colour":"yellow"}]""")
        live.until { s -> s.session!!.cones.any { it.id == 2 && it.x == 4f } }
        assertTrue((System.nanoTime() - sent) / 1e6 < 1000)

        // Offline again: place the last cone, finish, and restart the app before the connection is back.
        address = NOWHERE
        scope.coroutineContext[kotlinx.coroutines.Job]!!.children.forEach { it.cancel() }
        delay(300)
        val restarted = phone()
        restarted.confirm(2, Vec2(4f, -1.5f), ConeCheck(ConeColor.Blue))
        assertEquals(id, restarted.finish("T26", Instant.now()))
        assertTrue(restarted.isWaiting(id))
        address = server!!
        restarted.start(scope)
        restarted.until { it.waiting == 0 }

        val report = SessionJson.session(http("GET", "/api/sessions/$id"))
        assertEquals(listOf(ConeState.Verified, ConeState.WrongColour), report.cones.map { it.state })
        assertEquals(listOf("T26", "Ana", 2, 0), listOf(report.car, report.placer, report.placed, report.missing))
    }

    @Test
    fun endingInTheDashboardStopsThePhone() = runBlocking {
        assumeTrue("needs TRACKSEED_TEST_SERVER", server != null)
        address = server!!
        val t = uploaded()
        // Moved after this phone got the track: it takes the new places, because no cone is down yet.
        val moved = """{"markers":{"a":{"x":1,"y":0},"b":{"x":9,"y":0}}}""".toRequestBody("application/json".toMediaType())
        OkHttpClient().newCall(Request.Builder().url("$server/api/tracks/${t.summary.id}").patch(moved).build()).execute().use { assertTrue(it.isSuccessful) }
        val live = phone()
        live.start(scope)
        live.begin(t, "Ana", 25)
        val id = live.until { it.connected && it.waiting == 0 }.session!!.id
        assertEquals(Markers(Vec2(1f, 0f), Vec2(9f, 0f)), live.state.value.session!!.markers)
        http("POST", "/api/sessions/$id/finish", "{}")
        live.until { it.session!!.ended }
        assertNull(live.confirm(1, Vec2(0f, 1.5f), ConeCheck(ConeColor.Blue)))
        live.finish("T24", Instant.now())
        live.until { it.waiting == 0 }
        assertEquals("T24", SessionJson.session(http("GET", "/api/sessions/$id")).car)
    }

    private fun cones(id: String) = JSONObject(http("GET", "/api/tracks/$id")).getJSONArray("cones").let { a ->
        List(a.length()) { a.getJSONObject(it).getString("state") }
    }

    private companion object {
        const val NOWHERE = "http://127.0.0.1:9" // nothing listens here
    }
}
