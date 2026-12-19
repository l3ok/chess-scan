package za.chessscan.train

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import za.chessscan.*
import za.chessscan.chess.*
import za.chessscan.engine.FakeTransport
import za.chessscan.engine.UciEngine

class TrainerTest {
    private lateinit var t: FakeTransport
    private lateinit var c: AppController
    private lateinit var store: MemoryProgress
    private var now = 1_000_000L
    private val sq = ::squareFromName
    private val ui get() = c.state.value
    private fun tap(from: String, to: String) { c.onSquareTap(sq(from)); c.onSquareTap(sq(to)) }

    // Two tiny puzzles in the Lichess layout: the first move is the opponent's.
    private val mate1 = Puzzle("m1", "6k1/5ppp/8/8/8/8/5PPP/R5K1 b - - 0 1", listOf("g8h8", "a1a8"), 600, setOf("mateIn1"))
    private val fork = Puzzle("f1", "r3k3/7p/8/3N4/8/8/8/4K3 b - - 0 1", listOf("h7h6", "d5c7", "e8d7", "c7a8"), 900, setOf("fork"))

    @Before fun setUp() {
        t = FakeTransport(); store = MemoryProgress()
        c = AppController(engineFactory = { UciEngine(t, minEmitIntervalMs = 0) }, clock = { now }, progressStore = store,
            puzzleSource = { listOf(fork, mate1) }, random = kotlin.random.Random(1))
        c.start()
        t.emit("id name Stockfish 19"); t.emit("option name UCI_Elo type spin default 1320 min 1320 max 3190")
        t.emit("uciok"); t.emit("readyok"); t.emit("bestmove e2e4")
    }

    private fun goCount() = t.sentLines().count { it.startsWith("go") }
    private fun lastFen() = t.sentLines().last { it.startsWith("position fen") }.removePrefix("position fen ")
    /** Plays the part of the engine for the search that is running now. */
    private fun answer(vararg lines: String) {
        lines.forEach { t.emit(it) }
        t.emit("bestmove e2e4")
    }

    // ---- puzzles ---------------------------------------------------------------------------------------------------

    @Test fun puzzlesStartEasiestFirstAndShowTheOpponentsMove() {
        c.trainer.startPuzzles(PuzzleThemes.MIXED)
        val run = ui.train as PuzzleRun
        assertEquals("m1", run.puzzle.id)
        assertEquals("Kh8 is the setup move", sq("h8"), ui.game.lastMove!!.to)
        assertFalse("the board faces the solver (White at the bottom)", ui.flipped)
        assertNull("no live analysis while solving", ui.analysis)
    }

    @Test fun solvingAMateInOneMarksItSolvedAndSavesIt() {
        c.trainer.startPuzzles("mateIn1")
        tap("a1", "a8")
        val run = ui.train as PuzzleRun
        assertTrue(run.solved)
        assertEquals(1, run.sessionSolved)
        assertTrue(run.feedback!!.contains("solved"))
        assertTrue("m1" in store.load().puzzles)
        c.onSquareTap(sq("g1")); assertNull("the board is locked once solved", ui.selected)
    }

    @Test fun aWrongMoveIsNotPlayedAndCountsAsAMistake() {
        c.trainer.startPuzzles("mateIn1")
        tap("a1", "a7")
        val run = ui.train as PuzzleRun
        assertEquals(1, run.mistakes); assertFalse(run.solved)
        assertEquals("the rook is still on a1", makePiece(ROOK, true), ui.position.board[sq("a1")])
        assertTrue("m1" !in store.load().puzzles)
    }

    @Test fun anyMoveThatMatesIsAcceptedEvenIfItIsNotTheStoredOne() {
        val two = Puzzle("two", "6k1/5ppp/8/8/8/8/5PPP/R2Q2K1 b - - 0 1", listOf("g8h8", "a1a8"), 700, setOf("mateIn1"))
        val c2 = AppController(engineFactory = { null }, puzzleSource = { listOf(two) })
        c2.trainer.startPuzzles("mateIn1")
        c2.onSquareTap(sq("d1")); c2.onSquareTap(sq("d8"))   // Qd8# mates too, but is not the stored Ra8#
        assertTrue((c2.state.value.train as PuzzleRun).solved)
    }

