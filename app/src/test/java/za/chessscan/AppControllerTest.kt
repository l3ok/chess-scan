package za.chessscan

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import za.chessscan.chess.*
import za.chessscan.engine.FakeTransport
import za.chessscan.engine.UciEngine

class AppControllerTest {
    private lateinit var t: FakeTransport
    private lateinit var c: AppController

    private fun sq(n: String) = squareFromName(n)
    private fun go(c: AppController) = c.state.value
    private fun searches() = t.sentLines().filter { it.startsWith("position fen") }

    @Before fun setUp() {
        t = FakeTransport()
        c = AppController(engineFactory = { UciEngine(t, minEmitIntervalMs = 0) })
        c.start()
        t.emit("id name Stockfish 19"); t.emit("option name UCI_Elo type spin default 1320 min 1320 max 3190")
        t.emit("uciok"); t.emit("readyok")
    }

    @Test fun startupAnalysesStartPositionAndShowsLines() {
        assertEquals(EngineStatus.READY, go(c).engineStatus)
        assertEquals(listOf("position fen ${Position.START_FEN}"), searches())
        assertTrue("setoption name MultiPV value 5" in t.sentLines())
        t.emit("info depth 14 multipv 1 score cp 25 nodes 1 nps 900 pv e2e4 e7e5")
        t.emit("info depth 14 multipv 2 score cp 20 pv d2d4 d7d5")
        val a = go(c).analysis!!
        assertEquals(2, a.lines.size); assertEquals(25, a.lines[0].eval.cp)
        assertTrue(go(c).thinking)
        t.emit("bestmove e2e4")
        assertFalse(go(c).thinking); assertTrue(go(c).analysis!!.finished)
    }

    @Test fun tappingAMoveUpdatesBoardAndReanalyses() {
        c.onSquareTap(sq("e2"))
        assertEquals(setOf(sq("e3"), sq("e4")), go(c).targets)
        c.onSquareTap(sq("e4"))
        assertEquals("e4", go(c).game.moves.single().san)
        assertFalse(go(c).position.whiteToMove)
        t.emit("bestmove e2e4")   // finishes the stopped first search
        assertTrue(searches().last().contains(" b KQkq"))
        assertNull(go(c).analysis)   // cleared until the new search reports
    }

    @Test fun cannotSelectOpponentPiecesOrEmptySquares() {
        c.onSquareTap(sq("e7")); assertNull(go(c).selected)
        c.onSquareTap(sq("e4")); assertNull(go(c).selected)
        c.onSquareTap(sq("g1")); assertEquals(sq("g1"), go(c).selected)
        c.onSquareTap(sq("a5")); assertNull(go(c).selected)   // tap on a non-target clears selection
    }

    @Test fun changingSideToMoveRestartsAnalysisForTheOtherSide() {
        c.setSideToMove(false)
        assertFalse(go(c).position.whiteToMove)
        t.emit("bestmove e2e4")
        assertTrue(searches().last().startsWith("position fen rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq"))
        c.setSideToMove(true)
        assertTrue(go(c).position.whiteToMove)
    }

    @Test fun sideToMoveCreatingAnIllegalPositionIsNotSentToTheEngine() {
        val p = Position.fromFen("4k3/8/8/8/8/8/4R3/4K3 b - - 0 1")   // black to move, in check: fine
        c.openEditorWith(p.board.toList(), false, emptySet()); assertTrue(c.editorApply())
        t.emit("bestmove e2e4"); t.clear()
        c.setSideToMove(true)   // now White to move while Black is in check -> illegal
        assertTrue(go(c).problems.any { "in check" in it })
        assertTrue(t.sentLines().none { it.startsWith("position") || it.startsWith("go") })
        c.onSquareTap(sq("e2"))
        assertNull(go(c).selected)   // board is locked while the position is invalid
    }

    @Test fun promotionAsksWhichPiece() {
        val p = Position.fromFen("7k/P7/8/8/8/8/8/K7 w - - 0 1")
        c.openEditorWith(p.board.toList(), true, emptySet()); c.editorApply()
        c.onSquareTap(sq("a7")); c.onSquareTap(sq("a8"))
        assertNotNull(go(c).promotion)
        c.choosePromotion(KNIGHT)
        assertEquals("a8=N", go(c).game.moves.single().san)
        assertNull(go(c).promotion)
    }

    @Test fun newGameWithOpeningAsWhiteHasEngineAnswerAtChosenStrength() {
        val italian = Openings.all.first { it.name == "Italian Game" }   // ends with Black to move
        c.newGame(userWhite = true, opening = italian, playEngine = true, elo = 1500)
        t.emit("bestmove e2e4")
        assertTrue(go(c).engineToMove)
        assertTrue("setoption name UCI_LimitStrength value true" in t.sentLines())
        assertTrue("setoption name UCI_Elo value 1500" in t.sentLines())
        assertTrue(go(c).flipped.not())
        c.onSquareTap(sq("e4")); assertNull(go(c).selected)   // not the user's turn
        t.emit("bestmove g8f6")
        assertEquals("Nf6", go(c).game.moves.last().san)
        assertFalse(go(c).engineToMove)
        assertEquals(6, go(c).game.moves.size)
        assertTrue("setoption name UCI_LimitStrength value false" in t.sentLines())   // hints back to full strength
    }

