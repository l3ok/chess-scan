package za.chessscan.train

import za.chessscan.*
import za.chessscan.chess.*
import za.chessscan.engine.Analysis
import za.chessscan.engine.Eval
import kotlin.random.Random

/** What the trainer needs from the app controller. */
interface TrainHost {
    val ui: UiState
    fun update(f: (UiState) -> UiState)
    /** Runs one engine search; [done] gets the final analysis, or null if there is no engine. A newer search or [cancelSearch] drops it. */
    fun search(fen: String, whiteToMove: Boolean, multiPv: Int, movetimeMs: Int, done: (Analysis?) -> Unit)
    fun cancelSearch()
    fun refresh()
    fun now(): Long
}

/** Puzzles, endgame/sparring drills, "find the best move" quizzes, game review and opening cards. */
class Trainer(
    private val host: TrainHost,
    private val store: ProgressStore = MemoryProgress(),
    private val puzzleSource: () -> List<Puzzle> = { emptyList() },
    private val random: Random = Random.Default,
) {
    var progress: TrainProgress = store.load()
        private set

    private class Saved(val game: Game, val flipped: Boolean, val vsEngine: VsEngine?)
    private var saved: Saved? = null
    private var restart: (() -> Unit)? = null
    private val puzzles: List<Puzzle> by lazy { puzzleSource() + Traps.puzzles() }
    private val unusable = HashSet<String>()

    private fun save(f: (TrainProgress) -> TrainProgress) { progress = f(progress); store.save(progress) }

    // ---- shared plumbing ---------------------------------------------------------------------------------------

    private fun begin(game: Game, flipped: Boolean, run: TrainRun, vs: VsEngine? = null) {
        host.cancelSearch()
        val cur = host.ui
        if (cur.train == null) saved = Saved(cur.game, cur.flipped, cur.vsEngine)
        host.update {
            it.copy(
                game = game, flipped = flipped, train = run, vsEngine = vs, learn = null, editor = null, scan = null,
                analysis = null, thinking = false, problems = emptyList(), result = null,
                selected = null, targets = emptySet(), promotion = null, message = null,
            )
        }
    }

    private fun setRun(f: (TrainRun) -> TrainRun) = host.update { s -> s.train?.let { s.copy(train = f(it)) } ?: s }

    /** Back to the board that was showing before training began. */
    fun exit() {
        host.cancelSearch(); restart = null
        val sv = saved; saved = null
        host.update {
            it.copy(
                train = null, game = sv?.game ?: it.game, flipped = sv?.flipped ?: it.flipped, vsEngine = sv?.vsEngine,
                selected = null, targets = emptySet(), promotion = null, result = null,
            )
        }
        host.refresh()
    }

    /** A move on the board while a puzzle or quiz is on. (Drills use the normal game flow.) */
    fun onMove(m: Move) {
        when (host.ui.train) {
            is PuzzleRun -> puzzleMove(m)
            is QuizRun -> quizMove(m)
            is LessonRun -> lessonMove(m)
            else -> {}
        }
    }

    /** The app came back to the foreground: restart whatever analysis the pause cancelled. */
    fun resume() {
        val q = host.ui.train as? QuizRun ?: return
        if (q.phase == QuizPhase.REVIEWING || q.phase == QuizPhase.ANALYSING) restart?.invoke()
    }

    private fun sideName(white: Boolean) = if (white) "White" else "Black"

    // ---- puzzles -------------------------------------------------------------------------------------------------

    fun themeRows(): List<ThemeRow> = PuzzleThemes.all.map { t ->
        val ids = puzzles.filter { t.key in it.themes }.map { it.id }
        ThemeRow(t.key, t.label, t.blurb, ids.count { it in progress.puzzles }, ids.size)
    }

    private fun pool(themeKey: String): List<Puzzle> =
        (if (themeKey == PuzzleThemes.MIXED) puzzles.filter { PuzzleThemes.TRAP !in it.themes } else puzzles.filter { themeKey in it.themes })
            .filter { it.id !in unusable }.sortedBy { it.rating }

    /** Easiest unsolved puzzle first. */
    fun startPuzzles(themeKey: String) = launchPuzzle(themeKey, 0, 0)

    fun nextPuzzle() {
        val r = host.ui.train as? PuzzleRun ?: return
        launchPuzzle(r.themeKey, r.sessionSolved, r.sessionTried)
    }

    private fun launchPuzzle(themeKey: String, solved: Int, tried: Int) {
        val all = pool(themeKey)
        if (all.isEmpty()) { host.update { it.copy(message = "No puzzles available for this theme") }; return }
        val fresh = all.filter { it.id !in progress.puzzles }
        val repeat = fresh.isEmpty()
        val p = if (repeat) all[random.nextInt(all.size)] else fresh.first()
        val prep = p.prepare()
        if (prep == null) { unusable.add(p.id); launchPuzzle(themeKey, solved, tried); return }
        val run = PuzzleRun(p, themeKey, prep.line, sessionSolved = solved, sessionTried = tried + 1, repeat = repeat)
        begin(prep.game, !prep.solverWhite, run)
    }

    private fun puzzleMove(m: Move) {
        val s = host.ui
        val run = s.train as? PuzzleRun ?: return
        if (run.over) return
        val expected = run.line[run.index]
        val after = s.position.play(m)
        val mates = after.status() == GameStatus.CHECKMATE
        val right = (m.from == expected.from && m.to == expected.to && m.promo == expected.promo) || mates
        if (!right) {
            setRun { (it as PuzzleRun).copy(mistakes = run.mistakes + 1, feedback = "That is not the move — try again.") }
            host.update { it.copy(selected = null, targets = emptySet(), promotion = null) }
            return
        }
        var game = s.game.play(m)
        val san = game.moves.last().san
        var idx = run.index
        var solved = mates || idx == run.line.lastIndex
        if (!solved) {
            game = game.play(run.line[idx + 1])
            solved = idx + 1 == run.line.lastIndex
            idx += 2
        }
        val next = if (solved) {
            save { it.copy(puzzles = it.puzzles + run.puzzle.id) }
            run.copy(index = idx, solved = true, hint = null, sessionSolved = run.sessionSolved + 1,
                feedback = "$san — solved!" + if (run.puzzle.note.isNotEmpty()) " ${run.puzzle.note}" else "")
        } else run.copy(index = idx, hint = null, feedback = "$san — correct, keep going.")
        host.update { it.copy(game = game, train = next, selected = null, targets = emptySet(), promotion = null) }
    }

    fun puzzleHint() {
        val run = host.ui.train as? PuzzleRun ?: return
        if (run.over || run.hint != null) return
        setRun { run.copy(hint = run.line[run.index], hints = run.hints + 1, feedback = "The arrow shows the move to find.") }
    }

    fun puzzleReveal() {
        val s = host.ui
        val run = s.train as? PuzzleRun ?: return
        if (run.over) return
        val m = run.line[run.index]
        setRun { run.copy(revealed = true, hint = m, feedback = "The solution starts with ${s.position.san(m)}.") }
    }

    // ---- theory lessons -----------------------------------------------------------------------------------------

    fun lessonDone(id: String): Boolean = id in progress.lessons

    fun startLesson(lesson: Lesson) = showStep(lesson, 0, first = true)

    private fun showStep(lesson: Lesson, index: Int, first: Boolean = false) {
        val step = lesson.steps[index]
        val game = step.game()
        val run = LessonRun(lesson, index, answered = step.moves.isEmpty())
        val flipped = !game.position.whiteToMove
        if (first) begin(game, flipped, run)
        else host.update { it.copy(game = game, flipped = flipped, train = run, selected = null, targets = emptySet(), promotion = null) }
    }

    private fun lessonMove(m: Move) {
        val s = host.ui
        val run = s.train as? LessonRun ?: return
        if (!run.asking) return
        val accepted = run.current.moves.mapNotNull { s.position.parseUci(it) }
        if (accepted.any { it.from == m.from && it.to == m.to && it.promo == m.promo }) {
            val game = s.game.play(m)
            host.update { it.copy(game = game, selected = null, targets = emptySet(), promotion = null,
                train = run.copy(answered = true, hint = null, feedback = "${game.moves.last().san} — ${run.current.praise}")) }
        } else {
            val tries = run.wrongTries + 1
            host.update { it.copy(selected = null, targets = emptySet(), promotion = null,
                train = run.copy(wrongTries = tries, hint = if (tries >= 2) accepted.firstOrNull() else null,
                    feedback = if (tries >= 2) "Not that one. The arrow shows a good move." else "Not quite — try again.")) }
        }
    }

    fun lessonNext() {
        val run = host.ui.train as? LessonRun ?: return
        if (!run.answered || run.finished) return
        if (run.step + 1 < run.lesson.steps.size) showStep(run.lesson, run.step + 1)
        else {
            save { it.copy(lessons = it.lessons + run.lesson.id) }
            setRun { run.copy(finished = true, hint = null, feedback = "Lesson complete.") }
        }
    }

    // ---- drills --------------------------------------------------------------------------------------------------

    fun drillRows(group: String): List<DrillRow> = Drills.group(group).map { DrillRow(it, it.id in progress.drills) }

    fun startDrill(d: Drill) {
        val game = d.startGame()
        val elo = d.elo ?: host.ui.settings.opponentElo
        begin(game, !d.userWhite, DrillRun(d, game.moves.size), VsEngine(d.userWhite, elo))
        host.refresh()
    }

    fun restartDrill() {
        val r = host.ui.train as? DrillRun ?: return
        startDrill(r.drill)
    }

    /** Checks the drill's goal against the board; true when the drill is over (the engine should not move). */
    fun drillFinished(): Boolean {
        val s = host.ui
        val run = s.train as? DrillRun ?: return false
        if (run.outcome != null) return true
        val d = run.drill
        val g = s.game
        val plies = g.moves.size - run.startPly
        val outcome = when {
            g.status() == GameStatus.CHECKMATE ->
                if ((!g.position.whiteToMove) == d.userWhite) DrillOutcome(true, "Checkmate — well done!") else DrillOutcome(false, "You were checkmated.")
            g.status() != GameStatus.ONGOING || g.isThreefoldRepetition() ->
                if (d.goal == DrillGoal.HOLD) DrillOutcome(true, "Draw — you held the position.") else DrillOutcome(false, "It is a draw, but the goal was to win.")
            d.moveLimit > 0 && plies >= 2 * d.moveLimit ->
                if (d.goal == DrillGoal.HOLD) DrillOutcome(true, "You survived ${d.moveLimit} moves — position held.") else DrillOutcome(false, "Out of moves (${d.moveLimit}). Try again.")
            else -> null
        }
        if (outcome == null) {
            if (run.hint != null) setRun { run.copy(hint = null) }
            return false
        }
        if (outcome.success) save { it.copy(drills = it.drills + d.id) }
        setRun { run.copy(outcome = outcome, hint = null) }
        return true
    }

    fun drillHint() {
        val s = host.ui
        val run = s.train as? DrillRun ?: return
        if (run.outcome != null || s.engineToMove || run.hint != null) return
        val fen = s.position.toFen()
        host.search(fen, s.position.whiteToMove, 1, 700) { a ->
            val m = a?.lines?.firstOrNull()?.moves?.firstOrNull()?.let { s.position.parseUci(it) }
            if (m != null) host.update { cur ->
                val r = cur.train as? DrillRun
                if (r != null && cur.position.toFen() == fen) cur.copy(train = r.copy(hint = m, hints = r.hints + 1)) else cur
            }
        }
    }

    // ---- find the best move / game review ---------------------------------------------------------------------

    /** A mover's-eye score in centipawns, mates counted as +-1000. */
    private fun Eval.forMover(white: Boolean): Int = (sortKey * (if (white) 1 else -1)).coerceIn(-1000, 1000)

    fun startQuiz() {
        val s = host.ui
        val pos = s.position
        if (PositionValidator.validate(pos).isNotEmpty() || pos.legalMoves().isEmpty()) {
            host.update { it.copy(message = "Set up a valid position that is not finished to use this") }
            return
        }
        beginQuiz("Find the best move", listOf(QuizItem(pos.toFen(), "${sideName(pos.whiteToMove)} to move — find the best move.")))
    }

    private fun beginQuiz(title: String, items: List<QuizItem>) {
        val pos = Position.fromFen(items[0].fen)
        begin(Game.from(pos), !pos.whiteToMove, QuizRun(title, items, 0, QuizPhase.ANALYSING))
        restart = { analyseQuizItem() }
        analyseQuizItem()
    }

    private fun analyseQuizItem() {
        val run = host.ui.train as? QuizRun ?: return
        val item = run.items[run.index]
        val pos = Position.fromFen(item.fen)
        val index = run.index
        setRun { (it as QuizRun).copy(phase = QuizPhase.ANALYSING) }
        host.search(item.fen, pos.whiteToMove, 4, 1500) { a ->
            host.update { s ->
                val r = s.train as? QuizRun
                if (r == null || r.index != index || r.phase != QuizPhase.ANALYSING) s
                else if (a == null || a.lines.isEmpty())
                    s.copy(train = r.copy(phase = QuizPhase.FINISHED, feedback = "The engine is not available, so answers cannot be checked."))
                else {
                    val lines = a.lines.sortedBy { it.rank }
                    val white = pos.whiteToMove
                    val top = lines[0].eval.forMover(white)
                    val accepted = lines.take(3).filter { it.eval.forMover(white) >= top - 35 }.mapNotNull { pos.parseUci(it.moves.first()) }
                    val best = accepted.firstOrNull() ?: pos.parseUci(lines[0].moves.first())
                    s.copy(train = r.copy(phase = QuizPhase.ASKING, accepted = accepted, best = best, bestSan = best?.let { pos.san(it) }.orEmpty(),
                        bestEval = lines[0].eval.text(), wrongTries = 0, revealed = false, feedback = null))
                }
            }
        }
    }

    private fun quizMove(m: Move) {
        val s = host.ui
        val run = s.train as? QuizRun ?: return
        if (run.phase != QuizPhase.ASKING) return
        if (run.accepted.any { it.from == m.from && it.to == m.to && it.promo == m.promo }) {
            val game = s.game.play(m)
            val san = game.moves.last().san
            val also = if (run.bestSan.isNotEmpty() && san != run.bestSan) " The engine's first choice is ${run.bestSan}." else ""
            host.update { it.copy(game = game, selected = null, targets = emptySet(), promotion = null,
                train = run.copy(phase = QuizPhase.ANSWERED, correct = run.correct + 1, feedback = "$san — correct!$also")) }
        } else {
            val tries = run.wrongTries + 1
            host.update { it.copy(selected = null, targets = emptySet(), promotion = null) }
            if (tries >= 2) quizReveal(tries)
            else setRun { run.copy(wrongTries = tries, feedback = "Not the engine's choice — try again.") }
        }
    }

    fun quizReveal(tries: Int? = null) {
        val run = host.ui.train as? QuizRun ?: return
        if (run.phase != QuizPhase.ASKING) return
        setRun { run.copy(phase = QuizPhase.ANSWERED, revealed = true, wrongTries = tries ?: run.wrongTries,
            feedback = "The engine prefers ${run.bestSan} (${run.bestEval}).") }
    }

    fun quizNext() {
        val s = host.ui
        val run = s.train as? QuizRun ?: return
        if (run.phase != QuizPhase.ANSWERED) return
        val next = run.index + 1
        if (next >= run.items.size) {
            setRun { run.copy(phase = QuizPhase.FINISHED, feedback = "You found ${run.correct} of ${run.items.size}.") }
            return
        }
        val pos = Position.fromFen(run.items[next].fen)
        host.update { it.copy(game = Game.from(pos), flipped = !pos.whiteToMove, selected = null, targets = emptySet(),
            train = run.copy(index = next, phase = QuizPhase.ANALYSING, accepted = emptyList(), best = null, feedback = null, revealed = false, wrongTries = 0)) }
        analyseQuizItem()
    }

    /** Looks through the moves of the current game for the biggest mistakes and turns them into questions. */
    fun startReview() {
        val s = host.ui
        val game = s.game
        if (game.moves.size < 4) {
            host.update { it.copy(message = "Play or load a game of at least 4 moves first") }
            return
        }
        val userSide = s.vsEngine?.userWhite
        val positions = game.positions
        begin(game, s.flipped, QuizRun("Review your game", emptyList(), 0, QuizPhase.REVIEWING, reviewTotal = positions.size), vs = null)
        restart = { reviewStep(game, positions, 0, IntArray(positions.size), userSide) }
        restart!!.invoke()
    }

    private fun reviewStep(game: Game, positions: List<Position>, i: Int, evals: IntArray, userSide: Boolean?) {
        if (i >= positions.size) { finishReview(game, positions, evals, userSide); return }
        val p = positions[i]
        if (p.legalMoves().isEmpty()) {
            evals[i] = if (p.isInCheck()) (if (p.whiteToMove) -1000 else 1000) else 0
            reviewStep(game, positions, i + 1, evals, userSide)
            return
        }
        setRun { (it as? QuizRun)?.copy(reviewDone = i) ?: it }
        host.search(p.toFen(), p.whiteToMove, 1, 250) { a ->
            val e = a?.lines?.firstOrNull()?.eval
            if (e == null) {
                setRun { (it as? QuizRun)?.copy(phase = QuizPhase.FINISHED, feedback = "The engine is not available, so the game cannot be reviewed.") ?: it }
            } else {
                evals[i] = e.forMover(true)
                reviewStep(game, positions, i + 1, evals, userSide)
            }
        }
    }

    private fun finishReview(game: Game, positions: List<Position>, evals: IntArray, userSide: Boolean?) {
        class Mistake(val ply: Int, val loss: Int)
        val found = ArrayList<Mistake>()
        for (i in game.moves.indices) {
            val white = positions[i].whiteToMove
            val before = if (white) evals[i] else -evals[i]
            val after = if (white) evals[i + 1] else -evals[i + 1]
            val loss = before - after
            if (loss >= 150 && before > -800 && (userSide == null || userSide == white)) found.add(Mistake(i, loss))
        }
        val picked = found.sortedByDescending { it.loss }.take(8).sortedBy { it.ply }
        if (picked.isEmpty()) {
            setRun { (it as? QuizRun)?.copy(phase = QuizPhase.FINISHED, reviewDone = positions.size,
                feedback = "No big mistakes found: every move stayed within 1.5 pawns of the engine's best.") ?: it }
            return
        }
        val items = picked.map { m ->
            val p = positions[m.ply]
            val move = game.moves[m.ply]
            val num = "${p.fullmove}${if (p.whiteToMove) "." else "..."}"
            QuizItem(p.toFen(), "Move $num ${sideName(p.whiteToMove)} to move. In the game ${move.san} was played, which gave away about ${"%.1f".format(m.loss / 100.0)} pawns. Find a better move.",
                played = move.san, lossCp = m.loss)
        }
        val pos = Position.fromFen(items[0].fen)
        host.update { it.copy(game = Game.from(pos), flipped = !pos.whiteToMove, selected = null, targets = emptySet(),
            train = QuizRun("Review your game", items, 0, QuizPhase.ANALYSING)) }
        restart = { analyseQuizItem() }
        analyseQuizItem()
    }

    // ---- opening cards ------------------------------------------------------------------------------------------

    fun startCards(kind: CardKind, count: Int = 10) {
        val pool = Openings.all.shuffled(random).take(count)
        val questions = pool.map { o ->
            val others = Openings.all.filter { it != o && it.forWhite == o.forWhite }.shuffled(random)
            val correctText: String; val wrong: List<String>; val prompt: String
            if (kind == CardKind.NAME) {
                correctText = o.name; wrong = others.map { it.name }.distinct().take(3)
                prompt = "Which opening is this?  ${o.moves}"
            } else {
                val idea = OpeningIdeas.of(o.name).orEmpty()
                correctText = idea; wrong = others.mapNotNull { OpeningIdeas.of(it.name) }.filter { it != idea }.distinct().take(3)
                prompt = "What is the main idea of the ${o.name}?"
            }
            val choices = (wrong + correctText).shuffled(random)
            CardQuestion(o, prompt, choices, choices.indexOf(correctText))
        }
        showCard(CardRun(kind, questions), first = true)
    }

    private fun showCard(run: CardRun, first: Boolean = false) {
        val q = run.questions.getOrNull(run.index)
        val game = q?.opening?.toGame() ?: Game.new()
        val flipped = q?.opening?.forWhite == false
        if (first) begin(game, flipped, run)
        else host.update { it.copy(game = game, flipped = flipped, train = run) }
    }

    fun cardAnswer(choice: Int) {
        val run = host.ui.train as? CardRun ?: return
        if (run.chosen != null || run.finished) return
        val ok = choice == run.questions[run.index].correct
        setRun { run.copy(chosen = choice, score = run.score + if (ok) 1 else 0) }
    }

    fun cardNext() {
        val run = host.ui.train as? CardRun ?: return
        if (run.chosen == null || run.finished) return
        showCard(run.copy(index = run.index + 1, chosen = null))
    }

    // ---- spaced repetition of learned openings -----------------------------------------------------------------

    fun recordLearn(opening: Opening, userWhite: Boolean, mode: LearnMode, mistakes: Int, hints: Int) {
        val key = TrainProgress.cardKey(opening.name, userWhite)
        val old = progress.cards[key]
        val now = host.now()
        val card = if (mode == LearnMode.STUDY) Spaced.studied(old, now) else Spaced.after(old, mistakes, hints, now)
        save { it.copy(cards = it.cards + (key to card)) }
    }

    fun dueOpenings(): List<DueOpening> {
        val now = host.now()
        return progress.cards.entries.filter { it.value.dueMs <= now }.sortedBy { it.value.dueMs }.mapNotNull { (k, _) ->
            val name = k.substringBeforeLast('|'); val white = k.endsWith("|W")
            Openings.all.firstOrNull { it.name == name }?.let { DueOpening(it, white) }
        }
    }
}
