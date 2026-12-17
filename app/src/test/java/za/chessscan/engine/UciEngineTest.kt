package za.chessscan.engine

import org.junit.Assert.*
import org.junit.Test

class FakeTransport : UciTransport {
    val sent = ArrayList<String>()
    private var listener: (String?) -> Unit = {}
    var started = false
    override fun send(line: String) { synchronized(sent) { sent.add(line) } }
    override fun setListener(listener: (String?) -> Unit) { this.listener = listener }
    override fun start() { started = true }
    override fun close() {}
    fun emit(line: String?) = listener(line)
    fun sentLines(): List<String> = synchronized(sent) { sent.toList() }
    fun clear() = synchronized(sent) { sent.clear() }
}

class UciParserTest {
    @Test fun parsesCentipawnLine() {
        val i = UciParser.parseInfo("info depth 18 seldepth 25 multipv 2 score cp -34 nodes 123456 nps 2000000 hashfull 10 tbhits 0 time 61 pv e7e5 g1f3 b8c6")!!
        assertEquals(18, i.depth); assertEquals(2, i.multipv); assertEquals(-34, i.score.cp); assertNull(i.score.mate)
        assertEquals(listOf("e7e5", "g1f3", "b8c6"), i.pv); assertEquals(2000000L, i.nps)
    }
    @Test fun parsesMateAndBounds() {
        val m = UciParser.parseInfo("info depth 9 multipv 1 score mate 3 nodes 10 pv h5f7 e8f7")!!
        assertEquals(3, m.score.mate)
        val b = UciParser.parseInfo("info depth 9 multipv 1 score cp 120 lowerbound nodes 10 pv e2e4")!!
        assertTrue(b.score.lowerBound)
    }
    @Test fun ignoresStringAndEmptyInfo() {
        assertNull(UciParser.parseInfo("info string NNUE evaluation using nn.nnue"))
        assertNull(UciParser.parseInfo("info depth 5 currmove e2e4 currmovenumber 1"))
        assertNull(UciParser.parseInfo("bestmove e2e4"))
    }
    @Test fun bestMove() {
        assertEquals("e2e4", UciParser.parseBestMove("bestmove e2e4 ponder e7e5"))
        assertNull(UciParser.parseBestMove("bestmove (none)"))
    }
    @Test fun scoreIsConvertedToWhitesPointOfView() {
        assertEquals(50, UciScore(50, null).toWhite(true).cp)
        assertEquals(-50, UciScore(50, null).toWhite(false).cp)
        val mate = UciScore(null, 3).toWhite(false)   // black to move mates in 3
        assertEquals(-3, mate.mate); assertEquals("-M3", mate.text())
        assertEquals("M2", UciScore(null, 2).toWhite(true).text())
        assertEquals("-1.20", Eval(-120).text()); assertEquals("+0.35", Eval(35).text()); assertEquals("0.00", Eval(0).text())
    }
    @Test fun evalBar() {
        assertEquals(0.5, Eval(0).whiteShare(), 1e-9)
        assertTrue(Eval(300).whiteShare() > 0.7); assertTrue(Eval(-300).whiteShare() < 0.3)
        assertEquals(1.0, Eval(30000, 4).whiteShare(), 0.0); assertEquals(0.0, Eval(-30000, -1).whiteShare(), 0.0)
        assertTrue(Eval(0, 3).sortKey > Eval(900).sortKey); assertTrue(Eval(0, -3).sortKey < Eval(-900).sortKey)
        assertTrue(Eval(0, 2).sortKey > Eval(0, 5).sortKey)   // faster mate is better for White
    }
}

class UciEngineTest {
    private val fen1 = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    private val fen2 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"

    private class Rec : SearchListener {
        val updates = ArrayList<Analysis>()
        var best: String? = "unset"
        var final: Analysis? = null
        override fun onUpdate(analysis: Analysis) { updates.add(analysis) }
        override fun onBestMove(bestMove: String?, analysis: Analysis) { best = bestMove; final = analysis }
    }

    private fun ready(t: FakeTransport, e: UciEngine) {
        e.start()
        assertEquals(listOf("uci"), t.sentLines())
        t.emit("id name Stockfish 19")
        t.emit("option name UCI_Elo type spin default 3190 min 1320 max 3190")
        t.emit("uciok")
        t.emit("readyok")
        assertEquals(UciEngine.Phase.IDLE, e.currentPhase)
    }

    @Test fun handshakeSetsOptionsAndReadsMetadata() {
        val t = FakeTransport(); val e = UciEngine(t, threads = 3, hashMb = 32)
        e.start(); t.emit("id name Stockfish 19"); t.emit("option name UCI_Elo type spin default 3190 min 1320 max 3190"); t.emit("uciok")
        assertEquals(listOf("uci", "setoption name Threads value 3", "setoption name Hash value 32", "isready"), t.sentLines())
        t.emit("readyok")
        assertEquals("Stockfish 19", e.engineName); assertEquals(1320..3190, e.eloRange)
    }

