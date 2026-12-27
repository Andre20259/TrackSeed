package ei.ulo.trackseedmobile.ar

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.ar.core.Anchor
import com.google.ar.core.AugmentedImage
import com.google.ar.core.AugmentedImageDatabase
import com.google.ar.core.Camera
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import ei.ulo.trackseedmobile.data.Alignment
import ei.ulo.trackseedmobile.data.Box
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.Vec2
import io.github.sceneview.ar.arcore.cameraImage
import io.github.sceneview.ar.arcore.toArgbBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** What the camera sees now, in the track's frame (metres). Null parts are not known at the moment. */
data class ArView(
    val tracking: Boolean = false,
    val camera: Vec2? = null,
    val facing: Vec2? = null,
    /** The ground point in the middle of the screen. */
    val aim: Vec2? = null,
)

class Picture(val jpeg: ByteArray, val width: Int, val height: Int, val box: Box)

/**
 * Follows the phone in the real world and knows where the track lies in it.
 *
 * Markers A and B give the position and heading of the track ([Alignment]); after that every marker in the picture
 * corrects it ([MarkerMap]). An ARCore anchor is kept at the last marker seen, because ARCore keeps improving its map:
 * anchors move along with it, plain coordinates do not.
 */
class ArTracker(private val assets: AssetManager, private val markerWidthM: Float, private val markerB: Vec2) {
    /** While aligning: how much of each marker's position was measured, from 0 to 1. At 1 the marker is fixed. */
    val scanned = mutableStateMapOf<Marker, Float>()
    var alignment by mutableStateOf<Alignment?>(null)
        private set

    /** Distance between the markers as measured minus as planned, in metres. Known once both were seen. */
    var mismatchM by mutableStateOf<Float?>(null)
        private set
    var groundHeight by mutableStateOf(0f)
        private set
    var view by mutableStateOf(ArView())
        private set

    /** True while the placer looks for a marker to correct the drift with, however large it is. */
    var realigning by mutableStateOf(false)
        private set

    /** The last thing a marker told us, once the track is aligned. */
    var note by mutableStateOf<MarkerNote?>(null)
        private set

    /** Distance walked since a marker last confirmed the position, in metres. */
    var walkedM by mutableStateOf(0f)
        private set

    /** ARCore lost its position after the last marker, so the track may have moved. */
    var doubtful by mutableStateOf(false)
        private set

    private class Look(val time: Long, val seen: Seen)

    private val looks = mutableMapOf<Marker, List<Look>>()
    private val first = mutableMapOf<Marker, Anchor>() // A and B, until both are scanned
    private var markers = MarkerMap(markerB)
    private var anchor: Anchor? = null // at the last marker, turned like the track
    private var lastStep: Vec2? = null
    private var lastView = 0L
    private var pendingPicture: Pair<Pair<Vec2, ConeColor>, (Picture) -> Unit>? = null

    private fun onTrack(m: Marker) = if (m == Marker.A) Vec2(0f, 0f) else markerB

    fun configure(session: Session, config: Config) {
        config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
        config.focusMode = Config.FocusMode.AUTO
        config.augmentedImageDatabase = AugmentedImageDatabase(session).apply {
            Marker.entries.forEach { m ->
                val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val image = assets.open("markers/marker_$m.png").use { BitmapFactory.decodeStream(it, null, options) }
                addImage(m.name, image, markerWidthM)
            }
        }
    }

    /** Starts over: both markers have to be scanned again. */
    fun reset() {
        scanned.clear()
        looks.clear()
        first.values.forEach { it.detach() }
        first.clear()
        anchor?.detach()
        anchor = null
        markers = MarkerMap(markerB)
        alignment = null
        mismatchM = null
        note = null
        walkedM = 0f
        doubtful = false
    }

    fun realign(on: Boolean) {
        realigning = on
        scanned.clear()
        looks.clear()
    }

    /** Takes a picture with the next frame, with a box around the cone that stands at [cone] on the track. */
    fun takePicture(cone: Vec2, color: ConeColor, use: (Picture) -> Unit) {
        pendingPicture = (cone to color) to use
    }

