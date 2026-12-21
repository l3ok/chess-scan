package za.chessscan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import za.chessscan.*
import za.chessscan.chess.*
import za.chessscan.engine.Eval
import za.chessscan.online.ClockChoice
import za.chessscan.train.*

fun describe(eval: Eval): String = when {
    eval.mate != null -> if (eval.mate > 0) "White mates in ${eval.mate}" else "Black mates in ${-eval.mate}"
    kotlin.math.abs(eval.cp) < 25 -> "Equal position"
    else -> {
        val side = if (eval.cp > 0) "White" else "Black"
        val a = kotlin.math.abs(eval.cp)
        when {
            a < 80 -> "$side is slightly better"
            a < 200 -> "$side is better"
            a < 500 -> "$side is clearly better"
            else -> "$side is winning"
        }
    }
}

@Composable
fun MainScreen(state: UiState, c: AppController, onScan: () -> Unit, savedScans: () -> Int = { 0 }, onShareScans: () -> Unit = {}, onCheckUpdate: () -> Unit = {}, version: Int = 0, onShareText: (String) -> Unit = {}) {
    var showNewGame by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showLearn by remember { mutableStateOf(false) }
    var showOnline by remember { mutableStateOf(false) }
    var showTrain by remember { mutableStateOf(false) }
    val learn = state.learn
    val train = state.train
    val online = state.online
    val pos = state.position
    val analysis = state.analysis
    val best = analysis?.lines?.firstOrNull()?.eval
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); c.dismissMessage() }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (online == null) Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onScan, modifier = Modifier.weight(1f)) { Text("Scan photo", maxLines = 1) }
                    FilledTonalButton(onClick = { showNewGame = true }, modifier = Modifier.weight(1f)) { Text("New game", maxLines = 1) }
                    FilledTonalButton(onClick = { c.openEditor() }, modifier = Modifier.weight(1f)) { Text("Edit board", maxLines = 1) }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Chess Scan", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { showLearn = true }, enabled = online == null) { Text("Learn") }
                TextButton(onClick = { showTrain = true }, enabled = online == null) { Text("Train") }
                TextButton(onClick = { showOnline = true }, enabled = online == null) { Text("Online") }
                TextButton(onClick = { showSettings = true }) { Text("Settings") }
            }

            Banner(state)

            if (learn == null && online == null && train == null) {
                if (state.settings.showHints) {
                    ScoreHeader(best, analysis?.depth ?: 0, state)
                    EvalBar(best)
                }
            }
            if (online != null && online.phase != OnlinePhase.SEARCHING) PlayerBar(online, state, c, top = true)

            val trainHint = trainArrowMove(train) ?: online?.hint
            val arrows = remember(analysis, learn?.hint, trainHint) {
                trainHint?.let { listOf(BoardArrow(it.from, it.to, LineColors[0], "")) } ?: learn?.hint?.let { listOf(BoardArrow(it.from, it.to, LineColors[0], "")) } ?: analysis?.lines.orEmpty().mapNotNull { l ->
                    val m = Move.fromUci(l.moves.first()) ?: return@mapNotNull null
                    BoardArrow(m.from, m.to, LineColors[(l.rank - 1).coerceIn(0, 4)], l.rank.toString())
                }
            }
            BoardView(
                board = remember(pos) { pos.board.toList() },
                flipped = state.flipped,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                lastMove = state.game.lastMove,
                selected = state.selected,
                targets = state.targets,
                checkSquare = if (state.problems.isEmpty() && pos.isInCheck()) pos.kingSquare(pos.whiteToMove) else -1,
                arrows = arrows,
                onTap = c::onSquareTap,
            )

            if (online != null && online.phase != OnlinePhase.SEARCHING) PlayerBar(online, state, c, top = false)
            if (online != null) OnlinePanel(online, state, c, onShareText)
            else if (train != null) TrainPanel(train, state, c) { showTrain = true }
            else if (learn != null) LearnPanel(learn, state, c) { showLearn = true }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Next to move:", style = MaterialTheme.typography.labelLarge)
                FilterChip(selected = pos.whiteToMove, onClick = { c.setSideToMove(true) }, label = { Text("White") })
                FilterChip(selected = !pos.whiteToMove, onClick = { c.setSideToMove(false) }, label = { Text("Black") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { c.flipBoard() }) { Text("Flip") }
                TextButton(onClick = { c.undo() }, enabled = state.game.moves.isNotEmpty()) { Text("◀ Back") }
                TextButton(onClick = { c.redo() }, enabled = state.canForward) { Text("▶") }
            }

            if (learn == null && online == null && train == null) BestMoves(state, c)

            if (state.game.moves.isNotEmpty()) {
                Text(state.game.moveText(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
            }
            if (train == null) state.vsEngine?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Playing ${if (it.userWhite) "White" else "Black"} against Stockfish (about ${it.elo} Elo)",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { c.endEngineGame() }) { Text("Stop playing") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    state.promotion?.let { PromotionDialog(pos.whiteToMove, onPick = c::choosePromotion, onCancel = c::cancelPromotion) }
    if (showNewGame) NewGameDialog(state.settings.opponentElo, onDismiss = { showNewGame = false }) { white, opening, vs, elo ->
        showNewGame = false
        c.updateSettings(state.settings.copy(opponentElo = elo))
        c.newGame(white, opening, vs, elo)
    }
    if (showOnline) OnlineDialog(onDismiss = { showOnline = false },
        onCreate = { color, clock -> showOnline = false; c.onlineCreate(color, clock) },
        onJoin = { code -> showOnline = false; c.onlineJoin(code) },
        onQuick = { clock -> showOnline = false; c.onlineQuickMatch(clock) })
    if (showTrain) TrainDialog(c.trainer, canQuiz = PositionValidator.validate(pos).isEmpty() && pos.legalMoves().isNotEmpty(), canReview = state.game.moves.size >= 4,
        dueCount = c.trainer.dueOpenings().size, onDismiss = { showTrain = false }, onOpenLearn = { showTrain = false; showLearn = true },
        onStart = { start -> showTrain = false; start() })
    if (showLearn) LearnDialog(onDismiss = { showLearn = false }, due = c.trainer.dueOpenings()) { opening, white, mode ->
        showLearn = false
        c.startLearning(opening, white, mode)
    }
    if (showSettings) SettingsDialog(state.settings, onDismiss = { showSettings = false }, onChange = c::updateSettings, savedScans = savedScans(), onShareScans = onShareScans, onWhatsNew = { showSettings = false; c.showWhatsNew() }, onCheckUpdate = onCheckUpdate, checking = state.update.checking, version = version)
}

@Composable
private fun Banner(state: UiState) {
    val texts = ArrayList<Pair<String, Boolean>>()   // text, isError
    when (state.engineStatus) {
        EngineStatus.MISSING -> texts.add("The chess engine is not installed in this build, so there is no analysis." to true)
        EngineStatus.FAILED -> texts.add("The engine stopped. Make a move or change the position to restart it." to true)
        else -> {}
    }
    state.problems.forEach { texts.add(it to true) }
    state.result?.let { texts.add(it to false) }
    texts.forEach { (t, err) ->
        Surface(
            color = if (err) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth(),
        ) { Text(t, Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun ScoreHeader(best: Eval?, depth: Int, state: UiState) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            best?.text() ?: "–", fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Column(Modifier.padding(bottom = 6.dp)) {
            Text(
                when {
                    best != null -> describe(best)
                    state.engineToMove && state.thinking -> "Engine is thinking…"
                    state.problems.isNotEmpty() || state.result != null -> "No evaluation"
                    state.engineStatus == EngineStatus.READY || state.engineStatus == EngineStatus.STARTING -> "Analysing…"
                    else -> "No evaluation"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            val a = state.analysis
            Text(
                buildString {
                    append("Positive = White ahead (pawns)")
                    if (a != null && a.depth > 0) append(" · depth ${a.depth}")
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
fun EvalBar(eval: Eval?) {
    val share = (eval?.whiteShare() ?: 0.5).coerceIn(0.03, 0.97)
    Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFF222222))) {
        Box(Modifier.weight(share.toFloat()).fillMaxHeight().background(Color(0xFFF2F2F2)))
        Box(Modifier.weight((1 - share).toFloat()).fillMaxHeight())
    }
}

@Composable
private fun BestMoves(state: UiState, c: AppController) {
    val a = state.analysis
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Best moves", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (state.thinking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else if (a != null) Text("done", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Text("Suggestions", style = MaterialTheme.typography.bodySmall)
        Switch(
            checked = state.settings.showHints, onCheckedChange = { c.updateSettings(state.settings.copy(showHints = it)) },
            modifier = Modifier.padding(start = 6.dp),
        )
    }
    if (!state.settings.showHints) {
        Text("Suggestions are off.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
        return
    }
    if (a == null || a.lines.isEmpty()) {
        Text(
            when {
                state.engineToMove -> "Waiting for the engine's reply…"
                state.problems.isNotEmpty() -> "Fix the position to get suggestions."
                state.result != null -> "Game over."
                else -> "Thinking…"
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary,
        )
        return
    }
    val pos = state.position
    for (line in a.lines) {
        val pv = remember(a.depth, line, pos) { PvFormat.format(pos, line.moves) } ?: continue
        val color = LineColors[(line.rank - 1).coerceIn(0, 4)]
        Surface(
            shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().clickable(enabled = !state.engineToMove) { c.playSuggestion(line.rank) },
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                    Text(line.rank.toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(pv.firstSan, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(pv.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.secondary)
                }
                Text(line.eval.text(), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            }
        }
    }
    Text("Tap a suggestion to play it. Scores are from White's side.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
}

@Composable
private fun LearnPanel(l: LearnState, state: UiState, c: AppController, onPickAnother: () -> Unit) {
    val container = MaterialTheme.colorScheme.secondaryContainer
    Surface(color = container, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${l.opening.name}${if (l.opening.eco.isNotEmpty()) " (${l.opening.eco})" else ""}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "You play ${if (l.userWhite) "White" else "Black"} · " + when (l.mode) {
                    LearnMode.STUDY -> "Study"; LearnMode.PRACTICE -> "Practice"; LearnMode.TEST -> "Test"
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (l.mode == LearnMode.STUDY || l.finished) OpeningIdeas.of(l.opening.name)?.let { Text("Idea: $it", style = MaterialTheme.typography.bodySmall) }
            if (l.mode != LearnMode.STUDY) {
                LinearProgressIndicator(progress = { l.userMovesDone.toFloat() / l.userMovesTotal }, modifier = Modifier.fillMaxWidth())
                Text("Your moves: ${l.userMovesDone} of ${l.userMovesTotal}   ·   wrong tries: ${l.mistakes}", style = MaterialTheme.typography.bodySmall)
            } else {
                LinearProgressIndicator(progress = { l.index.toFloat() / l.line.size }, modifier = Modifier.fillMaxWidth())
                Text("Move ${l.index} of ${l.line.size}", style = MaterialTheme.typography.bodySmall)
            }
            val status = l.feedback ?: when {
                l.userTurn -> "Your move — play the book move."
                l.mode == LearnMode.STUDY -> "Press Next to see the line."
                else -> ""
            }
            if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (l.finished) {
                    if (l.mode == LearnMode.STUDY) Button(onClick = { c.learnRestart(LearnMode.PRACTICE) }) { Text("Practise it") }
                    else Button(onClick = { c.learnRestart() }) { Text("Again") }
                    FilledTonalButton(onClick = c::learnPlayOn) { Text("Play on") }
                    if (l.mode == LearnMode.STUDY) FilledTonalButton(onClick = c::learnBack) { Text("Back") }
                } else when (l.mode) {
                    LearnMode.STUDY -> {
                        FilledTonalButton(onClick = c::learnBack, enabled = l.index > 0) { Text("Back") }
                        Button(onClick = c::learnNext) { Text("Next") }
                    }
                    LearnMode.PRACTICE -> {
                        FilledTonalButton(onClick = c::learnHint, enabled = l.userTurn && l.hint == null) { Text("Hint") }
                        FilledTonalButton(onClick = { c.learnRestart() }) { Text("Restart") }
                    }
                    LearnMode.TEST -> FilledTonalButton(onClick = { c.learnRestart() }) { Text("Restart") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onPickAnother) { Text("Other opening") }
                TextButton(onClick = c::exitLearning) { Text("Exit to analysis") }
            }
        }
    }
}

private fun formatClock(ms: Long): String {
    val total = (ms + 999) / 1000
    val h = total / 3600; val m = (total % 3600) / 60; val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Name and clock of one player, shown above (the opponent) and below (you) the board. */
@Composable
private fun PlayerBar(o: OnlineUi, state: UiState, c: AppController, top: Boolean) {
    // The side drawn at the top is the one that is not at the bottom: you are at the bottom unless the board is flipped.
    val white = if (top) !o.youWhite else o.youWhite
    val label = (if (white) "White" else "Black") + if (top) "" else " (you)"
    var now by remember { mutableLongStateOf(c.nowMs()) }
    if (o.clock != null && o.active) LaunchedEffect(o.receivedAtMs, o.phase) {
        while (true) { now = c.nowMs(); kotlinx.coroutines.delay(250) }
    }
    val toMove = state.position.whiteToMove == white && o.active
    val ms = o.remainingMs(white, state.position.whiteToMove, now)
    Surface(
        color = if (toMove) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label + if (top && !o.opponentConnected && o.active) " — disconnected" else "", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            if (ms != null) Text(formatClock(ms), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (ms < 20_000 && toMove) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun OnlinePanel(o: OnlineUi, state: UiState, c: AppController, onShareText: (String) -> Unit) {
    var confirmResign by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (o.phase) {
                OnlinePhase.CONNECTING -> {
                    Text("Connecting…", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = c::onlineLeave) { Text("Cancel") }
                }
                OnlinePhase.SEARCHING -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Looking for an opponent…", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Matching with someone who chose the same clock (${ClockChoice.entries.firstOrNull { it.key == o.clockKey }?.label ?: o.clockKey}). This waits up to two minutes.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = c::onlineLeave) { Text("Cancel") }
                }
                OnlinePhase.WAITING -> {
                    Text("Waiting for your opponent", style = MaterialTheme.typography.titleMedium)
                    Text("Share this code. They open Chess Scan, tap Online and enter it.", style = MaterialTheme.typography.bodySmall)
                    Text(o.code ?: "", fontSize = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("You play ${if (o.youWhite) "White" else "Black"}.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val code = o.code ?: return@Button
                            onShareText("Play chess with me in Chess Scan! Game code: $code" + (o.link?.let { "\n$it" } ?: ""))
                        }) { Text("Share invite") }
                        TextButton(onClick = c::onlineLeave) { Text("Cancel game") }
                    }
                }
                OnlinePhase.PLAYING -> {
                    val myTurn = state.position.whiteToMove == o.youWhite
                    Text(
                        when {
                            !o.connected -> "Reconnecting…"
                            myTurn -> "Your move"
                            else -> "Opponent's move"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text("You play ${if (o.youWhite) "White" else "Black"} · game ${o.code}. Engine help is off unless your opponent gifts you a hint.", style = MaterialTheme.typography.bodySmall)
                    if (o.drawOfferedByYou == false) {
                        Text("Your opponent offers a draw.", fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = c::onlineAcceptDraw) { Text("Accept") }
                            FilledTonalButton(onClick = c::onlineDeclineDraw) { Text("Decline") }
                        }
                    } else if (o.drawOfferedByYou == true) Text("Draw offered — waiting for an answer.", style = MaterialTheme.typography.bodyMedium)
                    if (o.hintsOpponentHas > 0) Text("Your opponent holds ${o.hintsOpponentHas} hint${if (o.hintsOpponentHas == 1) "" else "s"} from you.", style = MaterialTheme.typography.bodySmall)
                    if (o.hintsHave > 0) Text("Your opponent gave you ${o.hintsHave} hint${if (o.hintsHave == 1) "" else "s"}. Use one on your own turn.", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (o.hintsHave > 0) Button(onClick = c::onlineUseHint, enabled = myTurn && !o.hintBusy) { Text(if (o.hintBusy) "Thinking…" else "Use hint (${o.hintsHave})") }
                        FilledTonalButton(onClick = c::onlineGiftHint, enabled = o.giftsLeft > 0) { Text("Gift a hint (${o.giftsLeft} left)") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { confirmResign = true }) { Text("Resign") }
                        FilledTonalButton(onClick = c::onlineOfferDraw, enabled = o.drawOfferedByYou == null) { Text("Offer draw") }
                    }
                }
                OnlinePhase.FINISHED -> {
                    Text(state.result ?: "Game over", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = c::onlineLeave) { Text("Close and analyse the game") }
                }
            }
        }
    }
    if (confirmResign) AlertDialog(
        onDismissRequest = { confirmResign = false },
        title = { Text("Resign this game?") },
        confirmButton = { TextButton(onClick = { confirmResign = false; c.onlineResign() }) { Text("Resign") } },
        dismissButton = { TextButton(onClick = { confirmResign = false }) { Text("Keep playing") } },
    )
}