    @Test fun searchRunsAndReportsWhitePerspectiveLines() {
        val t = FakeTransport(); val e = UciEngine(t, minEmitIntervalMs = 0); ready(t, e); t.clear()
        val r = Rec()
        e.search(SearchRequest(1, fen2, whiteToMove = false, multiPv = 3, movetimeMs = 500), r)
        assertEquals(listOf("setoption name MultiPV value 3", "setoption name UCI_LimitStrength value false", "position fen $fen2", "go movetime 500"), t.sentLines())
        t.emit("info depth 12 multipv 1 score cp 30 nodes 1 nps 1000 pv e7e5 g1f3")
        t.emit("info depth 12 multipv 2 score cp 10 nodes 1 nps 1000 pv c7c5")
        t.emit("info depth 12 multipv 3 score cp 5 lowerbound nodes 1 pv d7d5")   // bound lines are ignored
        t.emit("bestmove e7e5 ponder g1f3")
        assertEquals("e7e5", r.best)
        val a = r.final!!
        assertEquals(2, a.lines.size); assertEquals(-30, a.lines[0].eval.cp); assertEquals(-10, a.lines[1].eval.cp)
        assertEquals(listOf("e7e5", "g1f3"), a.lines[0].moves); assertTrue(a.finished); assertEquals(12, a.depth)
        assertEquals(UciEngine.Phase.IDLE, e.currentPhase)
    }

    @Test fun newSearchWhileRunningStopsFirstAndWaitsForBestmove() {
        val t = FakeTransport(); val e = UciEngine(t, minEmitIntervalMs = 0); ready(t, e)
        val r1 = Rec(); val r2 = Rec()
        e.search(SearchRequest(1, fen1, true), r1); t.clear()
        e.search(SearchRequest(2, fen2, false), r2)
        assertEquals(listOf("stop"), t.sentLines())   // nothing else until the old search ends
        t.emit("info depth 20 multipv 1 score cp 99 pv e2e4")   // stale output from search 1 is dropped
        assertTrue(r1.updates.isEmpty() && r2.updates.isEmpty())
        t.clear()
        t.emit("bestmove e2e4")
        assertEquals("unset", r1.best)    // cancelled search reports nothing
        assertTrue(t.sentLines().contains("position fen $fen2") && t.sentLines().last() == "go infinite")
        t.emit("info depth 3 multipv 1 score cp 12 pv e7e5")
        assertEquals(1, r2.updates.size); assertEquals(2L, r2.updates[0].requestId)
    }

    @Test fun rapidRequestsKeepOnlyTheLast() {
        val t = FakeTransport(); val e = UciEngine(t); ready(t, e)
        e.search(SearchRequest(1, fen1, true), Rec()); t.clear()
        val last = Rec()
        e.search(SearchRequest(2, fen2, false), Rec()); e.search(SearchRequest(3, fen1, true, depth = 10), last)
        t.emit("bestmove e2e4")
        assertEquals(1, t.sentLines().count { it.startsWith("position fen") }); assertEquals("go depth 10", t.sentLines().last())
    }

    @Test fun searchRequestedBeforeReadyIsQueued() {
        val t = FakeTransport(); val e = UciEngine(t)
        e.start(); e.search(SearchRequest(1, fen1, true, movetimeMs = 100), Rec())
        assertFalse(t.sentLines().any { it.startsWith("go") })
        t.emit("uciok"); t.emit("readyok")
        assertEquals("go movetime 100", t.sentLines().last())
    }

    @Test fun strengthLimitAndElo() {
        val t = FakeTransport(); val e = UciEngine(t); ready(t, e); t.clear()
        e.search(SearchRequest(1, fen1, true, multiPv = 1, movetimeMs = 300, limitElo = 1000), Rec())
        assertTrue("setoption name UCI_LimitStrength value true" in t.sentLines())
        assertTrue("setoption name UCI_Elo value 1320" in t.sentLines())   // clamped to the engine's minimum
        t.emit("bestmove e2e4"); t.clear()
        e.search(SearchRequest(2, fen1, true, multiPv = 1, movetimeMs = 300), Rec())
        assertEquals(listOf("setoption name UCI_LimitStrength value false", "position fen $fen1", "go movetime 300"), t.sentLines())   // MultiPV unchanged: not resent
    }

    @Test fun noLegalMoveReportsNullBestMove() {
        val t = FakeTransport(); val e = UciEngine(t); ready(t, e)
        val r = Rec(); e.search(SearchRequest(1, fen1, true), r); t.emit("bestmove (none)")
        assertNull(r.best)
    }

    @Test fun stopAndFailure() {
        val t = FakeTransport(); val e = UciEngine(t); ready(t, e)
        e.search(SearchRequest(1, fen1, true), Rec()); t.clear(); e.stop()
        assertEquals(listOf("stop"), t.sentLines()); t.emit("bestmove e2e4")
        assertEquals(UciEngine.Phase.IDLE, e.currentPhase)
        var failure: String? = null; e.onFailure { failure = it }
        t.emit(null)
        assertEquals(UciEngine.Phase.FAILED, e.currentPhase); assertNotNull(failure)
    }
}
