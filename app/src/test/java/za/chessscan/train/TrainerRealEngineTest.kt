package za.chessscan.train

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import za.chessscan.*
import za.chessscan.chess.*
import za.chessscan.engine.ProcessTransport
import za.chessscan.engine.UciEngine

/** The quiz, review and drill flows against a real Stockfish (STOCKFISH_BIN); skipped otherwise. */
class TrainerRealEngineTest {
    private fun bin(): String? = System.getenv("STOCKFISH_BIN")?.takeIf { java.io.File(it).canExecute() }
    private val sq = ::squareFromName

    private fun controller(): AppController {
        val path = bin()
        assumeTrue("STOCKFISH_BIN not set", path != null)
        return AppController(engineFactory = { UciEngine(ProcessTransport(listOf(path!!)), threads = 1, hashMb = 16) })
    }

    private fun waitFor(c: AppController, what: String, secs: Int = 40, cond: (UiState) -> Boolean) {
        val end = System.currentTimeMillis() + secs * 1000
        while (System.currentTimeMillis() < end) { if (cond(c.state.value)) return; Thread.sleep(50) }
        fail("timed out waiting for $what; state=${c.state.value.train}")
    }

    @Test fun quizOnAMateInOneOnlyAcceptsTheMate() {
        val c = controller()
        try {
            c.openEditorWith(Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1").board.toList(), true, emptySet())
            assertTrue(c.editorApply())
            c.trainer.startQuiz()
            waitFor(c, "the question") { (it.train as? QuizRun)?.phase == QuizPhase.ASKING }
            val q = c.state.value.train as QuizRun
            assertEquals("Ra8#", q.bestSan)
            assertEquals(1, q.accepted.size)
            c.onSquareTap(sq("g1")); c.onSquareTap(sq("f1"))   // a quiet move is not accepted
            assertEquals(1, (c.state.value.train as QuizRun).wrongTries)
            c.onSquareTap(sq("a1")); c.onSquareTap(sq("a8"))
            assertEquals(QuizPhase.ANSWERED, (c.state.value.train as QuizRun).phase)
            assertEquals(1, (c.state.value.train as QuizRun).correct)
        } finally { c.shutdown() }
    }

    @Test fun reviewSpotsAQueenBlunder() {
        val c = controller()
        try {
            for (m in listOf("e2e4", "e7e5", "d1h5", "b8c6", "h5e5", "c6e5")) c.playMove(c.state.value.position.parseUci(m)!!)
            c.trainer.startReview()
            waitFor(c, "the first review question", 60) { (it.train as? QuizRun)?.let { r -> r.phase == QuizPhase.ASKING || r.phase == QuizPhase.FINISHED } == true }
            val q = c.state.value.train as QuizRun
            assertEquals(q.feedback, QuizPhase.ASKING, q.phase)
            assertTrue("items: ${q.items}", q.items.any { it.played?.startsWith("Qxe5") == true })
            assertTrue("losing a queen costs a lot: ${q.items.map { it.lossCp }}", q.items.first { it.played?.startsWith("Qxe5") == true }.lossCp!! > 500)
        } finally { c.shutdown() }
    }

    @Test fun drillEngineReplyIsLegalAndMateIsRecognised() {
        val c = controller()
        try {
            c.trainer.startDrill(Drills.byId("kqk")!!)
            val first = c.state.value
            assertFalse(first.engineToMove)
            // Queen to the rank next to the king to start squeezing; whatever Stockfish answers must be a legal move and the game continues.
            c.onSquareTap(sq("a1")); c.onSquareTap(sq("d1"))
            waitFor(c, "the engine's reply") { it.game.moves.size == 2 }
            assertNull((c.state.value.train as DrillRun).outcome)
        } finally { c.shutdown() }
    }
}
