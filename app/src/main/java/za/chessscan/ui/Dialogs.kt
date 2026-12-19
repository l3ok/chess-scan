package za.chessscan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import za.chessscan.LearnMode
import za.chessscan.AppController
import za.chessscan.online.ClockChoice
import za.chessscan.Palette
import za.chessscan.UpdateUi
import za.chessscan.ReleaseNote
import za.chessscan.Settings
import za.chessscan.ThemeMode
import za.chessscan.chess.*

@Composable
fun PromotionDialog(white: Boolean, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        title = { Text("Promote to") },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (t in listOf(QUEEN, ROOK, BISHOP, KNIGHT)) {
                    Image(
                        painterResource(pieceDrawable(makePiece(t, white))), contentDescription = null,
                        modifier = Modifier.size(56.dp).clickable { onPick(t) },
                    )
                }
            }
        },
    )
}

@Composable
fun NewGameDialog(defaultElo: Int, onDismiss: () -> Unit, onStart: (userWhite: Boolean, Opening, playEngine: Boolean, elo: Int) -> Unit) {
    var side by remember { mutableStateOf("White") }   // White / Black / Random
    var playEngine by remember { mutableStateOf(true) }
    var elo by remember { mutableFloatStateOf(defaultElo.toFloat()) }
    var opening by remember { mutableStateOf(Openings.NONE) }
    var showAll by remember { mutableStateOf(false) }
    val userWhiteForList = side != "Black"
    val list = if (showAll) Openings.all else Openings.forSide(userWhiteForList)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("I play as", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in listOf("White", "Black", "Random")) FilterChip(selected = side == s, onClick = { side = s; opening = Openings.NONE }, label = { Text(s) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Play against Stockfish", Modifier.weight(1f))
                    Switch(checked = playEngine, onCheckedChange = { playEngine = it })
                }
                if (playEngine) {
                    Text("Opponent strength: about ${elo.toInt()} Elo", style = MaterialTheme.typography.bodySmall)
                    Slider(value = elo, onValueChange = { elo = it }, valueRange = 1320f..3190f, steps = 0)
                }
                Text(
                    if (showAll) "Opening (all)" else if (userWhiteForList) "Opening (White's choices)" else "Opening (Black's defences)",
                    style = MaterialTheme.typography.labelLarge,
                )
                LazyColumn(Modifier.heightIn(max = 230.dp)) {
                    items(listOf(Openings.NONE) + list) { o ->
                        Row(Modifier.fillMaxWidth().clickable { opening = o }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = opening == o, onClick = { opening = o })
                            Column {
                                Text(o.name, style = MaterialTheme.typography.bodyMedium)
                                if (o.moves.isNotEmpty()) Text(o.moves, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
                TextButton(onClick = { showAll = !showAll; opening = Openings.NONE }) { Text(if (showAll) "Only my side's openings" else "Show all openings") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val white = when (side) { "White" -> true; "Black" -> false; else -> kotlin.random.Random.nextBoolean() }
                onStart(white, opening, playEngine, elo.toInt())
            }) { Text("Start") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SettingsDialog(settings: Settings, onDismiss: () -> Unit, onChange: (Settings) -> Unit, savedScans: Int = 0, onShareScans: () -> Unit = {}, onWhatsNew: () -> Unit = {}, onCheckUpdate: () -> Unit = {}, checking: Boolean = false, version: Int = 0) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Appearance", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, m) in listOf("Follow phone" to ThemeMode.SYSTEM, "Light" to ThemeMode.LIGHT, "Dark" to ThemeMode.DARK)) {
                        FilterChip(selected = settings.themeMode == m, onClick = { onChange(settings.copy(themeMode = m)) }, label = { Text(label) })
                    }
                }
                Text("Colours", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in Palette.entries) FilterChip(selected = settings.palette == p, onClick = { onChange(settings.copy(palette = p)) }, label = { Text(p.label) })
                }
                Text("Think time per position", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, secs) in listOf("3 s" to 3, "10 s" to 10, "30 s" to 30, "Until I move" to 0)) {
                        FilterChip(selected = settings.thinkSeconds == secs, onClick = { onChange(settings.copy(thinkSeconds = secs)) }, label = { Text(label) })
                    }
                }
                Text("Longer = stronger suggestions, but uses more battery.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Text("Moves to suggest", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (n in listOf(1, 3, 5)) FilterChip(selected = settings.lines == n, onClick = { onChange(settings.copy(lines = n)) }, label = { Text("$n") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show suggestions while I play the engine", Modifier.weight(1f))
                    Switch(checked = settings.showHints, onCheckedChange = { onChange(settings.copy(showHints = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Keep scanned photos on this phone")
                        Text("Photo, corner positions and the board you confirmed, so recognition can be retrained on your own set. Nothing is uploaded unless you share it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Switch(checked = settings.saveSamples, onCheckedChange = { onChange(settings.copy(saveSamples = it)) })
                }
                Text("Updates", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Check for updates when the app opens", Modifier.weight(1f))
                    Switch(checked = settings.autoUpdateCheck, onCheckedChange = { onChange(settings.copy(autoUpdateCheck = it)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCheckUpdate, enabled = !checking) { Text(if (checking) "Checking…" else "Check now") }
                    if (version > 0) Text("Installed: version $version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
                OutlinedTextField(
                    value = settings.updateToken, onValueChange = { onChange(settings.copy(updateToken = it.trim())) },
                    label = { Text("GitHub token (private repository only)") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = onWhatsNew) { Text("What's new") }
                if (savedScans > 0) TextButton(onClick = onShareScans) { Text("Share $savedScans saved scan${if (savedScans == 1) "" else "s"} (zip)") }
            }
        },
    )
}

@Composable
fun LearnDialog(onDismiss: () -> Unit, due: List<za.chessscan.train.DueOpening> = emptyList(), onStart: (Opening, userWhite: Boolean, LearnMode) -> Unit) {
    var white by remember { mutableStateOf(true) }
    var mode by remember { mutableStateOf(LearnMode.STUDY) }
    var picked by remember { mutableStateOf<Opening?>(null) }
    var showAll by remember { mutableStateOf(false) }
    val list = if (showAll) Openings.all else Openings.forSide(white)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Learn an opening") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("I play as", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = white, onClick = { white = true; picked = null }, label = { Text("White") })
                    FilterChip(selected = !white, onClick = { white = false; picked = null }, label = { Text("Black") })
                }
                Text("How", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == LearnMode.STUDY, onClick = { mode = LearnMode.STUDY }, label = { Text("Study") })
                    FilterChip(selected = mode == LearnMode.PRACTICE, onClick = { mode = LearnMode.PRACTICE }, label = { Text("Practice") })
                    FilterChip(selected = mode == LearnMode.TEST, onClick = { mode = LearnMode.TEST }, label = { Text("Test") })
                }
                Text(
                    when (mode) {
                        LearnMode.STUDY -> "Step through the line with Next and Back."
                        LearnMode.PRACTICE -> "Play your side from memory. Hint shows the move; two wrong tries show it automatically."
                        LearnMode.TEST -> "Play your side from memory with no hints. Wrong tries are counted."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                )
                if (due.isNotEmpty()) {
                    Text("Due for review — tap to practise", style = MaterialTheme.typography.labelLarge)
                    for (d in due.take(4)) TextButton(onClick = { onStart(d.opening, d.userWhite, LearnMode.PRACTICE) }) {
                        Text("${d.opening.name} (${if (d.userWhite) "White" else "Black"})", maxLines = 1)
                    }
                    if (due.size > 4) Text("…and ${due.size - 4} more", style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn(Modifier.heightIn(max = 230.dp)) {
                    items(list) { o ->
                        Row(Modifier.fillMaxWidth().clickable { picked = o }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = picked == o, onClick = { picked = o })
                            Column {
                                Text(o.name, style = MaterialTheme.typography.bodyMedium)
                                Text(o.moves, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
                TextButton(onClick = { showAll = !showAll; picked = null }) { Text(if (showAll) "Only my side's openings" else "Show all openings") }
            }
        },
        confirmButton = { TextButton(enabled = picked != null, onClick = { picked?.let { onStart(it, white, mode) } }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun WhatsNewDialog(notes: List<ReleaseNote>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's new") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (n in notes) {
                    Text(n.title, style = MaterialTheme.typography.titleSmall)
                    for (i in n.items) Text("•  $i", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}

@Composable
fun UpdateDialog(u: UpdateUi, c: AppController) {
    val info = u.available ?: return
    val mb = if (info.sizeBytes > 0) " (${info.sizeBytes / 1_000_000} MB)" else ""
    AlertDialog(
        onDismissRequest = { if (u.progress == null) c.dismissUpdate() },
        title = { Text("Version ${info.version} is available") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (info.notes.isNotBlank()) Text(info.notes, style = MaterialTheme.typography.bodyMedium)
                when {
                    u.progress != null -> {
                        LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
                        Text("Downloading… ${(u.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                    u.ready != null -> Text("Downloaded. Tap Install; Android asks you to confirm and the app restarts.", style = MaterialTheme.typography.bodySmall)
                    else -> Text("Download$mb and install over the current version. Your settings are kept.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when {
                u.progress != null -> TextButton(onClick = c::cancelUpdateDownload) { Text("Cancel download") }
                u.ready != null -> TextButton(onClick = c::installUpdate) { Text("Install") }
                else -> TextButton(onClick = c::startUpdateDownload) { Text("Download") }
            }
        },
        dismissButton = {
            if (u.progress == null) Row {
                TextButton(onClick = { c.dismissUpdate(skip = true) }) { Text("Skip this version") }
                TextButton(onClick = { c.dismissUpdate() }) { Text("Later") }
            }
        },
    )
}

@Composable
fun OnlineDialog(onDismiss: () -> Unit, onCreate: (color: String, ClockChoice) -> Unit, onJoin: (String) -> Unit, onQuick: (ClockChoice) -> Unit) {
    var side by remember { mutableStateOf("random") }
    var clock by remember { mutableStateOf(ClockChoice.RAPID10) }
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Play online") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Game settings", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, v) in listOf("White" to "w", "Black" to "b", "Random" to "random")) FilterChip(selected = side == v, onClick = { side = v }, label = { Text(label) })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in ClockChoice.entries) FilterChip(selected = clock == c, onClick = { clock = c }, label = { Text(c.label) })
                }
                Text("Clock: minutes, or minutes + seconds added per move.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                Button(onClick = { onCreate(side, clock) }, modifier = Modifier.fillMaxWidth()) { Text("Create a game and invite a friend") }
                Button(onClick = { onQuick(clock) }, modifier = Modifier.fillMaxWidth()) { Text("Find an opponent now") }
                Text("(Side applies to invitations. A quick match picks colours at random.)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                HorizontalDivider()
                Text("Have a code?", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = code, onValueChange = { code = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6) },
                        label = { Text("Game code") }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                    Button(onClick = { onJoin(code) }, enabled = code.length == 6) { Text("Join") }
                }
            }
        },
    )
}
