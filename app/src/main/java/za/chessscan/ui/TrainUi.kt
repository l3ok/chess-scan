package za.chessscan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import za.chessscan.*
import za.chessscan.train.*

/** The arrow to draw for a hint or a revealed answer, if any. */
fun trainArrowMove(t: TrainRun?) = when (t) {
    is PuzzleRun -> t.hint
    is LessonRun -> t.hint
    is DrillRun -> t.hint
    is QuizRun -> if (t.phase == QuizPhase.ANSWERED && t.revealed) t.best else null
    else -> null
}

@Composable
fun TrainPanel(run: TrainRun, state: UiState, c: AppController, onPickAnother: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (run) {
                is PuzzleRun -> PuzzleBody(run, state, c)
                is DrillRun -> DrillBody(run, state, c)
                is QuizRun -> QuizBody(run, state, c)
                is CardRun -> CardBody(run, c)
                is LessonRun -> LessonBody(run, c)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onPickAnother) { Text("Other training") }
                TextButton(onClick = c.trainer::exit) { Text("Back to my board") }
            }
        }
    }
}

@Composable
private fun Heading(title: String, sub: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Status(text: String?) {
    if (!text.isNullOrEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun PuzzleBody(r: PuzzleRun, state: UiState, c: AppController) {
    val sub = buildString {
        append(if (r.puzzle.title.isEmpty()) "Rating ${r.puzzle.rating}" else "Opening trap")
        append("  ·  solved this session: ${r.sessionSolved} of ${r.sessionTried}")
        if (r.repeat) append("  ·  all done before — repeating")
    }
    Heading(r.puzzle.title.ifEmpty { PuzzleThemes.label(if (r.themeKey == PuzzleThemes.MIXED) r.puzzle.themes.firstOrNull() ?: r.themeKey else r.themeKey) }, sub)
    val white = state.position.whiteToMove
    Status(r.feedback ?: "${if (white) "White" else "Black"} to move — find the best move.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (r.over) Button(onClick = c.trainer::nextPuzzle) { Text("Next puzzle") }
        else {
            FilledTonalButton(onClick = c.trainer::puzzleHint, enabled = r.hint == null) { Text("Hint") }
            FilledTonalButton(onClick = c.trainer::puzzleReveal) { Text("Show solution") }
        }
    }
}

@Composable
private fun LessonBody(r: LessonRun, c: AppController) {
    Heading(r.lesson.title, "Theory  ·  step ${r.step + 1} of ${r.lesson.steps.size}")
    Text(r.current.text, style = MaterialTheme.typography.bodyMedium)
    Status(r.feedback ?: if (r.asking) "Your turn: make the move on the board." else null)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!r.finished) Button(onClick = c.trainer::lessonNext, enabled = r.answered) { Text(if (r.step + 1 < r.lesson.steps.size) "Next" else "Finish") }
        else {
            val drill = r.lesson.drill?.let { id -> (Drills.ENDGAMES.let(Drills::group) + Drills.group(Drills.SPARRING)).firstOrNull { it.id == id } }
            val theme = r.lesson.puzzles
            if (drill != null) Button(onClick = { c.trainer.startDrill(drill) }) { Text("Practise it") }
            else if (theme != null) Button(onClick = { c.trainer.startPuzzles(theme) }) { Text("Practise it") }
            FilledTonalButton(onClick = { c.trainer.startLesson(r.lesson) }) { Text("Again") }
        }
    }
}

@Composable
private fun DrillBody(r: DrillRun, state: UiState, c: AppController) {
    val d = r.drill
    Heading(d.title, "You play ${if (d.userWhite) "White" else "Black"}  ·  ${d.goalText}")
    Text(d.note, style = MaterialTheme.typography.bodySmall)
    val o = r.outcome
    when {
        o != null -> {
            Status(o.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = c.trainer::restartDrill) { Text(if (o.success) "Again" else "Try again") }
            }
        }
        else -> {
            val plies = state.game.moves.size - r.startPly
            if (d.moveLimit > 0) Text("Move ${(plies / 2) + 1} of ${d.moveLimit}", style = MaterialTheme.typography.bodySmall)
            Status(if (state.engineToMove) "Stockfish is thinking…" else "Your move.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = c.trainer::drillHint, enabled = !state.engineToMove && r.hint == null) { Text("Hint") }
                FilledTonalButton(onClick = c.trainer::restartDrill) { Text("Restart") }
            }
        }
    }
}

