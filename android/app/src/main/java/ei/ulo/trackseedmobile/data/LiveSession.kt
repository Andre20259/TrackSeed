package ei.ulo.trackseedmobile.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.util.UUID
import kotlin.math.round

/** The session being set out with this phone. */
data class ActiveSession(
    val id: String,
    val trackId: String,
    val trackName: String,
    val toleranceCm: Int,
    val cones: List<Cone>,
    /** Ended from the dashboard: nothing more can be placed, only the car is left to choose. */
    val ended: Boolean = false,
    val markers: Markers = Markers(),
) {
    val done get() = cones.count { it.state != ConeState.Planned }
    val problems get() = cones.filter { it.state.problem }

    /** The planned cone [plan] when a cone of [color] stands at [at]: the same rule as the server's (backend/src/live.ts). */
    fun judge(plan: Cone, at: Vec2, color: ConeColor): Cone {
        val offsetCm = round((at - Vec2(plan.x, plan.y)).length * 1000) / 10
        val wrong = color != plan.color
        return plan.copy(
            state = if (wrong) ConeState.WrongColour else if (offsetCm <= toleranceCm) ConeState.Verified else ConeState.Placed,
            offsetCm = offsetCm,
            foundColor = color.takeIf { wrong },
        )
    }
}

/** What the check says about the cone that is there. [source] is "manual" or "model". */
data class ConeCheck(val color: ConeColor, val source: String = "manual", val confidence: Double? = null)

/**
 * The placer's side of a session. Every action is applied here at once and put in a queue kept on disk; the queue is
 * sent in order over the track's WebSocket whenever there is a connection, so all of it works offline (R3). The
 * server's answer is what counts: cones it sends replace the ones here.
 */
class LiveSession(private val dir: File, private val api: Api) {
    data class State(
        val session: ActiveSession? = null,
        val connected: Boolean = false,
        /** Actions not yet confirmed by the server. */
        val waiting: Int = 0,
        /** The last thing that went wrong, to show to the placer. */
        val problem: String? = null,
    )

    private class Queued(val trackId: String, val message: JSONObject) {
        val msgId: String get() = message.getString("msgId")
        val type: String get() = message.getString("type")
        val sessionId: String get() = message.getString("sessionId")
    }

    private sealed interface Event {
        data object Opened : Event
        data class Text(val json: String) : Event
        data class Closed(val reason: String?) : Event

        /** Something was queued, or the session changed. */
        data object Changed : Event
    }

    private val file = File(dir, "live.json")
    private val queue = ArrayDeque<Queued>()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    // Holds at most one "look again" while there is no connection.
    private val changed = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var events: Channel<Event>? = null

    init {
        dir.mkdirs()
        runCatching { if (file.exists()) load(JSONObject(file.readText())) }
            // Never silently lose a session: keep the unreadable file for a look and start empty.
            .onFailure { file.renameTo(File(dir, "live.unreadable.json")) }
    }

    fun start(scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) = scope.launch {
        var wait = 1_000L
        while (true) {
            val trackId = synchronized(this@LiveSession) { wantedTrack() }
            if (trackId == null) {
                changed.receive()
                continue
            }
            val worked = connect(trackId)
            _state.update { it.copy(connected = false) }
            if (worked) {
                wait = 1_000L
                delay(200)
            } else {
                withTimeoutOrNull(wait) { changed.receive() } // a new action is a good moment to try again at once
                wait = minOf(wait * 2, 15_000L)
            }
        }
    }

    private fun wantedTrack() = queue.firstOrNull()?.trackId ?: _state.value.session?.trackId

    // --- The placer's actions ---

    fun begin(track: Track, placer: String, toleranceCm: Int) = change {
        check(_state.value.session == null) { "Finish the current session first." }
        val id = UUID.randomUUID().toString()
        val plan = track.cones.map { Cone(it.x, it.y, it.color, it.id) }
        _state.update { it.copy(session = ActiveSession(id, track.summary.id, track.summary.name, toleranceCm, plan, markers = track.markers), problem = null) }
        enqueue(track.summary.id, "session_start", id) { put("placer", placer).put("toleranceCm", toleranceCm) }
    }

