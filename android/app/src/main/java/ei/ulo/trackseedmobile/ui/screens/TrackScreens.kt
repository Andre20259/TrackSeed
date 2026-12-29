package ei.ulo.trackseedmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ei.ulo.trackseedmobile.TrackSeedApplication
import ei.ulo.trackseedmobile.ar.CarGuess
import ei.ulo.trackseedmobile.data.CARS
import ei.ulo.trackseedmobile.data.Cone
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.LiveSession
import ei.ulo.trackseedmobile.data.Session
import ei.ulo.trackseedmobile.data.TrackRepository
import ei.ulo.trackseedmobile.data.Vec2
import ei.ulo.trackseedmobile.data.formatDay
import ei.ulo.trackseedmobile.ui.components.BackTopBar
import ei.ulo.trackseedmobile.ui.components.NoticeCard
import ei.ulo.trackseedmobile.ui.components.StatCard
import ei.ulo.trackseedmobile.ui.components.TrackMap
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val MAX_NOTES = 5000 // the server's limit

/** Scrollable body shared by the secondary screens, with the back top bar. */
@Composable
private fun DetailScaffold(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Scaffold(topBar = { BackTopBar(title, subtitle, onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

// 04 Track detail
@Composable
fun TrackDetailScreen(app: TrackSeedApplication, id: String, onBack: () -> Unit, onPlace: () -> Unit) {
    val repo = app.tracks
    val active = app.live.state.collectAsStateWithLifecycle().value.session
    var askName by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var opened by remember(id) { mutableStateOf<TrackRepository.Opened?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id, reload) {
        error = null
        runCatching { repo.open(id) }.onSuccess { opened = it }.onFailure { error = it.message ?: it.toString() }
    }

    val track = opened?.track
    val summary = track?.summary
    DetailScaffold(summary?.name ?: "Track", summary?.let { "${it.type.label} · uploaded ${it.uploadedDay}" } ?: "", onBack) {
        if (track == null || summary == null) {
            if (error != null) NoticeCard(error!!, "Retry") { reload++ }
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            return@DetailScaffold
        }
        val markers = app.settings.markers(id, track.markers)
        opened?.offlineReason?.let { reason ->
            NoticeCard("${reason.trimEnd('.')}. Showing the copy on this phone.", "Retry") { reload++ }
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
            TrackMap(track.cones, Modifier.fillMaxWidth().height(260.dp).padding(16.dp), dotSize = 3.dp, markers = markers)
            Text(
                String.format(Locale.US, "Lay marker B %.2f m from marker A", markers.apart),
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("${track.cones.size}", "cones", Modifier.weight(1f))
            StatCard("±${app.settings.toleranceCm} cm", "tolerance", Modifier.weight(1f))
            summary.lengthText?.let { StatCard(it, "length", Modifier.weight(1f)) }
        }
        Text("Cones by colour", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        ElevatedCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ConeColor.entries.forEach { c ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ConeCount(c, "${track.count(c)}")
                        Text(c.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        fun start(placer: String) {
            app.live.begin(track, placer, app.settings.toleranceCm)
            onPlace()
        }
        when {
            active?.trackId == id -> BigButton("Continue placing", onClick = onPlace)
            active != null -> {
                BigButton("Start session", enabled = false) {}
                Text("First finish the session on ${active.trackName}.", style = MaterialTheme.typography.bodyMedium)
            }
            track.cones.isEmpty() -> Text("This track has no cones to place.", style = MaterialTheme.typography.bodyMedium)
            else -> BigButton("Start session") { if (app.settings.placer.isBlank()) askName = true else start(app.settings.placer) }
        }
        if (askName) {
            var name by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { askName = false },
                title = { Text("Who is placing?") },
                text = { OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name, for the session report") }, singleLine = true) },
                confirmButton = {
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        askName = false
                        app.settings.placer = name.trim()
                        start(name.trim())
                    }) { Text("Start") }
                },
                dismissButton = { TextButton(onClick = { askName = false }) { Text("Cancel") } },
            )
        }
        if (summary.downloaded) {
            Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Downloaded · works offline", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    repo.removeDownload(id)
                    opened = opened?.copy(track = track.copy(summary = summary.copy(downloaded = false)))
                }) { Text("Remove") }
            }
        } else {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching { repo.download(id) }
                            .onSuccess { opened = TrackRepository.Opened(it) }
                            .onFailure { error = "Download failed: ${it.message}" }
                        busy = false
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "Downloading…" else "Download for offline")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

// 08 Live progress, over the camera.
@Composable
fun ProgressPanel(
    live: LiveSession.State,
    currentId: Int?,
    placer: Vec2?,
    onBack: () -> Unit,
    onGoTo: (Cone) -> Unit,
    onFinish: () -> Unit,
) {
    val session = live.session ?: return
    val c = MaterialTheme.colorScheme
    val left = session.cones.size - session.done
    DetailScaffold(session.trackName, "Progress · ${connectionText(live)}", onBack) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                TrackMap(session.cones, Modifier.fillMaxWidth().height(260.dp), showState = true, currentId = currentId, placer = placer, dotSize = 3.5.dp)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Legend("Placed", c.primary, filled = true)
                    Legend("To place", c.outline, filled = false)
                    Legend("Wrong", c.error, filled = false)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("${session.done}", "placed", Modifier.weight(1f))
            StatCard("$left", "to place", Modifier.weight(1f))
            StatCard("${session.problems.size}", "wrong", Modifier.weight(1f))
        }
        session.problems.forEach { cone ->
            Card(colors = CardDefaults.cardColors(containerColor = c.errorContainer, contentColor = c.onErrorContainer)) {
                ListItem(
                    headlineContent = { Text("Cone ${cone.id}", style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(problemText(cone)) },
                    leadingContent = { Icon(Icons.Filled.Error, contentDescription = null, tint = c.error) },
                    trailingContent = { if (!session.ended) TextButton(onClick = { onGoTo(cone) }) { Text("Correct", color = c.onErrorContainer) } },
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = c.onErrorContainer,
                        supportingColor = c.onErrorContainer,
                    ),
                )
            }
        }
        BigButton("Finish track", onClick = onFinish)
    }
}

/** Which car runs: [guess] is what the camera saw, null when the placer chose to pick by hand. */
@Composable
internal fun CarDialog(guess: CarGuess?, missing: Int, onBack: () -> Unit, onFinish: (car: String) -> Unit) {
    var car by remember { mutableStateOf(guess?.name) }
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(if (guess != null && guess.name == null) "Not sure" else "Which car runs today?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (guess != null) Text(
                    if (guess.name != null) "The camera sees ${guess.name} (${(guess.confidence * 100).roundToInt()}%). Change it if that is wrong."
                    else "The camera can't tell which car this is. Choose it, or go back and fill the frame with the car.",
                )
                CARS.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = option == car, role = Role.RadioButton) { car = option }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == car, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(option, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (missing > 0) Text("$missing cones were not placed. They are recorded as missing.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(enabled = car != null, onClick = { car?.let(onFinish) }) { Text("Finish") } },
        dismissButton = { TextButton(onClick = onBack) { Text("Back") } },
    )
}

private fun problemText(cone: Cone) = when (cone.state) {
    ConeState.WrongColour -> "${cone.foundColor?.label} found, ${cone.color.label.lowercase()} expected"
    else -> "${cone.offsetCm?.roundToInt()} cm from its planned position"
}

@Composable
private fun Legend(label: String, color: Color, filled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val dot = Modifier.size(12.dp)
        Box(if (filled) dot.background(color, CircleShape) else dot.border(2.dp, color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

// 10 Session report
@Composable
fun SessionReportScreen(app: TrackSeedApplication, id: String, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val waiting = app.live.state.collectAsStateWithLifecycle().value.waiting
    var reload by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<Session?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notes by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // The server makes the report, so it needs everything this phone did: ask again as the queue empties.
    LaunchedEffect(id, reload, waiting) {
        if (app.live.isWaiting(id)) return@LaunchedEffect
        runCatching { app.tracks.session(id) }
            .onSuccess { session = it; error = null }
            .onFailure { if (it is CancellationException) throw it else error = it.message }
    }

    val s = session
    DetailScaffold("Session report", s?.let { "${formatDay(it.startedAt)} · placed by ${it.placer}" } ?: "", onBack) {
        error?.let { NoticeCard(it, "Retry") { reload++ } }
        if (s == null) {
            if (app.live.isWaiting(id)) {
                NoticeCard("Saved on this phone. The report appears when the $waiting remaining actions reach the server.")
            }
            if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            return@DetailScaffold
        }
        Card(colors = CardDefaults.cardColors(containerColor = c.inverseSurface, contentColor = c.inverseOnSurface)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(104.dp), shape = MaterialTheme.shapes.medium, color = c.surfaceContainerLowest) {
                    TrackMap(s.cones, Modifier.fillMaxSize().padding(10.dp), showState = true, dotSize = 2.dp)
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("TRACK", style = MaterialTheme.typography.labelMedium, color = c.inverseOnSurface.copy(alpha = 0.7f))
                    Text(s.trackName, style = MaterialTheme.typography.titleLarge)
                    if (s.car.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("CAR", style = MaterialTheme.typography.labelMedium, color = c.inverseOnSurface.copy(alpha = 0.7f))
                        Text(s.car, style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(s.setupMin?.let { "$it min" } ?: "Live", "setup time", Modifier.weight(1f), supporting = "1 placer")
            StatCard("${s.placed}/${s.coneCount}", "cones placed", Modifier.weight(1f), supporting = "${s.corrected} corrected")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(s.medianOffsetCm?.let { "$it cm" } ?: "–", "median offset", Modifier.weight(1f), supporting = s.maxOffsetCm?.let { "max $it cm" })
            StatCard("${s.verified}", "within ${s.toleranceCm.roundToInt()} cm", Modifier.weight(1f), supporting = "${s.wrongColour} wrong colour")
        }
        Text("Offsets are what the phone measured, not a tape.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        val missing = s.cones.filter { it.state == ConeState.Missing }
        if (missing.isNotEmpty()) Text("Never placed: ${missing.joinToString { it.id.toString() }}", style = MaterialTheme.typography.bodyMedium)
        s.cones.filter { it.state.problem }.forEach {
            Text("Cone ${it.id}: ${problemText(it)}", style = MaterialTheme.typography.bodyMedium)
        }
        Text("Notes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        OutlinedTextField(
            value = notes ?: s.notes,
            onValueChange = { notes = it.take(MAX_NOTES) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            placeholder = { Text("Add notes about this session") },
        )
        BigButton("Save notes", enabled = notes != null && notes != s.notes) {
            scope.launch {
                runCatching { app.tracks.saveNotes(id, notes.orEmpty()) }
                    .onSuccess { session = it; notes = null; error = null }
                    .onFailure { error = it.message }
            }
        }
    }
}