    fun onFrame(session: Session, frame: Frame) {
        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING) {
            if (view.tracking) view = ArView()
            if (alignment != null) doubtful = true
            lastStep = null
            return
        }
        followAnchor()
        scanMarkers(session, frame)
        pendingPicture?.let { (cone, use) ->
            picture(frame, camera, cone.first, cone.second)?.let(use)
        }
        // Ten times a second is enough for the text and the arrow.
        if (frame.timestamp - lastView < 100_000_000) return
        lastView = frame.timestamp
        val pose = camera.displayOrientedPose
        val forward = pose.zAxis.let { Vec2(-it[0], it[2]) }
        lastStep?.let { walkedM += (pose.ground() - it).length }
        lastStep = pose.ground()
        val aim = aim(frame, pose)
        val a = alignment
        view = if (a == null) ArView(tracking = true) else {
            val here = a.toTrack(pose.ground())
            // With the phone pointing straight down, "forward" is the top of the screen.
            val ahead = if (forward.length > 0.3f) forward else pose.yAxis.let { Vec2(it[0], -it[2]) }
            ArView(true, here, a.toTrack(pose.ground() + ahead) - here, aim?.let(a::toTrack))
        }
    }

    private fun scanMarkers(session: Session, frame: Frame) {
        for (image in frame.getUpdatedTrackables(AugmentedImage::class.java)) {
            val marker = Marker.entries.firstOrNull { it.name == image.name } ?: continue
            // Only while the marker is in the picture: LAST_KNOWN_POSE would repeat one old measurement.
            if (image.trackingMethod != AugmentedImage.TrackingMethod.FULL_TRACKING) continue
            val aligned = alignment
            // A and B come first: without them there is no track to remember the others on.
            if (aligned == null && (marker in first || markers.place(marker) == null)) continue
            if ((image.centerPose.ground() - frame.camera.pose.ground()).length > MAX_LOOK_M) continue
            val list = (looks[marker].orEmpty().filter { frame.timestamp - it.time < 1_000_000_000 } + Look(frame.timestamp, Seen(image.centerPose.ground(), image.centerPose.ty()))).takeLast(LOOKS)
            looks[marker] = list
            val seen = if (list.size < LOOKS) null else steady(list.map { it.seen })
            if (aligned == null || realigning) scanned[marker] = if (seen != null) 1f else (list.size / LOOKS.toFloat()).coerceAtMost(0.95f)
            if (seen == null) continue
            looks.remove(marker)
            if (aligned != null) {
                correct(session, marker, seen, aligned)
                continue
            }
            groundHeight = seen.height
            first[marker] = session.createAnchor(Pose.makeTranslation(seen.at.x, seen.height, -seen.at.y))
            val a = first[Marker.A]?.pose?.ground() ?: continue
            val b = first[Marker.B]?.pose?.ground() ?: continue
            mismatchM = (b - a).length - markerB.length
            markers.startAt(marker)
            hold(session, Alignment.from(Vec2(0f, 0f), a, markerB, b))
            first.values.forEach { it.detach() }
            first.clear()
        }
    }

    private fun correct(session: Session, marker: Marker, seen: Seen, old: Alignment) {
        val before = markers.last
        val (new, result) = markers.look(marker, seen.at, old, walkedM, doubtful, force = realigning)
        // The same marker stays in the picture for many looks: keep showing how far it moved the track.
        val same = note?.marker == marker && note?.used == true && new == old && walkedM < 1f
        if (!same || realigning || doubtful) note = result
        if (new == null) return
        groundHeight = seen.height
        if (new != old || marker != before) hold(session, new)
        walkedM = 0f
        doubtful = false
        if (realigning && result.result == MarkerNote.Result.Corrected) realign(false)
    }

    /** Fixes the track to the ground at the last marker. */
    private fun hold(session: Session, new: Alignment) {
        val at = new.toGround(markers.place(markers.last)!!)
        anchor?.detach()
        anchor = session.createAnchor(turnedPose(at, groundHeight, new.heading))
        alignment = new
        walkedM = 0f
        doubtful = false
    }

    private fun followAnchor() {
        val old = alignment ?: return
        val pose = anchor?.takeIf { it.trackingState == TrackingState.TRACKING }?.pose ?: return
        val new = Alignment(pose.heading(), Vec2(0f, 0f)).seenAgain(markers.place(markers.last)!!, pose.ground())
        // Ignore differences nobody can see, so the cones are not drawn again for them.
        if ((new.shift - old.shift).length > 0.005f || abs(sin(new.heading - old.heading)) > 0.0002f) alignment = new
    }

    /** Where the middle of the screen meets the ground: on a surface ARCore found, or else at the last known height. */
    private fun aim(frame: Frame, pose: Pose): Vec2? {
        val forward = pose.zAxis.map { -it }.toFloatArray()
        val hit = frame.hitTest(pose.translation, 0, forward, 0).firstOrNull { h ->
            val plane = h.trackable as? Plane
            plane != null && plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING && plane.isPoseInPolygon(h.hitPose) &&
                abs(h.hitPose.ty() - groundHeight) < 0.3f // not a table or a car's bonnet
        }
        if (hit != null) {
            // Follows ground that rises or falls slowly, so cones ahead stay on it.
            if (alignment != null) groundHeight += (hit.hitPose.ty() - groundHeight) * 0.03f // slowly, or the cones slide
            return hit.hitPose.ground()
        }
        if (forward[1] > -0.05f) return null // looking at the horizon or up
        val t = (groundHeight - pose.ty()) / forward[1]
        return if (t in 0.1f..15f) Vec2(pose.tx() + forward[0] * t, -(pose.tz() + forward[2] * t)) else null
    }

    /** The camera in this frame, to measure where things in its image stand. Null while that is not known. */
    fun groundView(frame: Frame): GroundView? {
        val camera = frame.camera
        val a = alignment ?: return null
        if (camera.trackingState != TrackingState.TRACKING) return null
        val lens = camera.imageIntrinsics
        return camera.pose.run { GroundView(translation, xAxis, yAxis, zAxis, lens.focalLength, lens.principalPoint, groundHeight, a) }
    }

    private fun picture(frame: Frame, camera: Camera, cone: Vec2, color: ConeColor): Picture? {
        val ground = alignment?.toGround(cone) ?: return null
        val image = frame.cameraImage() ?: return null // the next frame will have one
        pendingPicture = null
        return image.use {
            val focal = camera.imageIntrinsics.focalLength
            val centre = camera.imageIntrinsics.principalPoint
            val half = color.baseM / 2
            // The corners of the block the cone fits in, as pixels of the camera image.
            val corners = listOf(-half, half).flatMap { dx -> listOf(-half, half).flatMap { dy -> listOf(0f, color.heightM).map { Triple(dx, it, dy) } } }
                .map { (dx, dy, dz) ->
                    val p = camera.pose.inverse().transformPoint(floatArrayOf(ground.x + dx, groundHeight + dy, -ground.y + dz))
                    if (p[2] > -0.1f) return@use null // behind the camera
                    Vec2(centre[0] - focal[0] * p[0] / p[2], centre[1] + focal[1] * p[1] / p[2])
                }
            val box = Box(
                corners.minOf { c -> c.x }.coerceAtLeast(0f), corners.minOf { c -> c.y }.coerceAtLeast(0f),
                corners.maxOf { c -> c.x }.coerceAtMost(it.width.toFloat()), corners.maxOf { c -> c.y }.coerceAtMost(it.height.toFloat()),
            )
            if (box.right - box.left < 8 || box.bottom - box.top < 8) return@use null // the cone is not in the picture
            // shortcut: 90° is how phone cameras are mounted and the app is portrait only; read SENSOR_ORIENTATION for others.
            val bitmap = it.toArgbBitmap(90) ?: return@use null
            val jpeg = ByteArrayOutputStream().also { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out) }.toByteArray()
            Picture(jpeg, bitmap.width, bitmap.height, box.turnedRight(it.height)).also { bitmap.recycle() }
        }
    }

    private companion object {
        const val LOOKS = 15 // about half a second of looking at the marker
        const val MAX_LOOK_M = 3f
    }
}

/** A pose seen from above, see [Alignment]. */
private fun Pose.ground() = Vec2(tx(), -tz())

/** A pose on the ground at [at], turned like a track with this [heading]. */
internal fun turnedPose(at: Vec2, height: Float, heading: Float) =
    Pose(floatArrayOf(at.x, height, -at.y), floatArrayOf(0f, sin(heading / 2), 0f, cos(heading / 2)))

/** The heading given to [turnedPose]. */
internal fun Pose.heading() = xAxis.let { atan2(-it[2], it[0]) }

/** Only the cones near the placer are drawn. */
fun nearby(cones: List<Cone>, camera: Vec2?, radiusM: Float = 25f) =
    if (camera == null) emptyList() else cones.filter { (Vec2(it.x, it.y) - camera).length < radiusM }
