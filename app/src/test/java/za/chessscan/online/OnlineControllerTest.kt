package za.chessscan.online

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import za.chessscan.*
import za.chessscan.chess.*

class FakeOnlineApi : OnlineApi {
    class Conn(val listener: ConnectionListener) : Connection {
        val sent = ArrayList<String>(); var closed = false
        override fun send(text: String) { sent.add(text) }
        override fun close() { closed = true }
    }
    var createSeat = Seat("ABC234", "secret1", true, "none")
    var joinSeat = Seat("ABC234", "secret2", false, "none")
    var failWith: String? = null
    var created: Pair<String, String>? = null
    val games = ArrayList<Conn>(); val lobbies = ArrayList<Conn>()
    override fun create(color: String, clockKey: String): Seat { failWith?.let { throw java.io.IOException(it) }; created = color to clockKey; return createSeat.copy(clockKey = clockKey) }
    override fun join(code: String): Seat { failWith?.let { throw java.io.IOException(it) }; return joinSeat.copy(code = code) }
    override fun connectGame(seat: Seat, listener: ConnectionListener) = Conn(listener).also { games.add(it) }
    override fun connectLobby(clockKey: String, listener: ConnectionListener) = Conn(listener).also { lobbies.add(it) }
    override fun inviteLink(code: String) = "https://example.test/j/$code"
}

class OnlineControllerTest {
    private val api = FakeOnlineApi()
    private val session = MemorySession()
    private val retries = ArrayList<() -> Unit>()
    private var now = 0L
    private fun controller() = AppController(
        engineFactory = { null }, onlineApi = api, sessionStore = session, background = { it() },
        scheduler = { _, r -> retries.add(r) }, elapsed = { now },
    )
    private fun sq(n: String) = squareFromName(n)

    private fun stateJson(you: String, status: String, moves: List<String> = emptyList(), clock: String? = null, result: JSONObject? = null, draw: String? = null, opp: Boolean = true,
                          remW: Long = 300_000, remB: Long = 300_000, turnSince: Long = 1000, serverNow: Long = 1000) = JSONObject()
        .put("v", 1).put("t", "state").put("code", "ABC234").put("you", you).put("status", status).put("moves", JSONArray(moves))
        .put("clock", clock?.let { JSONObject().put("base", 300000).put("inc", 0) } ?: JSONObject.NULL)
        .put("remaining", JSONObject().put("w", remW).put("b", remB)).put("turnSince", turnSince).put("serverNow", serverNow)
        .put("drawOffer", draw ?: JSONObject.NULL).put("result", result ?: JSONObject.NULL).put("opponentConnected", opp).toString()

    private fun push(text: String) = api.games.last().listener.onMessage(text)

    @Test fun createShowsCodeThenPlaysAndEngineStaysOff() {
        val c = controller()
        c.onlineCreate("w", ClockChoice.BLITZ5)
        assertEquals("w" to "5+0", api.created)
        val o = c.state.value.online!!
        assertEquals("ABC234", o.code); assertEquals("https://example.test/j/ABC234", o.link); assertNotNull(session.load())
        push(stateJson("w", "waiting"))
        assertEquals(OnlinePhase.WAITING, c.state.value.online!!.phase)
        push(stateJson("w", "active", opp = true))
        assertEquals(OnlinePhase.PLAYING, c.state.value.online!!.phase)
        assertNull(c.state.value.analysis); assertFalse(c.state.value.thinking)
        // my move is sent and shown at once
        c.onSquareTap(sq("e2")); c.onSquareTap(sq("e4"))
        assertEquals("e4", c.state.value.game.moves.single().san)
        assertEquals("""{"t":"move","uci":"e2e4"}""", api.games.last().sent.last())
        // server confirms, then the opponent moves
        push(stateJson("w", "active", listOf("e2e4")))
        push(stateJson("w", "active", listOf("e2e4", "e7e5")))
        assertEquals(2, c.state.value.game.moves.size)
    }

    private fun withHints(json: String, have: Int, opp: Int, canGive: Int) =
        JSONObject(json).put("hints", JSONObject().put("have", have).put("opponentHas", opp).put("canGive", canGive)).toString()

