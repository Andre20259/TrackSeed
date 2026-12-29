package ei.ulo.trackseedmobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Frame
import com.google.ar.core.TrackingFailureReason
import ei.ulo.trackseedmobile.TrackSeedApplication
import ei.ulo.trackseedmobile.ar.ArTracker
import ei.ulo.trackseedmobile.ar.ArView
import ei.ulo.trackseedmobile.ar.CarClassifier
import ei.ulo.trackseedmobile.ar.CarGuess
import ei.ulo.trackseedmobile.ar.ConeDetector
import ei.ulo.trackseedmobile.ar.Detection
import ei.ulo.trackseedmobile.ar.Marker
import ei.ulo.trackseedmobile.ar.MarkerNote
import ei.ulo.trackseedmobile.ar.Spot
import ei.ulo.trackseedmobile.ar.coneCentre
import ei.ulo.trackseedmobile.ar.cutOut
import ei.ulo.trackseedmobile.ar.nearby
import ei.ulo.trackseedmobile.data.ActiveSession
import ei.ulo.trackseedmobile.data.Box as PixelBox
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeCheck
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.LiveSession
import ei.ulo.trackseedmobile.data.Markers
import ei.ulo.trackseedmobile.data.Vec2
import ei.ulo.trackseedmobile.data.turnTo
import ei.ulo.trackseedmobile.ui.components.CameraHeader
import ei.ulo.trackseedmobile.ui.components.CameraPermissionGate
import ei.ulo.trackseedmobile.ui.components.CameraSheet
import ei.ulo.trackseedmobile.ui.components.ConeDot
import ei.ulo.trackseedmobile.ui.components.ConeMark
import ei.ulo.trackseedmobile.ui.components.MarkPaints
import ei.ulo.trackseedmobile.ui.components.NoticeCard
import ei.ulo.trackseedmobile.ui.components.Pill
import ei.ulo.trackseedmobile.ui.components.ScanFrame
import ei.ulo.trackseedmobile.ui.components.SheetStatus
import ei.ulo.trackseedmobile.ui.components.TrackMap
import ei.ulo.trackseedmobile.ui.theme.DetectionGreen
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.ar.rememberARCameraNode
import io.github.sceneview.math.Position
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Setting out a track: scan both markers, then place the cones one by one. All of it is one screen, because ARCore
 * forgets where the phone is as soon as the camera view is gone.
 */