    /** The cone is down at [at] (measured by AR, in the track's frame). Returns the cone as judged by this phone. */
    fun confirm(coneId: Int, at: Vec2, check: ConeCheck): Cone? = change {
        val session = _state.value.session?.takeIf { !it.ended } ?: return@change null
        val plan = session.cones.firstOrNull { it.id == coneId } ?: return@change null
        val cone = session.judge(plan, at, check.color) // here too, so the placer gets an answer without a connection
        show(session.copy(cones = session.cones.map { if (it.id == coneId) cone else it }))
        enqueue(session.trackId, "cone_confirmed", session.id) {
            put("coneId", coneId).put("colour", check.color.wire).put("x", at.x.toDouble()).put("y", at.y.toDouble())
                .put("source", check.source).putOpt("confidence", check.confidence)
        }
        cone
    }

    /** Ends the session; returns its id, to open the report. [at] is when the placer finished. */
    fun finish(car: String, at: Instant): String? = change {
        val session = _state.value.session ?: return@change null
        _state.update { it.copy(session = null, problem = null) }
        enqueue(session.trackId, "session_finish", session.id, at) { put("car", car) }
        session.id
    }

    /** Forgets the session and whatever of it was not sent, e.g. when its track no longer exists on the server. */
    fun discard() = change {
        val id = _state.value.session?.id ?: queue.firstOrNull()?.sessionId
        queue.removeAll { it.sessionId == id }
        _state.update { it.copy(session = it.session?.takeIf { s -> s.id != id }, waiting = queue.size, problem = null) }
    }

    fun dismissProblem() = _state.update { it.copy(problem = null) }

    /** True while actions of this session are still on their way to the server. */
    fun isWaiting(sessionId: String) = synchronized(this) { queue.any { it.sessionId == sessionId } }

    private fun enqueue(trackId: String, type: String, sessionId: String, at: Instant = Instant.now(), more: JSONObject.() -> Unit) {
        val message = JSONObject().put("type", type).put("msgId", UUID.randomUUID().toString())
            .put("at", at.toString()).put("sessionId", sessionId).apply(more)
        queue.addLast(Queued(trackId, message))
        _state.update { it.copy(waiting = queue.size) }
    }

    private fun show(session: ActiveSession?) = _state.update { it.copy(session = session) }

    /** Runs one change at a time, stores the result before anything is sent, and wakes the sender. */
    private fun <R> change(block: () -> R): R = synchronized(this) {
        val result = block()
        save()
        changed.trySend(Unit)
        events?.trySend(Event.Changed)
        result
    }

    // --- The connection ---