    @Test fun multiMovePuzzleAutoPlaysTheReplies() {
        c.trainer.startPuzzles("fork")
        assertEquals(3, (ui.train as PuzzleRun).line.size)
        tap("d5", "c7")                                  // fork with check; the stored reply Kd7 is played for Black
        var run = ui.train as PuzzleRun
        assertFalse(run.solved); assertEquals(2, run.index)
        assertEquals("setup + my move + the reply", 3, ui.game.moves.size)
        assertEquals("Kd7", ui.game.moves.last().san)
        tap("c7", "a8")
        run = ui.train as PuzzleRun
        assertTrue(run.solved); assertTrue("f1" in store.load().puzzles)
    }

    @Test fun hintShowsTheMoveAndRevealGivesUp() {
        c.trainer.startPuzzles("mateIn1")
        c.trainer.puzzleHint()
        assertEquals(Move(sq("a1"), sq("a8")), (ui.train as PuzzleRun).hint)
        assertEquals(1, (ui.train as PuzzleRun).hints)
        c.trainer.puzzleReveal()
        val r = ui.train as PuzzleRun
        assertTrue(r.revealed && r.over)
        assertTrue(r.feedback!!.contains("Ra8#"))
        assertTrue("a revealed puzzle is not marked solved", "m1" !in store.load().puzzles)
    }

    @Test fun nextPuzzleSkipsSolvedOnesAndKeepsTheTally() {
        c.trainer.startPuzzles(PuzzleThemes.MIXED)
        tap("a1", "a8")
        c.trainer.nextPuzzle()
        val r = ui.train as PuzzleRun
        assertEquals("f1", r.puzzle.id)
        assertEquals(1, r.sessionSolved); assertEquals(2, r.sessionTried)
        assertTrue(c.trainer.themeRows().first { it.key == "mateIn1" }.let { it.solved == 1 && it.total == 1 })
    }

    @Test fun whenEverythingIsSolvedItRepeatsAndSaysSo() {
        store.save(TrainProgress(puzzles = setOf("m1")))
        val c2 = AppController(engineFactory = { null }, progressStore = store, puzzleSource = { listOf(mate1) })
        c2.trainer.startPuzzles("mateIn1")
        assertTrue((c2.state.value.train as PuzzleRun).repeat)
    }

    @Test fun trapsAreOfferedAsPuzzles() {
        c.trainer.startPuzzles(PuzzleThemes.TRAP)
        val run = ui.train as PuzzleRun
        assertTrue(run.puzzle.title.isNotEmpty())
        assertTrue(PuzzleThemes.TRAP in run.puzzle.themes)
        assertEquals(Traps.all.size, c.trainer.themeRows().first { it.key == PuzzleThemes.TRAP }.total)
    }

    @Test fun exitReturnsToTheBoardYouHad() {
        c.onSquareTap(sq("e2")); c.onSquareTap(sq("e4"))
        c.trainer.startPuzzles("mateIn1")
        assertTrue(ui.game.moves.size <= 1)
        c.trainer.exit()
        assertNull(ui.train)
        assertEquals("e4", ui.game.moves.single().san)
    }

    // ---- drills ----------------------------------------------------------------------------------------------------

    private fun drill(fen: String, goal: DrillGoal, white: Boolean, limit: Int = 0) =
        Drill("t-${goal}", "Endgames", "test", goal, white, limit, "note", fen = fen)

    @Test fun drillPlaysAtFullStrengthWithoutLiveHints() {
        c.trainer.startDrill(Drills.byId("krk")!!)
        assertEquals(VsEngine(true, 3190), ui.vsEngine)
        assertTrue(ui.train is DrillRun)
        tap("e1", "d1")   // the engine's reply is requested at full strength
        assertTrue(t.sentLines().contains("setoption name UCI_LimitStrength value false"))
        assertTrue(t.sentLines().none { it.startsWith("setoption name UCI_Elo") })
        assertTrue(t.sentLines().last().startsWith("go movetime"))
        assertNull("no analysis arrows during a drill", ui.analysis)
    }

    @Test fun matingTheEngineCompletesAWinDrill() {
        c.trainer.startDrill(drill("7k/8/5K2/6Q1/8/8/8/8 w - - 0 1", DrillGoal.WIN, true))
        tap("g5", "g7")
        val o = (ui.train as DrillRun).outcome!!
        assertTrue(o.success)
        assertTrue("t-WIN" in store.load().drills)
        c.onSquareTap(sq("f6")); assertNull("board is locked after the drill", ui.selected)
    }