    @Test fun newGameAsBlackFlipsBoardAndEngineOpens() {
        c.newGame(userWhite = false, opening = Openings.NONE, playEngine = true, elo = 1800)
        assertTrue(go(c).flipped); assertTrue(go(c).engineToMove)
        t.emit("bestmove e2e4"); t.emit("bestmove d2d4")
        assertEquals("d4", go(c).game.moves.single().san)
    }

    @Test fun undoRemovesBothPliesAgainstTheEngine() {
        c.newGame(true, Openings.NONE, true, 1800)
        t.emit("bestmove e2e4")                          // the start-up analysis stops; hints begin for the new game
        c.onSquareTap(sq("e2")); c.onSquareTap(sq("e4"))
        t.emit("bestmove d2d4")                          // hint search stopped by the user's move
        t.emit("bestmove e7e5")                          // engine's reply
        assertEquals(2, go(c).game.moves.size)
        c.undo()
        assertEquals(0, go(c).game.moves.size)
    }

    @Test fun staleEngineReplyIsIgnoredAfterPositionChanges() {
        c.newGame(true, Openings.all.first { it.name == "Italian Game" }, true, 1800)
        t.emit("bestmove e2e4")
        c.undo()    // user takes back; the pending engine search is cancelled
        t.emit("bestmove g8f6")
        assertFalse(go(c).game.moves.any { it.san == "Nf6" })
    }

    @Test fun editorValidatesAndAppliesPosition() {
        c.openEditor()
        c.editorClear()
        assertTrue(go(c).editor!!.errors.any { "no king" in it })
        assertFalse(c.editorApply())
        c.editorSelectTool(makePiece(KING, true)); c.editorTap(sq("e1"))
        c.editorSelectTool(makePiece(KING, false)); c.editorTap(sq("e8"))
        c.editorSelectTool(makePiece(PAWN, true)); c.editorTap(sq("e8"))   // pawn on the back rank replaces black king
        assertTrue(go(c).editor!!.errors.isNotEmpty())
        c.editorSelectTool(makePiece(KING, false)); c.editorTap(sq("e8"))
        c.editorSelectTool(makePiece(QUEEN, true)); c.editorTap(sq("d1"))
        assertTrue(go(c).editor!!.errors.isEmpty())
        c.editorSetTurn(false)
        assertTrue(c.editorApply())
        assertNull(go(c).editor)
        assertEquals("4k3/8/8/8/8/8/8/3QK3 b - - 0 1", go(c).position.toFen())
        t.emit("bestmove e2e4")
        assertTrue(searches().last().startsWith("position fen 4k3/8/8/8/8/8/8/3QK3 b"))
    }

    @Test fun editorCastlingRightsOnlyKeptWhenPiecesAreHome() {
        c.openEditor()
        assertEquals(15, go(c).editor!!.castling)
        c.editorToggleCastle(CASTLE_WK)
        c.editorApply()
        assertEquals(CASTLE_WQ or CASTLE_BK or CASTLE_BQ, go(c).position.castling)
        c.openEditor(); c.editorSelectTool(EMPTY.let { 0 }); c.editorTap(sq("a1"))
        c.editorApply()
        assertEquals(CASTLE_BK or CASTLE_BQ, go(c).position.castling)
    }

    @Test fun gameOverIsReportedAndNotAnalysed() {
        val mate = Position.fromFen("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")
        c.openEditorWith(mate.board.toList(), true, emptySet()); t.clear(); c.editorApply()
        assertEquals("Checkmate — Black wins", go(c).result)
        assertTrue(t.sentLines().none { it.startsWith("go") })
    }

    @Test fun suggestionCanBePlayed() {
        t.emit("info depth 14 multipv 1 score cp 25 pv e2e4 e7e5")
        t.emit("info depth 14 multipv 2 score cp 20 pv d2d4 d7d5")
        c.playSuggestion(2)
        assertEquals("d4", go(c).game.moves.single().san)
    }

    @Test fun missingEngineBinaryStillLetsYouMovePieces() {
        val c2 = AppController(engineFactory = { null })
        c2.start()
        assertEquals(EngineStatus.MISSING, c2.state.value.engineStatus)
        c2.onSquareTap(sq("e2")); c2.onSquareTap(sq("e4"))
        assertEquals(1, c2.state.value.game.moves.size)
    }

    @Test fun engineCrashIsReportedAndRestartedOnNextRequest() {
        t.emit(null)   // engine process died
        assertEquals(EngineStatus.FAILED, go(c).engineStatus)
        val t2 = FakeTransport(); var created = 0
        val c3 = AppController(engineFactory = { created++; UciEngine(t2, minEmitIntervalMs = 0) })
        c3.start(); t2.emit("uciok"); t2.emit("readyok"); t2.emit(null)
        c3.onSquareTap(sq("e2")); c3.onSquareTap(sq("e4"))
        assertEquals(2, created)
    }

    @Test fun pauseStopsTheEngineAndResumeRestartsAnalysis() {
        c.resume()    // already analysing: nothing restarts
        assertEquals(1, searches().size)
        c.pause()
        assertTrue("stop" in t.sentLines())
        assertFalse(go(c).thinking)
        t.emit("info depth 9 multipv 1 score cp 11 pv e2e4")   // stale output after pausing is ignored
        t.emit("bestmove e2e4"); t.clear()
        c.resume()
        assertTrue(searches().isNotEmpty() || t.sentLines().any { it.startsWith("go") })
        assertTrue(go(c).thinking)
    }
}
