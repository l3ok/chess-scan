package za.chessscan.chess

/** Checks that a (possibly photo-derived) position is something the engine can safely be given. */
object PositionValidator {

    /** Human-readable problems; empty list means the position is fine to analyse. */
    fun validate(pos: Position): List<String> {
        val errors = ArrayList<String>()
        var wk = 0; var bk = 0; var wp = 0; var bp = 0; var wTotal = 0; var bTotal = 0
        for (sq in 0 until 64) {
            val p = pos[sq]
            if (p == EMPTY) continue
            val white = isWhitePiece(p)
            if (white) wTotal++ else bTotal++
            when (pieceType(p)) {
                KING -> if (white) wk++ else bk++
                PAWN -> {
                    if (white) wp++ else bp++
                    if (rank(sq) == 0 || rank(sq) == 7) errors.add("A pawn can't be on ${squareName(sq)}")
                }
            }
        }
        if (wk != 1) errors.add(if (wk == 0) "White has no king" else "White has $wk kings")
        if (bk != 1) errors.add(if (bk == 0) "Black has no king" else "Black has $bk kings")
        if (wp > 8) errors.add("White has $wp pawns")
        if (bp > 8) errors.add("Black has $bp pawns")
        if (wTotal > 16) errors.add("White has $wTotal pieces")
        if (bTotal > 16) errors.add("Black has $bTotal pieces")
        if (wk == 1 && bk == 1) {
            if (pos.isInCheck(!pos.whiteToMove)) {
                val who = if (pos.whiteToMove) "Black" else "White"
                errors.add("$who is in check but it's ${if (pos.whiteToMove) "White" else "Black"}'s turn")
            }
        }
        return errors
    }

    fun isValid(pos: Position): Boolean = validate(pos).isEmpty()

    /** Castling rights that the piece placement actually allows. */
    fun possibleCastling(pos: Position): Int {
        var c = 0
        if (pos[4] == makePiece(KING, true)) {
            if (pos[7] == makePiece(ROOK, true)) c = c or CASTLE_WK
            if (pos[0] == makePiece(ROOK, true)) c = c or CASTLE_WQ
        }
        if (pos[60] == makePiece(KING, false)) {
            if (pos[63] == makePiece(ROOK, false)) c = c or CASTLE_BK
            if (pos[56] == makePiece(ROOK, false)) c = c or CASTLE_BQ
        }
        return c
    }

    /** True if an en-passant target on [sq] is consistent with the board and side to move. */
    fun isPlausibleEp(pos: Position, sq: Int): Boolean {
        if (sq < 0) return false
        val white = pos.whiteToMove
        // White to move: target on rank 6 (index 5), black pawn just moved to rank 5 (index 4)
        if (rank(sq) != (if (white) 5 else 2)) return false
        val pawnSq = if (white) sq - 8 else sq + 8
        val behindSq = if (white) sq + 8 else sq - 8
        if (pos[sq] != EMPTY || pos[behindSq] != EMPTY) return false
        if (pos[pawnSq] != makePiece(PAWN, !white)) return false
        val mine = makePiece(PAWN, white)
        val f = file(pawnSq)
        return (f > 0 && pos[pawnSq - 1] == mine) || (f < 7 && pos[pawnSq + 1] == mine)
    }

    /** Drops castling rights / en-passant squares that the board cannot support, so the engine never sees them. */
    fun sanitized(pos: Position): Position {
        val castling = pos.castling and possibleCastling(pos)
        val ep = if (isPlausibleEp(pos, pos.ep)) pos.ep else -1
        return Position(pos.board, pos.whiteToMove, castling, ep, pos.halfmove, pos.fullmove)
    }
}