    @Test fun beingMatedFailsAndIsNotRecorded() {
        c.trainer.startDrill(drill("7k/8/5K2/6Q1/8/8/8/8 w - - 0 1", DrillGoal.HOLD, false))   // the engine (White) mates at once
        assertNull((ui.train as DrillRun).outcome)
        t.emit("bestmove g5g7")
        val o = (ui.train as DrillRun).outcome!!
        assertFalse(o.success); assertTrue(o.text.contains("checkmated"))
        assertTrue(store.load().drills.isEmpty())
    }

    @Test fun aDrawIsAWinForHoldAndAFailureForWin() {
        val stalemate = "7k/5Q2/5K2/8/8/8/8/8 b - - 0 1"
        c.trainer.startDrill(drill(stalemate, DrillGoal.HOLD, false))
        assertTrue((ui.train as DrillRun).outcome!!.success)
        c.trainer.startDrill(drill(stalemate, DrillGoal.WIN, false))
        assertFalse((ui.train as DrillRun).outcome!!.success)
    }

    @Test fun holdSucceedsWhenTheMoveLimitIsReachedAndWinFailsThere() {
        val fen = "4k3/8/8/8/8/8/8/R3K3 w - - 0 1"
        c.trainer.startDrill(drill(fen, DrillGoal.HOLD, true, limit = 1))
        tap("a1", "a2"); t.emit("bestmove e8d8")
        assertTrue("limit reached after one move each: ${ui.train}", (ui.train as DrillRun).outcome!!.success)
        c.trainer.restartDrill()
        assertNull((ui.train as DrillRun).outcome)
        c.trainer.startDrill(drill(fen, DrillGoal.WIN, true, limit = 1))
        tap("a1", "a2"); t.emit("bestmove e8d8")
        val o = (ui.train as DrillRun).outcome!!
        assertFalse(o.success); assertTrue(o.text.contains("Out of moves"))
    }

    @Test fun drillHintAsksTheEngineAndShowsAnArrow() {
        c.trainer.startDrill(drill("4k3/8/8/8/8/8/8/R3K3 w - - 0 1", DrillGoal.WIN, true))
        c.trainer.drillHint()
        t.emit("info depth 12 multipv 1 score cp 900 pv a1a7"); t.emit("bestmove a1a7")
        val d = ui.train as DrillRun
        assertEquals(Move(sq("a1"), sq("a7")), d.hint); assertEquals(1, d.hints)
        tap("e1", "e2")
        assertNull("the hint goes away once a move is made", (ui.train as DrillRun).hint)
    }

    @Test fun sparringUsesTheOpponentStrengthFromSettings() {
        c.updateSettings(ui.settings.copy(opponentElo = 1500))
        c.trainer.startDrill(Drills.byId("sp-london")!!)
        assertEquals(1500, ui.vsEngine!!.elo)
        assertTrue(ui.game.moves.size > 6)
        assertFalse("white is to move and it's the user", ui.engineToMove)
    }

    // ---- find the best move / review ---------------------------------------------------------------------------

    private fun startQuizAnswered() {
        c.trainer.startQuiz()
        assertEquals(QuizPhase.ANALYSING, (ui.train as QuizRun).phase)
        assertTrue(t.sentLines().contains("setoption name MultiPV value 4"))
        answer("info depth 14 multipv 1 score cp 30 pv e2e4 e7e5", "info depth 14 multipv 2 score cp 25 pv d2d4 d7d5",
            "info depth 14 multipv 3 score cp 22 pv g1f3 d7d5", "info depth 14 multipv 4 score cp -40 pv a2a3 e7e5")
    }

    @Test fun quizAcceptsTheEnginesTopMovesAndRejectsOthers() {
        startQuizAnswered()
        val q = ui.train as QuizRun
        assertEquals(QuizPhase.ASKING, q.phase)
        assertEquals(3, q.accepted.size); assertEquals("e4", q.bestSan)
        tap("a2", "a3")
        assertEquals(1, (ui.train as QuizRun).wrongTries); assertEquals(QuizPhase.ASKING, (ui.train as QuizRun).phase)
        tap("d2", "d4")
        val a = ui.train as QuizRun
        assertEquals(QuizPhase.ANSWERED, a.phase); assertEquals(1, a.correct)
        assertTrue(a.feedback!!.contains("correct"))
    }