    @Test fun giftedHintsAreShownSpentAndAnsweredByTheLocalEngine() {
        val t = za.chessscan.engine.FakeTransport()
        val c = AppController(engineFactory = { za.chessscan.engine.UciEngine(t, minEmitIntervalMs = 0) }, onlineApi = api, sessionStore = session, background = { it() }, elapsed = { now })
        c.onlineJoin("abc234")
        push(withHints(stateJson("b", "active", listOf("e2e4")), have = 1, opp = 0, canGive = 3))
        val o = c.state.value.online!!
        assertEquals(1, o.hintsHave); assertEquals(3, o.giftsLeft)
        c.onlineGiftHint(); assertEquals("""{"t":"gift"}""", api.games.last().sent.last())
        c.onlineUseHint(); assertEquals("""{"t":"usehint"}""", api.games.last().sent.last())
        push("""{"v":1,"t":"hintok"}""")                       // the server accepted: my own engine looks at the position
        assertTrue(c.state.value.online!!.hintBusy)
        t.emit("id name Stockfish"); t.emit("uciok"); t.emit("readyok")
        t.emit("info depth 12 multipv 1 score cp -20 pv e7e5 g1f3"); t.emit("bestmove e7e5")
        val h = c.state.value.online!!
        assertFalse(h.hintBusy); assertEquals(Move(sq("e7"), sq("e5")), h.hint)
        push(withHints(stateJson("b", "active", listOf("e2e4")), have = 0, opp = 0, canGive = 3))    // same position: the arrow stays
        assertNotNull(c.state.value.online!!.hint)
        push(withHints(stateJson("b", "active", listOf("e2e4", "e7e5")), have = 0, opp = 0, canGive = 3))
        assertNull("a new move clears the hint", c.state.value.online!!.hint)
    }

    @Test fun aHintWithoutAnEngineSaysSo() {
        val c = controller(); c.onlineJoin("abc234")
        push(withHints(stateJson("b", "active", listOf("e2e4")), have = 1, opp = 0, canGive = 3))
        push("""{"v":1,"t":"hintok"}""")
        assertFalse(c.state.value.online!!.hintBusy); assertNotNull(c.state.value.message)
    }

    @Test fun cannotMoveOutOfTurnOrWithOpponentPieces() {
        val c = controller(); c.onlineJoin("abc234")
        assertEquals("ABC234", c.state.value.online!!.code)
        push(stateJson("b", "active"))
        assertTrue(c.state.value.flipped)
        c.onSquareTap(sq("e2")); assertNull(c.state.value.selected)   // White to move, I am Black
        push(stateJson("b", "active", listOf("e2e4")))
        c.onSquareTap(sq("e7")); assertEquals(sq("e7"), c.state.value.selected)
    }

    @Test fun serverCorrectsAnOptimisticMove() {
        val c = controller(); c.onlineCreate("w", ClockChoice.NONE); push(stateJson("w", "active"))
        c.onSquareTap(sq("e2")); c.onSquareTap(sq("e4"))
        push(JSONObject().put("t", "error").put("msg", "Illegal move").toString())
        assertEquals("Illegal move", c.state.value.message)
        push(stateJson("w", "active"))   // the server's truth: no move was made
        assertTrue(c.state.value.game.moves.isEmpty())
    }

    @Test fun resignDrawAndResultMessages() {
        val c = controller(); c.onlineCreate("b", ClockChoice.NONE); push(stateJson("w", "active"))
        c.onlineResign(); c.onlineOfferDraw(); c.onlineAcceptDraw(); c.onlineDeclineDraw()
        assertEquals(listOf("resign", "draw", "accept", "decline"), api.games.last().sent.map { JSONObject(it).getString("t") })
        push(stateJson("w", "active", draw = "b")); assertEquals(false, c.state.value.online!!.drawOfferedByYou)
        push(stateJson("w", "active", draw = "w")); assertEquals(true, c.state.value.online!!.drawOfferedByYou)
        push(stateJson("w", "finished", listOf("f2f3", "e7e5", "g2g4", "d8h4"), result = JSONObject().put("winner", "b").put("reason", "checkmate")))
        val s = c.state.value
        assertEquals(OnlinePhase.FINISHED, s.online!!.phase); assertEquals("Checkmate — Black wins (you lost)", s.result)
        assertNull(session.load())                         // a finished game is not resumed later
        c.onSquareTap(sq("e2")); assertNull(c.state.value.selected)
        c.onlineLeave()
        assertNull(c.state.value.online); assertEquals(4, c.state.value.game.moves.size)   // position kept for analysis
    }