@Composable
fun PlaceScreen(app: TrackSeedApplication, onLeave: () -> Unit, onFinished: (sessionId: String) -> Unit) {
    val live by app.live.state.collectAsStateWithLifecycle()
    val session = live.session
    val leave by rememberUpdatedState(onLeave)
    if (session == null) {
        LaunchedEffect(Unit) { leave() }
        return
    }

    var markers by remember(session.markers) { mutableStateOf(app.settings.markers(session.trackId, session.markers)) }
    val tracker = remember(markers) { ArTracker(app.assets, app.settings.markerWidthM, markers) }
    val detector = remember { if (app.settings.detectCones) ConeDetector(app.assets) else null }
    DisposableEffect(detector) { onDispose { detector?.close() } }
    var started by remember(tracker) { mutableStateOf(false) }
    var targetId by remember { mutableStateOf<Int?>(null) }
    var resultId by remember { mutableStateOf<Int?>(null) } // the cone just placed, while its result is shown
    val skipped = remember { mutableStateSetOf<Int>() }
    var useDot by remember { mutableStateOf(false) } // measure with the dot although the model sees the cone
    var showMap by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var finishedAt by remember { mutableStateOf<Instant?>(null) } // while the car that runs is asked for
    var identifying by remember { mutableStateOf(false) }
    var photoWanted by remember { mutableStateOf(false) }
    var carView by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var carFrame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var guess by remember { mutableStateOf<CarGuess?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var lost by remember { mutableStateOf<TrackingFailureReason?>(null) }

    val context = LocalContext.current
    val noAr by produceState<String?>(null) {
        while (true) {
            value = arProblem(ArCoreApk.getInstance().checkAvailability(context))
            delay(1000) // the first answers are "still checking", and ARCore may be installed meanwhile
        }
    }

    val cones = session.cones
    val target = cones.firstOrNull { it.id == targetId }
    val result = cones.firstOrNull { it.id == resultId }
    // What the placer picks wins: the model confuses the two orange sizes. Kept here so hiding the panel doesn't lose it.
    var picked by remember(targetId, resultId, target?.color) { mutableStateOf<ConeColor?>(null) }

    /** The nearest cone still to place; skipped ones come back once the others are done. */
    fun next() {
        resultId = null
        val from = tracker.view.camera ?: target?.let { Vec2(it.x, it.y) } ?: Vec2(0f, 0f)
        fun nearest(of: List<Cone>) = of.minByOrNull { (Vec2(it.x, it.y) - from).length }
        val open = cones.filter { it.state == ConeState.Planned }
        targetId = (nearest(open.filter { it.id !in skipped }) ?: run { skipped.clear(); nearest(open) })?.id
    }
    // Also when the dashboard removed the target, or added a cone after the last one was placed.
    val needsTarget = started && result == null && target == null && cones.any { it.state == ConeState.Planned }
    LaunchedEffect(needsTarget) { if (needsTarget) next() }

    val haptics = LocalHapticFeedback.current
    fun buzz(ok: Boolean) {
        if (app.settings.haptics) haptics.performHapticFeedback(if (ok) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
    }
    LaunchedEffect(tracker.scanned[Marker.A] == 1f, tracker.scanned[Marker.B] == 1f) { if (1f in tracker.scanned.values) buzz(true) }

    val root = LocalView.current
    DisposableEffect(root) {
        root.keepScreenOn = true // the phone must not sleep on the way to the next cone
        onDispose { root.keepScreenOn = false }
    }
    fun stopIdentifying() {
        identifying = false
        photoWanted = false
    }
    BackHandler { if (showMap) showMap = false else if (finishedAt != null) { stopIdentifying(); finishedAt = null } else if (tracker.realigning) tracker.realign(false) else leaving = true }

    val scope = rememberCoroutineScope()
    fun place(cone: Cone, check: ConeCheck, at: Vec2) {
        val judged = app.live.confirm(cone.id, at, check) ?: return
        resultId = cone.id
        buzz(judged.state == ConeState.Verified)
        if (app.settings.saveImages) tracker.takePicture(at, check.color) { p ->
            scope.launch(Dispatchers.IO) {
                app.dataset.add("${session.id.take(8)}_${cone.id}_${System.currentTimeMillis()}", p.jpeg, p.width, p.height, check.color, p.box)
            }
        }
    }

    /** Reads the car from the part of the camera image inside the frame on the screen. */
    fun identify(frame: Frame) {
        val area = carFrame?.takeIf { it.isAttached }?.let { carView?.localBoundingBoxOf(it) } ?: return
        try {
            val picture = cutOut(frame, PixelBox(area.left, area.top, area.right, area.bottom)) ?: return // the next frame will have one
            photoWanted = false
            scope.launch {
                val answer = withContext(Dispatchers.Default) { runCatching { CarClassifier(app.assets).use { it.classify(picture) } } }
                if (!identifying) return@launch // the placer went back or chose by hand meanwhile
                identifying = false
                answer.onSuccess { guess = it; choosing = true }.onFailure { failure = "Can't identify the car: ${it.message ?: it}" }
            }
        } catch (e: Exception) {
            stopIdentifying()
            failure = "Can't identify the car: ${e.message ?: e}"
        }
    }

    CameraPermissionGate {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val engine = rememberEngine()
            val materials = rememberMaterialLoader(engine)
            val cameraNode = rememberARCameraNode(engine)
            val paints = remember(materials) { MarkPaints(materials) }
            val spot = target?.let { detector?.spots?.get(it.id) }?.takeIf { !useDot }
            ARSceneView(
                modifier = Modifier.fillMaxSize().onGloballyPositioned { carView = it },
                engine = engine,
                materialLoader = materials,
                cameraNode = cameraNode,
                planeRenderer = false,
                sessionConfiguration = { s, config -> tracker.configure(s, config) },
                onSessionFailed = { failure = it.message ?: it.toString() },
                onSessionUpdated = { s, frame ->
                    tracker.onFrame(s, frame)
                    if (photoWanted) identify(frame)
                    if (!showMap && finishedAt == null) detector?.onFrame(frame, app.live.state.value.session?.cones.orEmpty()) { tracker.groundView(frame) }
                },
                onTrackingFailureChanged = { lost = it },
            ) {
                val alignment = tracker.alignment
                val camera = tracker.view.camera
                if (started && finishedAt == null && alignment != null && camera != null) nearby(cones, camera).forEach { cone ->
                    key(cone.id) {
                        val place = Vec2(cone.x, cone.y)
                        val g = alignment.toGround(place)
                        ConeMark(
                            cone, Position(g.x, tracker.groundHeight + 0.003f, -g.y), alignment.toGround(camera) - g,
                            target = cone.id == targetId && result == null,
                            ghost = spot == null, // the camera sees a cone there: don't draw over it
                            paints = paints,
                        ) { cameraNode.worldPosition }
                    }
                }
            }

            if (finishedAt == null) detector?.let { SeenCones(it.seen, it.spots, session.takeIf { started }) }

            val placing = started && !tracker.realigning && finishedAt == null
            if (placing && result == null && target != null && spot == null) Aim(Modifier.align(Alignment.Center))
            if (!placing && finishedAt == null) ScanFrame(Modifier.align(Alignment.Center).size(240.dp))

            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CameraHeader(
                        when {
                            finishedAt != null -> "Which car runs today?"
                            !started -> "Align the track"
                            tracker.realigning -> "Realign"
                            target != null && result == null -> "Cone ${target.id} · ${target.color.label}"
                            else -> session.trackName
                        },
                        "${session.done} of ${cones.size} placed · ${connectionText(live)}",
                    )
                    noAr?.let { NoticeCard(it) }
                    (failure ?: live.problem)?.let { NoticeCard(it, "OK") { failure = null; app.live.dismissProblem() } }
                    if (finishedAt == null) lost?.let { NoticeCard(trackingText(it)) }
                    if (tracker.doubtful && lost == null && finishedAt == null) NoticeCard("The phone lost its position, so the cones may have shifted. Look at a marker before you place the next one.")
                    if (finishedAt == null) tracker.note?.let { note ->
                        when (note.result) {
                            MarkerNote.Result.TooFarOff ->
                                NoticeCard("Marker ${note.marker} is ${cm(note.meters)} from where it was. If nobody moved it, press Realign and scan it.")
                            MarkerNote.Result.NotSaved ->
                                NoticeCard("Marker ${note.marker} can't be saved this long after the last one. Look at a marker the app knows, then at ${note.marker}.")
                            MarkerNote.Result.Saved, MarkerNote.Result.Corrected -> Pill(
                                "Marker ${note.marker} · ${if (note.result == MarkerNote.Result.Saved) "saved" else "corrected ${cm(note.meters)}"} · ${tracker.walkedM.roundToInt()} m ago",
                                MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    detector?.failure?.let { NoticeCard(it) }
                    if (finishedAt == null) detector?.millis?.let {
                        Pill("${detector.seen.size} cones seen · $it ms", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                    }
                    if (placing && result == null && target != null) {
                        Guide(target, tracker.view, showArrow = app.settings.arrow)
                    }
                }
                if (finishedAt != null) CarFrame(Modifier.weight(1f)) { carFrame = it }
                CameraSheet(step = listOf(finishedAt != null, session.ended, started, tracker.realigning, target == null)) {
                    when {
                        finishedAt != null -> CarSheet(
                            identifying,
                            onIdentify = { identifying = true; photoWanted = true },
                            onByHand = { stopIdentifying(); guess = null; choosing = true },
                        )
                        session.ended -> {
                            SheetStatus(Icons.Filled.CheckCircle, "Session ended", "It was ended in the dashboard.")
                            BigButton("Continue") { showMap = true }
                        }
                        !started -> AlignSheet(tracker, markers, onMarkerB = {
                            app.settings.setMarkerB(session.trackId, session.markers, it)
                            tracker.reset()
                            markers = markers.copy(b = it)
                        }, onStart = { started = true })
                        tracker.realigning -> {
                            ScanStatus("Point the camera at a marker", "Corrects the drift that builds up over a long walk", tracker.scanned.values.maxOrNull())
                            TextButton(onClick = { tracker.realign(false) }) { Text("Cancel") }
                        }
                        result != null -> ResultSheet(result, session.toleranceCm, onAgain = { resultId = null }, onNext = ::next)
                        target != null -> TargetSheet(target, tracker.view, spot, picked, onPick = { picked = it }, onPlaced = { check, at -> place(target, check, at) }, onSkip = {
                            skipped += target.id
                            next()
                        })
                        else -> {
                            SheetStatus(Icons.Filled.CheckCircle, "No cones left to place", "${session.problems.size} need another look")
                            BigButton("See progress") { showMap = true }
                        }
                    }
                    if (!tracker.realigning && !session.ended && finishedAt == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SmallButton("Map · Finish", Modifier.weight(1f)) { showMap = true }
                            if (started) SmallButton("Realign", Modifier.weight(1f)) { tracker.realign(true) }
                        }
                        if (started && target != null && result == null && (spot != null || useDot)) {
                            TextButton(onClick = { useDot = !useDot }) { Text(if (useDot) "Let the camera measure" else "Measure with the dot instead") }
                        }
                    }
                }
            }

            if (showMap) ProgressPanel(
                live = live,
                currentId = targetId,
                placer = tracker.view.camera,
                onBack = { showMap = false },
                onGoTo = { cone -> targetId = cone.id; resultId = null; showMap = false },
                onFinish = { finishedAt = Instant.now(); showMap = false },
            )
            finishedAt?.let { at ->
                if (choosing) CarDialog(
                    guess,
                    missing = if (session.ended) 0 else cones.size - session.done,
                    onBack = { choosing = false },
                    onFinish = { car -> app.live.finish(car, at)?.let(onFinished) },
                )
            }
        }
    }

    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Leave the camera?") },
        text = { Text("The session stays open and placed cones are kept. To continue, you scan both markers again.") },
        confirmButton = { TextButton(onClick = { leaving = false; onLeave() }) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Stay") } },
    )
}

internal fun connectionText(live: LiveSession.State) = when {
    !live.connected && live.waiting > 0 -> "offline, ${live.waiting} to send"
    !live.connected -> "offline"
    live.waiting > 0 -> "sending ${live.waiting}"
    else -> "live"
}

private fun arProblem(a: ArCoreApk.Availability) = when (a) {
    ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE -> "This phone doesn't support ARCore, so it can't place cones. Use another phone for this step."
    ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED, ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> "Install or update \"Google Play Services for AR\" from the Play Store."
    ArCoreApk.Availability.UNKNOWN_ERROR, ArCoreApk.Availability.UNKNOWN_TIMED_OUT -> "Can't tell whether this phone supports ARCore. Connect to the internet and try again."
    else -> null
}

private fun trackingText(reason: TrackingFailureReason) = when (reason) {
    TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark for the camera to follow the ground."
    TrackingFailureReason.EXCESSIVE_MOTION -> "Move the phone more slowly."
    TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point the camera at ground with more texture."
    TrackingFailureReason.CAMERA_UNAVAILABLE -> "Another app is using the camera."
    else -> "The phone lost its position. Look around slowly."
}

internal fun cm(m: Float) = if (abs(m) < 1) "${(m * 100).roundToInt()} cm" else String.format(Locale.US, "%.2f m", m)

@Composable
private fun ColumnScope.ScanStatus(title: String, subtitle: String, progress: Float?) {
    SheetStatus(Icons.Outlined.CenterFocusStrong, title, subtitle)
    LinearProgressIndicator(progress = { progress ?: 0f }, modifier = Modifier.fillMaxWidth())
}

/** What to scan, in any order, with a tile per marker that fills up while the marker is measured. */
@Composable
internal fun ColumnScope.ScanMarkers(scanned: Map<Marker, Float>) {
    SheetStatus(Icons.Outlined.CenterFocusStrong, "Scan markers A and B")
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(Marker.A, Marker.B).forEach { marker ->
            val progress = scanned[marker] ?: 0f
            val isDone = progress == 1f
            Surface(
                Modifier.weight(1f),
                shape = MaterialTheme.shapes.large,
                color = if (isDone) c.primaryContainer else c.surfaceContainerHighest,
                contentColor = if (isDone) c.onPrimaryContainer else c.onSurface,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Marker $marker", style = MaterialTheme.typography.titleMedium)
                            Text(if (isDone) "Scanned" else if (progress > 0f) "Hold still…" else "To scan", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (isDone) Icon(Icons.Filled.CheckCircle, contentDescription = null)
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.AlignSheet(tracker: ArTracker, markers: Markers, onMarkerB: (Vec2) -> Unit, onStart: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val mismatch = tracker.mismatchM
    when (mismatch) {
        null -> ScanMarkers(tracker.scanned)
        else -> {
            // More than measuring noise: a marker is in the wrong place, or the print size in Settings is wrong.
            val suspicious = abs(mismatch) > max(0.15f, markers.apart * 0.03f)
            SheetStatus(
                if (suspicious) Icons.Filled.Error else Icons.Filled.CheckCircle,
                if (suspicious) "The markers don't match the plan" else "Track aligned",
                "Markers measured ${cm(markers.apart + mismatch)} apart, planned ${cm(markers.apart)}",
            )
            if (suspicious) Text(
                "Every cone would be off. Check where the markers lie, marker B's position and the print size in Settings.",
                style = MaterialTheme.typography.bodyMedium,
            )
            else Text(
                "Extra markers (C to H) on the ground? Look at each one now, about 1 m away, until the app says it is saved.",
                style = MaterialTheme.typography.bodyMedium,
            )
            BigButton(if (suspicious) "Scan again" else "Start placing") { if (suspicious) tracker.reset() else onStart() }
            TextButton(onClick = { if (suspicious) onStart() else tracker.reset() }) { Text(if (suspicious) "Start anyway" else "Scan again") }
        }
    }
    if (mismatch == null || tracker.alignment == null) TextButton(onClick = { editing = true }) { Text(String.format(Locale.US, "Marker B: %.2f m from A · Change", markers.apart)) }

    if (editing) {
        val fromA = markers.b - markers.a
        var x by remember { mutableStateOf(fromA.x.toString()) }
        var y by remember { mutableStateOf(fromA.y.toString()) }
        fun number(s: String) = s.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && abs(it) < 10_000 }
        // Closer together, the few centimetres of error in each marker would turn the whole track.
        val value = number(x)?.let { vx -> number(y)?.let { vy -> Vec2(vx, vy) } }?.takeIf { it.length >= 2 }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Where is marker B?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Metres from marker A, in the track's own axes. The farther apart the markers, the more accurate far cones are: 3 m suits a small track, a long one needs more. This changes it on this phone only; the dashboard moves both markers for everyone.")
                    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Text) // the number keyboard may lack the minus sign
                    OutlinedTextField(x, { x = it }, label = { Text("x (to the right on the map)") }, singleLine = true, isError = number(x) == null, keyboardOptions = keyboard)
                    OutlinedTextField(y, { y = it }, label = { Text("y (up on the map)") }, singleLine = true, isError = number(y) == null, keyboardOptions = keyboard)
                }
            },
            confirmButton = { TextButton(enabled = value != null, onClick = { editing = false; onMarkerB(markers.a + value!!) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}

/** A cone that was placed well only keeps its mark on the ground, until the camera sees that it is wrong after all. */
internal fun boxNeeded(plan: Cone, seen: Cone?) = plan.state != ConeState.Verified || seen?.state?.problem == true

/** Boxes around the cones the model found: green or red once compared with the plan of [session], else in their colour. */
@Composable
private fun SeenCones(cones: List<Detection>, spots: Map<Int, Spot>, session: ActiveSession?) {
    val text = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = Color.White)
    Canvas(Modifier.fillMaxSize()) {
        cones.forEach { (color, score, box, place, coneId) ->
            val at = Offset(box.left, box.top)
            val plan = session?.cones?.firstOrNull { it.id == coneId }
            val judged = plan?.let { spots[it.id]?.let { s -> session.judge(it, s.at, s.color) } }
            if (plan != null && !boxNeeded(plan, judged)) return@forEach
            val paint = if (judged == null) color.color else if (judged.state.problem) Color.Red else DetectionGreen
            drawRect(paint, at, Size(box.right - box.left, box.bottom - box.top), style = Stroke(2.dp.toPx()))
            val label = text.measure(
                when {
                    judged != null -> "Cone ${judged.id} · " + when (judged.state) {
                        ConeState.WrongColour -> "should be ${judged.color.label.lowercase()}"
                        ConeState.Placed -> "${judged.offsetCm?.roundToInt()} cm off"
                        else -> "OK, ${judged.offsetCm?.roundToInt()} cm"
                    }
                    session != null && place != null && plan == null -> "${color.label} · not in the plan"
                    else -> "${color.label} ${(score * 100).roundToInt()}%"
                },
                style,
            )
            val above = at - Offset(0f, label.size.height.toFloat())
            drawRect(Color.Black.copy(alpha = 0.6f), above, label.size.toSize())
            drawText(label, topLeft = above)
        }
    }
}

/** Where the car has to be: only this part of the picture is identified, because the model fails on small cars. */
@Composable
private fun CarFrame(modifier: Modifier, onPlaced: (LayoutCoordinates) -> Unit) {
    Box(modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(4 / 3f).onGloballyPositioned(onPlaced), contentAlignment = Alignment.TopCenter) {
            ScanFrame(Modifier.fillMaxSize())
            Box(Modifier.padding(top = 12.dp)) {
                Pill("Fit the car in here", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
internal fun ColumnScope.CarSheet(identifying: Boolean, onIdentify: () -> Unit, onByHand: () -> Unit) {
    SheetStatus(Icons.Outlined.CenterFocusStrong, "Point the camera at the car", "It should fill most of the frame")
    BigButton(if (identifying) "Identifying…" else "Identify the car", enabled = !identifying, onClick = onIdentify)
    TextButton(onClick = onByHand) { Text("Choose by hand") }
}

/** The dot to aim with: the middle of the screen. */
@Composable
private fun Aim(modifier: Modifier) {
    Box(modifier.size(28.dp).border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(6.dp).background(DetectionGreen, CircleShape))
    }
}

/** Arrow and distance to the cone to place. */
@Composable
private fun Guide(cone: Cone, view: ArView, showArrow: Boolean) {
    val camera = view.camera ?: return
    val to = Vec2(cone.x, cone.y) - camera
    val c = MaterialTheme.colorScheme
    if (showArrow && to.length > 0.5f && view.facing != null) {
        Icon(Icons.Filled.ArrowUpward, contentDescription = null, tint = DetectionGreen, modifier = Modifier.size(64.dp).rotate(turnTo(view.facing, to)))
    }
    Pill(String.format(Locale.US, "%.1f m", to.length), c.surface, c.onSurface)
}

@Composable
private fun ColumnScope.TargetSheet(cone: Cone, view: ArView, spot: Spot?, picked: ConeColor?, onPick: (ConeColor) -> Unit, onPlaced: (ConeCheck, Vec2) -> Unit, onSkip: () -> Unit) {
    val color = picked ?: spot?.color ?: cone.color
    // The dot marks the near edge of the base, which is visible; the cone's centre is half a base further.
    val at = spot?.at ?: view.aim?.let { aim -> view.camera?.let { coneCentre(it, aim, color) } }
    val off = at?.let { (it - Vec2(cone.x, cone.y)).length }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ConeDot(cone.color, 40.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Place a ${cone.color.label.lowercase()} cone", style = MaterialTheme.typography.titleLarge)
            Text(
                when {
                    spot != null && off != null -> "The camera sees a ${spot.color.label.lowercase()} cone · ${cm(off)} from the plan"
                    !view.tracking -> "Finding the phone's position…"
                    off == null -> "Walk to it, then aim the dot at the near edge of its base"
                    off > 2 -> "Aim the dot at the near edge of the cone's base"
                    else -> "Aim at the near edge of its base · ${cm(off)} from the plan"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Colour you placed", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        ConeColor.entries.forEach { option ->
            Surface(
                selected = option == color,
                onClick = { onPick(option) },
                shape = CircleShape,
                color = Color.Transparent,
                border = if (option == color) BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface) else null,
                modifier = Modifier.size(48.dp).semantics { contentDescription = option.label },
            ) { Box(contentAlignment = Alignment.Center) { ConeDot(option, if (option == ConeColor.BigOrange) 32.dp else 22.dp) } }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(onClick = onSkip, modifier = Modifier.height(56.dp)) { Text("Skip") }
        Button(onClick = {
            val check = if (spot?.color == color) ConeCheck(color, "model", spot.confidence.toDouble()) else ConeCheck(color)
            onPlaced(check, at!!)
        }, enabled = at != null, modifier = Modifier.weight(1f).height(56.dp)) {
            Text("Placed", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ColumnScope.ResultSheet(cone: Cone, toleranceCm: Int, onAgain: () -> Unit, onNext: () -> Unit) {
    val problem = cone.state.problem
    SheetStatus(
        if (problem) Icons.Filled.Error else Icons.Filled.CheckCircle,
        when (cone.state) {
            ConeState.WrongColour -> "Cone ${cone.id}: wrong colour"
            ConeState.Placed -> "Cone ${cone.id}: too far from the plan"
            else -> "Cone ${cone.id} placed"
        },
        when (cone.state) {
            ConeState.WrongColour -> "${cone.foundColor?.label} placed, ${cone.color.label.lowercase()} planned"
            else -> "${cone.offsetCm?.roundToInt() ?: "–"} cm from the plan · tolerance $toleranceCm cm"
        },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (problem) {
            FilledTonalButton(onClick = onNext, modifier = Modifier.height(56.dp)) { Text("Leave it") }
            Button(onClick = onAgain, modifier = Modifier.weight(1f).height(56.dp)) { Text("Correct it", style = MaterialTheme.typography.titleMedium) }
        } else {
            FilledTonalButton(onClick = onAgain, modifier = Modifier.height(56.dp)) { Text("Redo") }
            Button(onClick = onNext, modifier = Modifier.weight(1f).height(56.dp)) { Text("Next cone", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
internal fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().height(56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SmallButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(48.dp)) { Text(text) }
}