    @Test fun quizRevealsTheAnswerAfterTwoWrongTries() {
        startQuizAnswered()
        tap("a2", "a3"); tap("h2", "h3")
        val q = ui.train as QuizRun
        assertEquals(QuizPhase.ANSWERED, q.phase); assertTrue(q.revealed)
        assertTrue(q.feedback!!.contains("e4"))
        assertEquals(0, q.correct)
        c.trainer.quizNext()
        assertEquals(QuizPhase.FINISHED, (ui.train as QuizRun).phase)
    }

    @Test fun quizStaysLockedUntilTheEngineHasAnswered() {
        c.trainer.startQuiz()
        tap("e2", "e4")
        assertEquals("the move was not played", 0, ui.game.moves.size)
        assertEquals(QuizPhase.ANALYSING, (ui.train as QuizRun).phase)
    }

    @Test fun quizWithoutAnEngineSaysSo() {
        val c2 = AppController(engineFactory = { null })
        c2.trainer.startQuiz()
        val q = c2.state.value.train as QuizRun
        assertEquals(QuizPhase.FINISHED, q.phase)
        assertTrue(q.feedback!!.contains("not available"))
    }

    @Test fun reviewFindsTheBigMistakeAndQuizzesIt() {
        for (m in listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5a4")) {
            val mv = ui.position.parseUci(m)!!
            c.playMove(mv); t.emit("bestmove e2e4")
        }
        val positions = ui.game.positions
        assertEquals(8, positions.size)
        val white = intArrayOf(20, 20, 20, 20, 20, 20, 450, 450)   // Black's 3...a6 drops 4.3 pawns
        c.trainer.startReview()
        var guard = 0
        while ((ui.train as QuizRun).phase == QuizPhase.REVIEWING && guard++ < 20) {
            val fen = lastFen()
            val i = positions.indexOfFirst { it.toFen() == fen }
            assertTrue("fen $fen is one of the game's positions", i >= 0)
            val stm = if (positions[i].whiteToMove) white[i] else -white[i]
            answer("info depth 8 multipv 1 score cp $stm pv e2e4")
        }
        val q = ui.train as QuizRun
        assertEquals(QuizPhase.ANALYSING, q.phase)
        assertEquals(1, q.items.size)
        assertEquals("a6", q.items[0].played)
        assertTrue(q.items[0].label.contains("3..."))
        assertEquals(430, q.items[0].lossCp)
        assertTrue("the quiz board is the position before the mistake, Black to move", !ui.position.whiteToMove)
        assertTrue(ui.flipped)
        c.trainer.exit()
        assertEquals("back to the full game", 7, ui.game.moves.size)
        assertNull(ui.train)
    }

    @Test fun reviewOfAGameWithoutMistakesSaysSo() {
        for (m in listOf("e2e4", "e7e5", "g1f3", "b8c6")) { c.playMove(ui.position.parseUci(m)!!); t.emit("bestmove e2e4") }
        c.trainer.startReview()
        var guard = 0
        while ((ui.train as QuizRun).phase == QuizPhase.REVIEWING && guard++ < 20) answer("info depth 8 multipv 1 score cp 10 pv e2e4")
        val q = ui.train as QuizRun
        assertEquals(QuizPhase.FINISHED, q.phase)
        assertTrue(q.feedback!!.contains("No big mistakes"))
    }

    @Test fun reviewNeedsAGame() {
        c.trainer.startReview()
        assertNull(ui.train)
        assertNotNull(ui.message)
    }

    @Test fun reviewOfAVsEngineGameOnlyCountsTheUsersMoves() {
        c.newGame(true, Openings.NONE, true, 1500)
        fun userMove(u: String, reply: String) {
            c.playMove(ui.position.parseUci(u)!!)
            var guard = 0
            while (ui.engineToMove && guard++ < 3) t.emit("bestmove $reply")
        }
        userMove("e2e4", "e7e5"); userMove("g1f3", "b8c6")
        assertEquals(4, ui.game.moves.size)
        val positions = ui.game.positions
        val white = intArrayOf(0, 0, 600, 600, 600)     // Black's 1...e5 "loses" six pawns; White's moves are fine
        c.trainer.startReview()
        var guard = 0
        while ((ui.train as QuizRun).phase == QuizPhase.REVIEWING && guard++ < 20) {
            val i = positions.indexOfFirst { it.toFen() == lastFen() }
            assertTrue(i >= 0)
            val stm = if (positions[i].whiteToMove) white[i] else -white[i]
            answer("info depth 8 multipv 1 score cp $stm pv e2e4")
        }
        val q = ui.train as QuizRun
        assertEquals("the engine's own mistakes are not reviewed", QuizPhase.FINISHED, q.phase)
        c.trainer.exit()
        assertEquals("the game with the engine carries on", VsEngine(true, 1500), ui.vsEngine)
    }