    /** Follows one track until the connection ends or another track is needed. False if it should be tried later. */
    private suspend fun connect(trackId: String): Boolean {
        val events = Channel<Event>(Channel.UNLIMITED)
        val socket = try {
            api.webSocket("/api/tracks/${Api.segment(trackId)}/live", object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    events.trySend(Event.Opened)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    events.trySend(Event.Text(text))
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    events.trySend(Event.Closed(if (code == TRACK_GONE) "This track no longer exists on the server." else null))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    events.trySend(Event.Closed(response?.takeIf { it.code in 400..499 }?.let { Api.refusal(it.code, "") }))
                }
            })
        } catch (e: IOException) {
            _state.update { it.copy(problem = e.message) }
            return false
        }
        this.events = events
        var open = false
        var sent: String? = null // the message waiting for its ack; one at a time keeps them in order
        try {
            for (event in events) {
                when (event) {
                    Event.Opened -> {
                        open = true
                        _state.update { it.copy(connected = true) }
                    }
                    Event.Changed -> {}
                    is Event.Closed -> {
                        if (event.reason != null) _state.update { it.copy(problem = event.reason) }
                        return open && event.reason == null
                    }
                    is Event.Text -> {
                        val m = JSONObject(event.json)
                        if (m.getString("type") != "ack") {
                            synchronized(this) {
                                receive(trackId, m)
                                save()
                            }
                        } else if (m.getString("msgId") == sent) {
                            sent = null
                            if (!acknowledged(m)) return false
                        }
                    }
                }
                if (!open || sent != null) continue
                val next = synchronized(this) {
                    if (wantedTrack() != trackId) return true // done with this track
                    queue.firstOrNull()
                } ?: continue
                sent = next.msgId
                socket.send(next.message.toString())
            }
            return open
        } finally {
            this.events = null
            socket.close(1000, null)
        }
    }

    /** Takes the answered message off the queue. False if the server cannot take the session now. */
    private fun acknowledged(ack: JSONObject): Boolean = synchronized(this) {
        val first = queue.firstOrNull()?.takeIf { it.msgId == ack.getString("msgId") } ?: return true
        val refused = if (ack.getBoolean("ok")) null else ack.getString("reason")
        // Without its start nothing else of the session can be accepted: keep everything and try again later.
        val retry = refused != null && first.type == "session_start"
        if (!retry) queue.removeFirst()
        _state.update { it.copy(waiting = queue.size, problem = refused ?: it.problem.takeIf { first.type != "session_start" }) }
        save()
        !retry
    }

    private fun receive(trackId: String, m: JSONObject) {
        val session = _state.value.session?.takeIf { it.trackId == trackId } ?: return
        when (m.getString("type")) {
            "snapshot" -> {
                val track = TrackJson.track(m.getJSONObject("track"))
                val starting = queue.any { it.type == "session_start" && it.sessionId == session.id }
                if (starting || track.summary.activeSessionId == session.id) {
                    // Moved in the dashboard after this phone got the track. Once a cone is down the ones on the ground count.
                    val markers = if (session.done == 0) track.markers else session.markers
                    show(session.copy(cones = track.cones.map { merge(session, it, starting) }, markers = markers))
                } else if (!session.ended) {
                    _state.update { it.copy(session = session.copy(ended = true), problem = "This session was ended in the dashboard.") }
                }
            }
            "cone_upserted" -> {
                val cone = merge(session, TrackJson.cone(m.getJSONObject("cone")), false)
                show(session.copy(cones = (session.cones.filter { it.id != cone.id } + cone).sortedBy { it.id }))
            }
            "cone_removed" -> {
                val id = m.getInt("coneId")
                show(session.copy(cones = session.cones.filter { it.id != id }))
            }
        }
    }

    /**
     * The server's cone, unless this phone has a confirmation for it that the server has not judged yet. While the
     * session itself is not known to the server ([starting]), its states belong to nobody or to another session.
     */
    private fun merge(session: ActiveSession, server: Cone, starting: Boolean): Cone {
        val mine = session.cones.firstOrNull { it.id == server.id }
        val pending = queue.any { it.type == "cone_confirmed" && it.sessionId == session.id && it.message.getInt("coneId") == server.id }
        return when {
            mine != null && (pending || starting) && mine.samePlan(server) -> mine
            starting -> Cone(server.x, server.y, server.color, server.id)
            else -> server
        }
    }

    // --- The copy on disk ---

    private fun save() {
        val json = JSONObject().put("queue", JSONArray(queue.map { JSONObject().put("trackId", it.trackId).put("message", it.message) }))
        _state.value.session?.let { s ->
            json.put("session", JSONObject().put("id", s.id).put("trackId", s.trackId).put("trackName", s.trackName)
                .put("toleranceCm", s.toleranceCm).put("ended", s.ended).put("markers", TrackJson.write(s.markers)).put("cones", JSONArray(s.cones.map(TrackJson::write))))
        }
        // Written aside and swapped in, so a crash in the middle leaves the previous version.
        val temp = File(dir, "live.tmp")
        temp.writeText(json.toString())
        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun load(json: JSONObject) {
        val session = json.optJSONObject("session")?.let { s ->
            ActiveSession(
                s.getString("id"), s.getString("trackId"), s.getString("trackName"), s.getInt("toleranceCm"),
                s.getJSONArray("cones").objects().map(TrackJson::cone), s.getBoolean("ended"), TrackJson.markers(s),
            )
        }
        queue.addAll(json.getJSONArray("queue").objects().map { Queued(it.getString("trackId"), it.getJSONObject("message")) })
        _state.value = State(session, waiting = queue.size)
    }

    private companion object {
        const val TRACK_GONE = 4404 // backend/src/app.ts
    }
}
