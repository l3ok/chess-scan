package za.chessscan.chess

import org.junit.Assert.*
import org.junit.Test

class PositionTest {
    private fun perft(fen: String, depth: Int) = Position.fromFen(fen).perft(depth)

    @Test fun perftStartPosition() {
        assertEquals(20L, perft(Position.START_FEN, 1))
        assertEquals(400L, perft(Position.START_FEN, 2))
        assertEquals(8902L, perft(Position.START_FEN, 3))
        assertEquals(197281L, perft(Position.START_FEN, 4))
        assertEquals(4865609L, perft(Position.START_FEN, 5))
    }

    @Test fun perftKiwipete() {
        val f = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
        assertEquals(48L, perft(f, 1)); assertEquals(2039L, perft(f, 2)); assertEquals(97862L, perft(f, 3))
        assertEquals(4085603L, perft(f, 4))
    }

    @Test fun perftPosition3EnPassantPins() {
        val f = "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"
        assertEquals(14L, perft(f, 1)); assertEquals(191L, perft(f, 2)); assertEquals(2812L, perft(f, 3))
        assertEquals(43238L, perft(f, 4)); assertEquals(674624L, perft(f, 5))
    }

    @Test fun perftPosition4Promotions() {
        val f = "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"
        assertEquals(6L, perft(f, 1)); assertEquals(264L, perft(f, 2)); assertEquals(9467L, perft(f, 3))
        assertEquals(422333L, perft(f, 4))
    }

    @Test fun perftPosition5() {
        val f = "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"
        assertEquals(44L, perft(f, 1)); assertEquals(1486L, perft(f, 2)); assertEquals(62379L, perft(f, 3))
        assertEquals(2103487L, perft(f, 4))
    }

    @Test fun perftPosition6() {
        val f = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10"
        assertEquals(46L, perft(f, 1)); assertEquals(2079L, perft(f, 2)); assertEquals(89890L, perft(f, 3))
        assertEquals(3894594L, perft(f, 4))
    }

    @Test fun fenRoundTrip() {
        assertEquals(Position.START_FEN, Position.start.toFen())
        val f = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
        assertEquals(f, Position.fromFen(f).toFen())
    }

    @Test fun enPassantOnlyKeptWhenCapturable() {
        val afterE4 = Position.start.play(Move.fromUci("e2e4")!!)
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", afterE4.toFen())
        val p = Position.fromFen("rnbqkbnr/ppp1pppp/8/8/3pP3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 3")
        assertFalse(p.legalMoves().any { it.to == squareFromName("e3") && it.from == squareFromName("d4") })
        val q = Position.start.play(Move.fromUci("d2d4")!!).play(Move.fromUci("a7a6")!!).play(Move.fromUci("d4d5")!!)
            .play(Move.fromUci("e7e5")!!)
        assertEquals(squareFromName("e6"), q.ep)
        assertNotNull(q.parseSan("dxe6"))
    }

    @Test fun sanBasicsAndDisambiguation() {
        val p = Position.start
        assertEquals("e4", p.san(p.parseUci("e2e4")!!))
        assertEquals("Nf3", p.san(p.parseUci("g1f3")!!))
        val r = Position.fromFen("4k3/8/8/8/8/8/4K3/R6R w - - 0 1")
        assertEquals("Rad1", r.san(r.parseUci("a1d1")!!))
        assertEquals("Rhd1", r.san(r.parseUci("h1d1")!!))
        val d = Position.fromFen("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertEquals("Rd1", d.san(d.parseUci("a1d1")!!))
        assertEquals("O-O", d.san(d.parseUci("e1g1")!!))
        assertEquals("O-O-O", d.san(d.parseUci("e1c1")!!))
        val promo = Position.fromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        assertEquals("a8=Q+", promo.san(promo.parseUci("a7a8q")!!))
        assertEquals("a8=N", promo.san(promo.parseUci("a7a8n")!!))
    }

    @Test fun sanParsingAcceptsVariants() {
        val p = Position.start
        assertEquals("e2e4", p.parseSan("e4")!!.uci)
        assertEquals("g1f3", p.parseSan("Nf3")!!.uci)
        assertNull(p.parseSan("Nf6"))
        val d = Position.fromFen("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertEquals("e1g1", d.parseSan("O-O")!!.uci)
        assertEquals("e1c1", d.parseSan("0-0-0")!!.uci)
    }

    @Test fun mateAndStalemate() {
        val mate = Position.fromFen("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")
        assertEquals(GameStatus.CHECKMATE, mate.status())
        val stale = Position.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")
        assertEquals(GameStatus.STALEMATE, stale.status())
        assertEquals(GameStatus.DRAW_INSUFFICIENT_MATERIAL, Position.fromFen("8/8/4k3/8/8/3KB3/8/8 w - - 0 1").status())
        assertEquals(GameStatus.ONGOING, Position.start.status())
        assertEquals("Qh4#", Position.fromFen("rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2").let { it.san(it.parseSan("Qh4")!!) })
    }

    @Test fun validatorFindsProblems() {
        assertTrue(PositionValidator.isValid(Position.start))
        assertTrue(PositionValidator.validate(Position.fromFen("8/8/8/8/8/8/8/4K3 w - - 0 1")).any { "no king" in it })
        assertTrue(PositionValidator.validate(Position.fromFen("4k3/8/8/8/8/8/8/3KK3 w - - 0 1")).any { "2 kings" in it })
        assertTrue(PositionValidator.validate(Position.fromFen("P3k3/8/8/8/8/8/8/4K3 w - - 0 1")).any { "pawn" in it })
        // black king in check by the rook but it's White's turn -> illegal
        val illegal = Position.fromFen("4k3/8/8/8/8/8/8/R3K3 w - - 0 1").let { it.with(board = it.board.also { b -> b[squareFromName("a1")] = EMPTY; b[squareFromName("e2")] = makePiece(ROOK, true) }) }
        assertTrue(PositionValidator.validate(illegal).any { "in check" in it })
        assertTrue(PositionValidator.isValid(illegal.withTurn(false)))
    }

    @Test fun sanitizeDropsImpossibleCastlingAndEp() {
        val p = Position.fromFen("4k3/8/8/8/8/8/8/4K2R w KQkq e3 0 1")
        val s = PositionValidator.sanitized(p)
        assertEquals(CASTLE_WK, s.castling)
        assertEquals(-1, s.ep)
        assertEquals(CASTLE_WK or CASTLE_WQ or CASTLE_BK or CASTLE_BQ, PositionValidator.possibleCastling(Position.start))
    }
}