    @Test fun cannotLeaveAnActiveGameOrUseOfflineFeatures() {
        val c = controller(); c.onlineCreate("w", ClockChoice.NONE); push(stateJson("w", "active"))
        c.onlineLeave(); assertNotNull(c.state.value.online)
        c.openEditor(); c.openScan(); c.setSideToMove(false); c.newGame(true, Openings.NONE, false, 1500)
        c.startLearning(Openings.all.first(), true, LearnMode.STUDY); c.undo()
        val s = c.state.value
        assertNull(s.editor); assertNull(s.scan); assertNull(s.learn); assertNotNull(s.online)
    }

    @Test fun reconnectsAfterADropAndGivesUpWhenTheGameIsGone() {
        val c = controller(); c.onlineCreate("w", ClockChoice.NONE); push(stateJson("w", "active"))
        val first = api.games.last()
        first.listener.onClosed(null, "network lost")
        assertFalse(c.state.value.online!!.connected); assertEquals(1, retries.size)
        retries.removeAt(0).invoke()
        assertEquals(2, api.games.size)                     // reconnected with the same seat
        push(stateJson("w", "active", listOf("e2e4")))
        assertTrue(c.state.value.online!!.connected); assertEquals(1, c.state.value.game.moves.size)
        api.games.last().listener.onClosed(404, "gone")
        assertNull(c.state.value.online); assertNull(session.load()); assertTrue(c.state.value.message!!.contains("ended"))
    }

    @Test fun resumesAfterRestartFromTheSavedSeat() {
        session.save(Seat("ZZZ999", "sec", false, "none"))
        val c = controller(); c.restoreOnline()
        assertEquals("ZZZ999", c.state.value.online!!.code); assertFalse(c.state.value.online!!.youWhite)
        assertEquals(1, api.games.size)
    }

    @Test fun quickMatchPairsThenPlaysAndCanBeCancelled() {
        val c = controller(); c.onlineQuickMatch(ClockChoice.RAPID10)
        assertEquals(OnlinePhase.SEARCHING, c.state.value.online!!.phase)
        c.onlineLeave(); assertNull(c.state.value.online); assertTrue(api.lobbies.last().closed)
        c.onlineQuickMatch(ClockChoice.RAPID10)
        api.lobbies.last().listener.onMessage(JSONObject().put("t", "matched").put("code", "QQQ222").put("secret", "s").put("color", "b").put("clock", "10+0").toString())
        assertEquals("QQQ222", c.state.value.online!!.code); assertFalse(c.state.value.online!!.youWhite); assertEquals(1, api.games.size)
        val d = controller(); d.onlineQuickMatch(ClockChoice.NONE)
        api.lobbies.last().listener.onMessage("""{"t":"nomatch"}""")
        assertNull(d.state.value.online); assertTrue(d.state.value.message!!.contains("Nobody"))
    }

    @Test fun createFailureShowsTheServerMessage() {
        api.failWith = "Too many requests, wait a minute"
        val c = controller(); c.onlineCreate("w", ClockChoice.NONE)
        assertNull(c.state.value.online); assertEquals("Could not create the game: Too many requests, wait a minute", c.state.value.message)
    }

    @Test fun clocksCountDownForTheSideToMoveOnly() {
        val c = controller(); c.onlineCreate("w", ClockChoice.BLITZ5); now = 5000
        push(stateJson("w", "active", listOf("e2e4"), clock = "5+0", remW = 290_000, remB = 300_000, turnSince = 10_000, serverNow = 12_000))
        val o = c.state.value.online!!
        assertEquals(290_000L, o.remainingMs(true, false, 5000))                    // White is not on move: frozen
        assertEquals(300_000L - 2_000, o.remainingMs(false, false, 5000))           // Black had used 2 s already when this arrived
        assertEquals(300_000L - 2_000 - 3_000, o.remainingMs(false, false, 8000))   // and 3 s more have passed locally
        assertNull(controller().state.value.online)
    }

    @Test fun protocolParsesStatesAndRejectsGarbage() {
        val m = Protocol.parse(stateJson("w", "finished", listOf("e2e4"), result = JSONObject().put("winner", JSONObject.NULL).put("reason", "stalemate")))
        assertTrue(m is ServerMessage.State)
        assertNull((m as ServerMessage.State).s.result!!.winnerWhite)
        assertNull(Protocol.parse("not json")); assertNull(Protocol.parse("""{"t":"unknown"}"""))
        assertEquals("Draw by agreement", onlineResultText(GameResult(null, "agreement"), true))
        assertEquals("Black resigned — White wins", onlineResultText(GameResult(true, "resignation"), true))
    }
}
