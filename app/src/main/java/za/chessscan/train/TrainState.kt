package za.chessscan.train

import za.chessscan.chess.Move
import za.chessscan.chess.Opening

/** What the Train feature is doing right now; at most one at a time (see UiState.train). */
sealed interface TrainRun

/** Solving a tactics puzzle. [line] is solver, reply, solver, ...; [index] points at the solver move to find. */
data class PuzzleRun(
    val puzzle: Puzzle,
    val themeKey: String,
    val line: List<Move>,
    val index: Int = 0,
    val mistakes: Int = 0,
    val hints: Int = 0,
    val hint: Move? = null,
    val feedback: String? = null,
    val solved: Boolean = false,
    val revealed: Boolean = false,
    val sessionSolved: Int = 0,
    val sessionTried: Int = 0,
    /** Every puzzle of the theme was solved before, so this one is a repeat. */
    val repeat: Boolean = false,
) : TrainRun {
    val over: Boolean get() = solved || revealed
}

data class DrillOutcome(val success: Boolean, val text: String)

/** A drill is an ordinary game against the engine (UiState.vsEngine) plus a goal that is checked after every move. */
data class DrillRun(
    val drill: Drill,
    /** Plies already on the board when the drill began (sparring starts from an opening line). */
    val startPly: Int,
    val hint: Move? = null,
    val hints: Int = 0,
    val outcome: DrillOutcome? = null,
) : TrainRun

enum class QuizPhase { REVIEWING, ANALYSING, ASKING, ANSWERED, FINISHED }

/** [played] / [lossCp] are only set when the position comes from a game review. */
data class QuizItem(val fen: String, val label: String, val played: String? = null, val lossCp: Int? = null)

/** "Find the best move" questions: the engine's top lines decide which answers count. */
data class QuizRun(
    val title: String,
    val items: List<QuizItem>,
    val index: Int = 0,
    val phase: QuizPhase,
    val accepted: List<Move> = emptyList(),
    val best: Move? = null,
    val bestSan: String = "",
    val bestEval: String = "",
    val wrongTries: Int = 0,
    val feedback: String? = null,
    val revealed: Boolean = false,
    val correct: Int = 0,
    val reviewDone: Int = 0,
    val reviewTotal: Int = 0,
) : TrainRun

enum class CardKind(val label: String) { NAME("Name the opening"), IDEA("Opening ideas") }

data class CardQuestion(val opening: Opening, val prompt: String, val choices: List<String>, val correct: Int)

/** Multiple-choice opening questions; the board shows the position after the opening's moves. */
data class CardRun(
    val kind: CardKind,
    val questions: List<CardQuestion>,
    val index: Int = 0,
    val score: Int = 0,
    val chosen: Int? = null,
) : TrainRun {
    val finished: Boolean get() = index >= questions.size
}

/** Working through a theory lesson; [answered] means the current step is done and the next can be opened. */
data class LessonRun(
    val lesson: Lesson,
    val step: Int = 0,
    val answered: Boolean = false,
    val wrongTries: Int = 0,
    val hint: Move? = null,
    val feedback: String? = null,
    val finished: Boolean = false,
) : TrainRun {
    val current: LessonStep get() = lesson.steps[step]
    val asking: Boolean get() = !answered && !finished
}

data class ThemeRow(val key: String, val label: String, val blurb: String, val solved: Int, val total: Int)
data class DrillRow(val drill: Drill, val done: Boolean)
data class DueOpening(val opening: Opening, val userWhite: Boolean)
