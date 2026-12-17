package za.chessscan.engine

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs against a real Stockfish when STOCKFISH_BIN points at a host-runnable binary (skipped otherwise). */
class RealStockfishTest {
    private fun bin(): String? = System.getenv("STOCKFISH_BIN")?.takeIf { java.io.File(it).canExecute() }

    private class Collect(val done: CountDownLatch) : SearchListener {
        @Volatile var best: String? = null
        @Volatile var last: Analysis? = null
        override fun onBestMove(bestMove: String?, analysis: Analysis) { best = bestMove; last = analysis; done.countDown() }
    }

    @Test fun topFiveMovesAndPerspective() {
        val path = bin(); assumeTrue("STOCKFISH_BIN not set", path != null)
        val e = UciEngine(ProcessTransport(listOf(path!!)), threads = 1, hashMb = 16)
        e.start()
        try {
            // White is a queen up, so White's eval is strongly positive whichever side is to move.
            for ((fen, white) in listOf("7k/8/8/8/8/8/4Q3/4K3 w - - 0 1" to true, "7k/8/8/8/8/8/4Q3/4K3 b - - 0 1" to false)) {
                val c = Collect(CountDownLatch(1))
                e.search(SearchRequest(1, fen, white, multiPv = 5, movetimeMs = 600), c)
                assertTrue(c.done.await(20, TimeUnit.SECONDS))
                val a = c.last!!
                assertTrue("lines=${a.lines.size}", a.lines.size >= 1)
                assertTrue("eval=${a.lines[0].eval}", a.lines[0].eval.cp > 300 || a.lines[0].eval.isMate)
                assertNotNull(c.best)
            }
            val pos = za.chessscan.chess.Position.start
            val c = Collect(CountDownLatch(1))
            e.search(SearchRequest(2, pos.toFen(), true, multiPv = 5, movetimeMs = 800), c)
            assertTrue(c.done.await(20, TimeUnit.SECONDS))
            assertEquals(5, c.last!!.lines.size)
            assertEquals((1..5).toList(), c.last!!.lines.map { it.rank })
            val legal = pos.legalMoves().map { it.uci }
            assertTrue(c.last!!.lines.all { it.moves.first() in legal })
            // a mate-in-one position reports a mate score
            val m = Collect(CountDownLatch(1))
            e.search(SearchRequest(3, "6k1/5ppp/8/8/8/8/8/R3K3 w Q - 0 1", true, multiPv = 1, movetimeMs = 500), m)
            assertTrue(m.done.await(20, TimeUnit.SECONDS)); assertEquals(1, m.last!!.lines[0].eval.mate); assertEquals("a1a8", m.best)
            println("Engine: ${e.engineName}, elo range ${e.eloRange}")
        } finally { e.close() }
    }
}