    // ---- opening cards ---------------------------------------------------------------------------------------

    @Test fun nameTheOpeningHasOneCorrectChoiceAmongFour() {
        c.trainer.startCards(CardKind.NAME, 5)
        var run = ui.train as CardRun
        assertEquals(5, run.questions.size)
        for (q in run.questions) {
            assertEquals(4, q.choices.size); assertEquals(4, q.choices.toSet().size)
            assertEquals(q.opening.name, q.choices[q.correct])
        }
        val q0 = run.questions[0]
        assertEquals(q0.opening.toGame().position, ui.position)
        c.trainer.cardAnswer((q0.correct + 1) % 4)
        run = ui.train as CardRun
        assertEquals(0, run.score)
        c.trainer.cardAnswer(q0.correct)   // second answer is ignored
        assertEquals(0, (ui.train as CardRun).score)
        c.trainer.cardNext()
        val r1 = ui.train as CardRun
        assertEquals(1, r1.index); assertNull(r1.chosen)
        c.trainer.cardAnswer(r1.questions[1].correct)
        assertEquals(1, (ui.train as CardRun).score)
    }

    @Test fun ideaCardsUseTheOpeningIdeas() {
        c.trainer.startCards(CardKind.IDEA, 4)
        val run = ui.train as CardRun
        for (q in run.questions) assertEquals(OpeningIdeas.of(q.opening.name), q.choices[q.correct])
        for (i in 0 until 4) { c.trainer.cardAnswer(run.questions[i].correct); c.trainer.cardNext() }
        val done = ui.train as CardRun
        assertTrue(done.finished); assertEquals(4, done.score)
    }

    @Test fun boardIsLockedDuringCards() {
        c.trainer.startCards(CardKind.NAME, 3)
        c.onSquareTap(sq("e2")); assertNull(ui.selected)
    }

    // ---- spaced repetition -------------------------------------------------------------------------------------

    @Test fun finishingALineSchedulesItAndDueLinesAreListed() {
        val o = Openings.all.first { it.name == "Italian Game" }
        c.startLearning(o, true, LearnMode.TEST)
        for (m in o.toGame().moves.map { it.move }.filterIndexed { i, _ -> i % 2 == 0 }) { c.onSquareTap(m.from); c.onSquareTap(m.to) }
        assertTrue(ui.learn!!.finished)
        val card = store.load().cards["Italian Game|W"]!!
        assertEquals(1, card.box)
        assertEquals(now + 3 * Spaced.DAY_MS, card.dueMs)
        assertTrue(c.trainer.dueOpenings().isEmpty())
        now += 4 * Spaced.DAY_MS
        assertEquals(listOf(DueOpening(o, true)), c.trainer.dueOpenings())
    }

    @Test fun studyingAddsALineThatIsDueNow() {
        val o = Openings.all.first { it.name == "Ruy Lopez" }
        c.startLearning(o, true, LearnMode.STUDY)
        while (!ui.learn!!.finished) c.learnNext()
        assertEquals(listOf(DueOpening(o, true)), c.trainer.dueOpenings())
        assertEquals(0, store.load().cards["Ruy Lopez|W"]!!.box)
    }

    // ---- mode exclusion ----------------------------------------------------------------------------------------

    @Test fun startingOtherModesLeavesTraining() {
        c.trainer.startPuzzles("mateIn1")
        c.newGame(true, Openings.NONE, false, 1500)
        assertNull(ui.train)
        c.trainer.startCards(CardKind.NAME, 3)
        c.startLearning(Openings.all.first(), true, LearnMode.STUDY)
        assertNull(ui.train); assertNotNull(ui.learn)
        c.trainer.startPuzzles("mateIn1")
        assertNull("training replaces learning", ui.learn)
        c.undo(); assertNotNull("undo is off during training", ui.train)
    }
}