@Composable
private fun QuizBody(r: QuizRun, state: UiState, c: AppController) {
    val sub = if (r.items.size > 1) "Question ${r.index + 1} of ${r.items.size}" else ""
    Heading(r.title, sub)
    val engineDown = state.engineStatus == EngineStatus.FAILED || state.engineStatus == EngineStatus.MISSING
    when (r.phase) {
        QuizPhase.REVIEWING -> {
            LinearProgressIndicator(progress = { if (r.reviewTotal == 0) 0f else r.reviewDone.toFloat() / r.reviewTotal }, modifier = Modifier.fillMaxWidth())
            Text(if (engineDown) "The engine is not running." else "Looking through your game (${r.reviewDone} of ${r.reviewTotal} positions)…", style = MaterialTheme.typography.bodyMedium)
        }
        QuizPhase.ANALYSING -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!engineDown) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(if (engineDown) "The engine is not running." else "Getting the question ready…", style = MaterialTheme.typography.bodyMedium)
            }
            r.items.getOrNull(r.index)?.let { Text(it.label, style = MaterialTheme.typography.bodySmall) }
        }
        QuizPhase.ASKING -> {
            r.items.getOrNull(r.index)?.let { Text(it.label, style = MaterialTheme.typography.bodySmall) }
            Status(r.feedback ?: "Your move.")
            FilledTonalButton(onClick = { c.trainer.quizReveal() }) { Text("Show answer") }
        }
        QuizPhase.ANSWERED -> {
            Status(r.feedback)
            Button(onClick = c.trainer::quizNext) { Text(if (r.index + 1 < r.items.size) "Next question" else "Finish") }
        }
        QuizPhase.FINISHED -> Status(r.feedback)
    }
}

@Composable
private fun CardBody(r: CardRun, c: AppController) {
    if (r.finished) {
        Heading(r.kind.label, "")
        Status("You got ${r.score} of ${r.questions.size}.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(onClick = { c.trainer.startCards(r.kind) }) { Text("Again") } }
        return
    }
    val q = r.questions[r.index]
    Heading(r.kind.label, "Question ${r.index + 1} of ${r.questions.size}  ·  score ${r.score}")
    Text(q.prompt, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    q.choices.forEachIndexed { i, text ->
        val chosen = r.chosen
        val color = when {
            chosen == null -> MaterialTheme.colorScheme.surface
            i == q.correct -> MaterialTheme.colorScheme.primaryContainer
            i == chosen -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surface
        }
        Surface(color = color, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().clickable(enabled = chosen == null) { c.trainer.cardAnswer(i) }) {
            Text(text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (r.chosen != null) {
        Status(if (r.chosen == q.correct) "Correct!" else "Not quite — the answer is highlighted.")
        Button(onClick = c.trainer::cardNext) { Text(if (r.index + 1 < r.questions.size) "Next" else "Finish") }
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))

@Composable
private fun PickRow(title: String, sub: String, trailing: String = "", enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        if (trailing.isNotEmpty()) Text(trailing, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
    }
}

/** The training menu. Everything it lists starts a session on the board; Back to my board returns. */
@Composable
fun TrainDialog(trainer: Trainer, canQuiz: Boolean, canReview: Boolean, dueCount: Int, onDismiss: () -> Unit, onOpenLearn: () -> Unit, onStart: (() -> Unit) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Train") },
        text = { TrainMenu(trainer, canQuiz, canReview, dueCount, onOpenLearn, onStart) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun TrainMenu(trainer: Trainer, canQuiz: Boolean, canReview: Boolean, dueCount: Int, onOpenLearn: () -> Unit, onStart: (() -> Unit) -> Unit) {
    val themes = trainer.themeRows()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        for ((group, lessons) in Lessons.all.groupBy { it.group }) {
            SectionLabel("Theory — $group")
            for (l in lessons) PickRow(l.title, l.blurb, if (trainer.lessonDone(l.id)) "✓" else "") { onStart { trainer.startLesson(l) } }
        }

        SectionLabel("Tactics puzzles (easiest first)")
        PickRow("Mixed puzzles", "A bit of everything", "") { onStart { trainer.startPuzzles(PuzzleThemes.MIXED) } }
        for (t in themes) PickRow(t.label, t.blurb, "${t.solved} / ${t.total}", enabled = t.total > 0) { onStart { trainer.startPuzzles(t.key) } }

        SectionLabel("Endgame drills — play it out against Stockfish")
        for (r in trainer.drillRows(Drills.ENDGAMES)) PickRow(r.drill.title, r.drill.goalText, if (r.done) "✓" else "") { onStart { trainer.startDrill(r.drill) } }

        SectionLabel("Sparring — outplay or hold a tricky position")
        for (r in trainer.drillRows(Drills.SPARRING)) PickRow(r.drill.title, r.drill.goalText, if (r.done) "✓" else "") { onStart { trainer.startDrill(r.drill) } }

        SectionLabel("Your own positions")
        PickRow("Find the best move", "Quiz yourself on the position on the board", enabled = canQuiz) { onStart { trainer.startQuiz() } }
        PickRow("Review this game", "Find your biggest mistakes and try again", enabled = canReview) { onStart { trainer.startReview() } }

        SectionLabel("Openings")
        PickRow("Name the opening", "Ten questions", "") { onStart { trainer.startCards(CardKind.NAME) } }
        PickRow("Opening ideas", "What is each opening trying to do?", "") { onStart { trainer.startCards(CardKind.IDEA) } }
        PickRow("Lines due for review", if (dueCount == 0) "Nothing due — practise a line in Learn first" else "Practise them in Learn", if (dueCount > 0) "$dueCount" else "", enabled = dueCount > 0) { onOpenLearn() }
    }
}
