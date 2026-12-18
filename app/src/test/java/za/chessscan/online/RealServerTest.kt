package za.chessscan.online

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import za.chessscan.*
import za.chessscan.chess.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Drives two real controllers over the real OkHttp client against a running server (cf dev). Skipped unless CHESS_SERVER is set, e.g. http://localhost:5290 */
class RealServerTest {
    private val server = System.getenv("CHESS_SERVER")

    /** Controllers normally hop to the main thread; here every callback runs on a lock so the test can poll safely. */
    private val lock = Any()
    private fun controller(session: SessionStore = MemorySession()) = AppController(
        engineFactory = { null }, onlineApi = HttpOnlineApi(server!!), sessionStore = session,
        post = { r -> synchronized(lock) { r() } },
    )

    private fun waitFor(what: String, ms: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (synchronized(lock) { cond() }) return; Thread.sleep(50) }
        fail("Timed out waiting for $what")
    }
    private fun sq(n: String) = squareFromName(n)
    private fun move(c: AppController, from: String, to: String) = synchronized(lock) { c.onSquareTap(sq(from)); c.onSquareTap(sq(to)) }

    @Test fun inviteGameToCheckmateThenReconnect() {
        assumeTrue("CHESS_SERVER not set", server != null)
        val a = controller(); val b = controller()
        a.onlineCreate("w", ClockChoice.NONE)
        waitFor("the code") { a.state.value.online?.phase == OnlinePhase.WAITING }
        val code = a.state.value.online!!.code!!
        assertTrue(code.matches(Regex("[A-Z0-9]{6}")))
        b.onlineJoin(code.lowercase())
        waitFor("both playing") { a.state.value.online?.phase == OnlinePhase.PLAYING && b.state.value.online?.phase == OnlinePhase.PLAYING }
        assertFalse(b.state.value.online!!.youWhite); assertTrue(a.state.value.online!!.opponentConnected)
        val script = listOf(a to ("f2" to "f3"), b to ("e7" to "e5"), a to ("g2" to "g4"), b to ("d8" to "h4"))
        for ((i, step) in script.withIndex()) {
            move(step.first, step.second.first, step.second.second)
            waitFor("move ${i + 1} on both") { a.state.value.game.moves.size == i + 1 && b.state.value.game.moves.size == i + 1 }
        }
        waitFor("result") { a.state.value.online?.phase == OnlinePhase.FINISHED && b.state.value.online?.phase == OnlinePhase.FINISHED }
        assertEquals("Checkmate — Black wins (you lost)", a.state.value.result)
        assertEquals("Checkmate — Black wins (you won)", b.state.value.result)
        synchronized(lock) { a.onlineLeave(); b.onlineLeave() }
        assertEquals(4, a.state.value.game.moves.size)
    }

    @Test fun quickMatchAndResign() {
        assumeTrue("CHESS_SERVER not set", server != null)
        val a = controller(); val b = controller()
        a.onlineQuickMatch(ClockChoice.BLITZ3)
        waitFor("a searching") { a.state.value.online?.phase == OnlinePhase.SEARCHING }
        b.onlineQuickMatch(ClockChoice.BLITZ3)
        waitFor("both playing") { a.state.value.online?.phase == OnlinePhase.PLAYING && b.state.value.online?.phase == OnlinePhase.PLAYING }
        assertNotEquals(a.state.value.online!!.youWhite, b.state.value.online!!.youWhite)
        assertEquals(180_000L, a.state.value.online!!.clock!!.baseMs)
        synchronized(lock) { a.onlineResign() }
        waitFor("resignation seen") { b.state.value.online?.phase == OnlinePhase.FINISHED }
        assertTrue(b.state.value.result!!.contains("resigned"))
    }

    @Test fun sessionSurvivesARestart() {
        assumeTrue("CHESS_SERVER not set", server != null)
        val store = MemorySession()
        val a = controller(store); val b = controller()
        a.onlineCreate("w", ClockChoice.NONE)
        waitFor("waiting") { a.state.value.online?.phase == OnlinePhase.WAITING }
        b.onlineJoin(a.state.value.online!!.code!!)
        waitFor("playing") { a.state.value.online?.phase == OnlinePhase.PLAYING }
        move(a, "e2", "e4"); waitFor("move") { b.state.value.game.moves.size == 1 }
        val a2 = controller(store)                       // the app was killed and reopened
        synchronized(lock) { a2.restoreOnline() }
        waitFor("resumed with the move") { a2.state.value.online?.phase == OnlinePhase.PLAYING && a2.state.value.game.moves.size == 1 }
        assertTrue(a2.state.value.online!!.youWhite)
        synchronized(lock) { a2.onlineResign() }
        waitFor("end") { b.state.value.online?.phase == OnlinePhase.FINISHED }
    }
}
