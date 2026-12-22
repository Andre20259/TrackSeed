package ei.ulo.trackseedmobile.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ei.ulo.trackseedmobile.TrackSeedApplication
import ei.ulo.trackseedmobile.data.ActiveSession
import ei.ulo.trackseedmobile.data.AppSettings
import ei.ulo.trackseedmobile.data.ConeColor
import ei.ulo.trackseedmobile.data.ConeState
import ei.ulo.trackseedmobile.data.Session
import ei.ulo.trackseedmobile.data.TrackRepository
import ei.ulo.trackseedmobile.data.TrackType
import ei.ulo.trackseedmobile.data.formatDay
import ei.ulo.trackseedmobile.ui.components.ConeDot
import ei.ulo.trackseedmobile.ui.components.NoticeCard
import ei.ulo.trackseedmobile.ui.components.TabHeader
import ei.ulo.trackseedmobile.ui.components.TrackCard
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 02 Home
@Composable
fun HomeScreen(app: TrackSeedApplication, onContinue: () -> Unit, onOpenTrack: (String) -> Unit, onSeeAll: () -> Unit) {
    // Read again each time Home is shown, so a track downloaded meanwhile appears.
    val downloaded = remember { app.tracks.downloaded() }
    val live by app.live.state.collectAsStateWithLifecycle()
    var discarding by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TabHeader("TrackSeed", "FS Team Leiria") }
        live.problem?.let { item { NoticeCard(it, "OK", Modifier.padding(horizontal = 16.dp)) { app.live.dismissProblem() } } }
        val session = live.session
        if (session != null) {
            item { SessionCard(session, connectionText(live), Modifier.padding(horizontal = 16.dp)) }
            item {
                Button(onClick = onContinue, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(56.dp)) {
                    Icon(Icons.Outlined.ViewInAr, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Continue placing", style = MaterialTheme.typography.titleMedium)
                }
            }
        } else {
            item { Text("No session open. Choose a track to start one.", Modifier.padding(horizontal = 16.dp)) }
            if (live.waiting > 0) {
                item { NoticeCard("${live.waiting} actions are waiting for a connection to the server.", null, Modifier.padding(horizontal = 16.dp)) }
            }
        }
        if (session != null || live.waiting > 0) {
            item { TextButton(onClick = { discarding = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Discard from this phone") } }
        }
        item {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Downloaded tracks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onSeeAll) { Text("See all") }
            }
        }
        if (downloaded.isEmpty()) {
            item {
                Text(
                    "No tracks on this phone yet. Open one in Tracks and download it to use it without a connection.",
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(downloaded.take(3), key = { it.summary.id }) { t ->
            TrackCard(t.summary.name, "${t.summary.coneCount} cones · uploaded ${t.summary.uploadedDay}", true, t.cones) {
                onOpenTrack(t.summary.id)
            }
        }
    }

    if (discarding) AlertDialog(
        onDismissRequest = { discarding = false },
        title = { Text("Discard this session?") },
        text = {
            Text(
                (if (live.waiting > 0) "${live.waiting} actions never reached the server and are lost for good. " else "") +
                    "What the server already has stays there; end that session in the dashboard.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                discarding = false
                app.live.discard()
            }) { Text("Discard", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { discarding = false }) { Text("Keep") } },
    )
}

@Composable
private fun SessionCard(session: ActiveSession, connection: String, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val progress = if (session.cones.isEmpty()) 0f else session.done / session.cones.size.toFloat()
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = c.inverseSurface, contentColor = c.inverseOnSurface),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("OPEN SESSION · ${connection.uppercase()}", style = MaterialTheme.typography.labelLarge, color = c.inverseOnSurface.copy(alpha = 0.7f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(session.trackName, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.headlineSmall, color = c.inversePrimary)
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = c.inversePrimary,
                trackColor = c.inverseOnSurface.copy(alpha = 0.2f),
            )
            Spacer(Modifier.height(8.dp))
            Text("${session.done} of ${session.cones.size} cones placed", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                ConeColor.entries.forEach { color ->
                    val all = session.cones.filter { it.color == color }
                    if (all.isNotEmpty()) ConeCount(color, "${all.count { it.state != ConeState.Planned }}/${all.size}")
                }
            }
        }
    }
}

@Composable
internal fun ConeCount(color: ConeColor, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ConeDot(color, 14.dp * color.scale)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

// 03 Tracks
@Composable
fun TracksScreen(repo: TrackRepository, onOpenTrack: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<TrackType?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf<TrackRepository.TrackList?>(null) }
    LaunchedEffect(reload) { list = repo.list() }

    val tracks = list?.tracks.orEmpty()
    // Thumbnails need cones, which the list does not include: use the downloaded copies.
    val local = remember(list) { repo.downloaded().associate { it.summary.id to it.cones } }
    val shown = tracks.filter { (filter == null || it.type == filter) && it.name.contains(query.trim(), ignoreCase = true) }

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TabHeader("Tracks", if (list == null) "Loading…" else "Team library · ${tracks.size} tracks") }
        list?.offlineReason?.let { reason ->
            item { NoticeCard("${reason.trimEnd('.')}. Showing the tracks downloaded on this phone.", "Retry", Modifier.padding(horizontal = 16.dp)) { list = null; reload++ } }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                placeholder = { Text("Search tracks") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = CircleShape,
            )
        }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All") })
                TrackType.entries.forEach { t ->
                    FilterChip(selected = filter == t, onClick = { filter = t }, label = { Text(t.short) })
                }
            }
        }
        if (list == null) {
            item { LinearProgressIndicator(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) }
        }
        items(shown, key = { it.id }) { t ->
            TrackCard(t.name, "${t.metaLine} · ${t.uploadedDay}", t.downloaded, local[t.id]) { onOpenTrack(t.id) }
        }
        if (list != null && shown.isEmpty()) {
            item {
                Text(
                    when {
                        tracks.isNotEmpty() -> "No tracks match"
                        list?.offlineReason != null -> "No tracks downloaded on this phone yet."
                        else -> "No tracks yet. Upload one from the dashboard."
                    },
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// 11 History
@Composable
fun HistoryScreen(repo: TrackRepository, onOpen: (String) -> Unit) {
    var reload by remember { mutableIntStateOf(0) }
    var sessions by remember { mutableStateOf<List<Session>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var car by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Session?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) {
        runCatching { repo.sessions() }.onSuccess { sessions = it; error = null }.onFailure { error = it.message }
    }
    val all = sessions.orEmpty()
    val shown = all.filter { car == null || it.car == car }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TabHeader("History", sessions?.let { "${it.size} sessions" }) }
        error?.let { item { NoticeCard(it, "Retry", Modifier.padding(horizontal = 16.dp)) { reload++ } } }
        if (sessions == null && error == null) item { LinearProgressIndicator(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) }
        val cars = all.map { it.car }.filter { it.isNotEmpty() }.distinct()
        if (cars.isNotEmpty()) item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = car == null, onClick = { car = null }, label = { Text("All cars") })
                cars.forEach { c -> FilterChip(selected = car == c, onClick = { car = c }, label = { Text(c) }) }
            }
        }
        items(shown, key = { it.id }) { s ->
            SwipeToDelete(onDelete = { deleting = s }) {
                ElevatedCard(onClick = { onOpen(s.id) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(s.trackName, style = MaterialTheme.typography.titleMedium) },
                        supportingContent = {
                            Text("${formatDay(s.startedAt)} · ${s.setupMin?.let { "setup $it min" } ?: "live"} · ${s.placed}/${s.coneCount} cones")
                        },
                        trailingContent = {
                            if (s.car.isNotEmpty()) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                                Text(s.car, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
        if (sessions != null) item {
            Text(
                if (all.isEmpty()) "No sessions yet." else "Swipe left on a session to delete it",
                Modifier.fillMaxWidth().padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this session?") },
            text = { Text("The report of ${s.trackName} (${formatDay(s.startedAt)}) is deleted for the whole team. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { runCatching { repo.deleteSession(s.id) }.onFailure { error = it.message }.onSuccess { reload++ } }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
            state.reset() // the card comes back: deleting still has to be confirmed
        }
    }
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.padding(horizontal = 16.dp),
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer, CardDefaults.elevatedShape)
                    .padding(end = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}

// 12 Settings
@Composable
fun SettingsScreen(app: TrackSeedApplication) {
    val settings = app.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(settings.serverUrl) }
    var token by remember { mutableStateOf(settings.teamToken) }
    var placer by rememberSaveable { mutableStateOf(settings.placer) }
    var tolerance by remember { mutableFloatStateOf(settings.toleranceCm.toFloat()) }
    var markerWidth by remember { mutableFloatStateOf(settings.markerWidthM) }
    var haptics by remember { mutableStateOf(settings.haptics) }
    var arrow by remember { mutableStateOf(settings.arrow) }
    var detectCones by remember { mutableStateOf(settings.detectCones) }
    var saveImages by remember { mutableStateOf(settings.saveImages) }
    var images by remember { mutableIntStateOf(app.dataset.count) }
    var clearing by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { app.dataset.export(it) } }
            }
            val text = if (result.isSuccess) "Pictures exported" else "Export failed: ${result.exceptionOrNull()?.message}"
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { TabHeader("Settings") }
        item { SectionLabel("Server") }
        item {
            SettingsCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = server,
                        onValueChange = {
                            server = it
                            settings.serverUrl = it
                        },
                        label = { Text("Backend address") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = token,
                        onValueChange = {
                            token = it
                            settings.teamToken = it
                        },
                        label = { Text("Team token (if the server asks for one)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Emulator or USB phone: ${AppSettings.DEFAULT_SERVER} after running " +
                            "\"adb reverse tcp:3000 tcp:3000\" on the PC. Phone on Wi-Fi: the PC's address, " +
                            "e.g. http://192.168.1.20:3000, with the backend started with HOST=0.0.0.0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { SectionLabel("Placement") }
        item {
            SettingsCard {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = placer,
                        onValueChange = {
                            placer = it.take(80)
                            settings.placer = placer.trim()
                        },
                        label = { Text("Placer's name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Position tolerance", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text("${tolerance.roundToInt()} cm", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = tolerance,
                        onValueChange = { tolerance = it },
                        onValueChangeFinished = { settings.toleranceCm = tolerance.roundToInt() },
                        valueRange = 5f..30f,
                        steps = 4,
                    )
                    Text("Used from the next session on.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Text("Printed markers", style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("A3 · 27 cm" to AppSettings.MARKER_A3_M, "A4 · 18 cm" to AppSettings.MARKER_A4_M).forEach { (label, width) ->
                            FilterChip(selected = markerWidth == width, label = { Text(label) }, onClick = {
                                markerWidth = width
                                settings.markerWidthM = width
                            })
                        }
                    }
                    Text(
                        "Measure the black frame: a different size puts every cone in the wrong place.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                SwitchRow("Haptic feedback", haptics) {
                    haptics = it
                    settings.haptics = it
                }
                HorizontalDivider()
                SwitchRow("Guide arrow in AR", arrow) {
                    arrow = it
                    settings.arrow = it
                }
            }
        }
        item { SectionLabel("Data") }
        item {
            SettingsCard {
                ListItem(
                    headlineContent = { Text("Offline tracks") },
                    trailingContent = {
                        Text(remember { String.format(Locale.US, "%d · %.0f KB", app.tracks.downloaded().size, app.tracks.downloadedBytes() / 1024.0) })
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                HorizontalDivider()
                SwitchRow("Find and check cones with the camera", detectCones) {
                    detectCones = it
                    settings.detectCones = it
                }
                SwitchRow("Keep a picture of each cone, for training", saveImages) {
                    saveImages = it
                    settings.saveImages = it
                }
                ListItem(
                    headlineContent = { Text("$images pictures") },
                    supportingContent = { Text(remember(images) { String.format(Locale.US, "%.1f MB, on this phone only", app.dataset.bytes / 1e6) }) },
                    trailingContent = {
                        Row {
                            TextButton(enabled = images > 0, onClick = { export.launch("trackseed-cones.zip") }) { Text("Export") }
                            TextButton(enabled = images > 0, onClick = { clearing = true }) { Text("Delete") }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Delete $images pictures?") },
        text = { Text("Export them first if you still need them for training. This cannot be undone.") },
        confirmButton = {
            TextButton(onClick = {
                clearing = false
                app.dataset.clear()
                images = app.dataset.count
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    ElevatedCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) { content() }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
