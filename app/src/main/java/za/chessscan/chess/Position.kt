package za.chessscan.chess

import kotlin.math.abs

/**
 * An immutable chess position with legal move generation, SAN and FEN support.
 * [board] is indexed by square (a1 = 0 ... h8 = 63).
 */
class Position(
    board: IntArray,
    val whiteToMove: Boolean,
    val castling: Int,
    /** En-passant target square, or -1. Only kept when an enemy pawn could actually capture there. */
    val ep: Int,
    val halfmove: Int = 0,
    val fullmove: Int = 1,
) {
    private val cells: IntArray = board.copyOf()
    val board: IntArray get() = cells.copyOf()

    operator fun get(sq: Int): Int = cells[sq]

    fun kingSquare(white: Boolean): Int {
        val k = makePiece(KING, white)
        for (i in 0 until 64) if (cells[i] == k) return i
        return -1
    }

    fun withTurn(white: Boolean): Position = Position(cells, white, castling, ep = -1, halfmove, fullmove)

    fun with(board: IntArray = cells, whiteToMove: Boolean = this.whiteToMove, castling: Int = this.castling, ep: Int = this.ep): Position =
        Position(board, whiteToMove, castling, ep, halfmove, fullmove)

    // ---- attacks -------------------------------------------------------------------------------------------------

    /** Is [sq] attacked by any piece of the given colour? */
    fun isAttacked(sq: Int, byWhite: Boolean): Boolean {
        val f = file(sq)
        val r = rank(sq)
        val pawnRank = if (byWhite) r - 1 else r + 1
        if (pawnRank in 0..7) {
            val pawn = makePiece(PAWN, byWhite)
            if (f > 0 && cells[square(f - 1, pawnRank)] == pawn) return true
            if (f < 7 && cells[square(f + 1, pawnRank)] == pawn) return true
        }
        val knight = makePiece(KNIGHT, byWhite)
        for (o in KNIGHT_OFFSETS) {
            val nf = f + o[0]
            val nr = r + o[1]
            if (nf in 0..7 && nr in 0..7 && cells[square(nf, nr)] == knight) return true
        }
        val king = makePiece(KING, byWhite)
        for (df in -1..1) for (dr in -1..1) {
            if (df == 0 && dr == 0) continue
            val nf = f + df
            val nr = r + dr
            if (nf in 0..7 && nr in 0..7 && cells[square(nf, nr)] == king) return true
        }
        val rook = makePiece(ROOK, byWhite)
        val bishop = makePiece(BISHOP, byWhite)
        val queen = makePiece(QUEEN, byWhite)
        for (d in ROOK_DIRS) {
            var nf = f + d[0]
            var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val p = cells[square(nf, nr)]
                if (p != EMPTY) {
                    if (p == rook || p == queen) return true
                    break
                }
                nf += d[0]; nr += d[1]
            }
        }
        for (d in BISHOP_DIRS) {
            var nf = f + d[0]
            var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val p = cells[square(nf, nr)]
                if (p != EMPTY) {
                    if (p == bishop || p == queen) return true
                    break
                }
                nf += d[0]; nr += d[1]
            }
        }
        return false
    }

    fun isInCheck(white: Boolean = whiteToMove): Boolean {
        val k = kingSquare(white)
        return k >= 0 && isAttacked(k, !white)
    }

    // ---- move generation -----------------------------------------------------------------------------------------

    private fun pseudoMoves(): List<Move> {
        val out = ArrayList<Move>(48)
        val white = whiteToMove
        for (from in 0 until 64) {
            val p = cells[from]
            if (p == EMPTY || isWhitePiece(p) != white) continue
            val f = file(from)
            val r = rank(from)
            when (pieceType(p)) {
                PAWN -> {
                    val dir = if (white) 1 else -1
                    val startRank = if (white) 1 else 6
                    val lastRank = if (white) 7 else 0
                    val r1 = r + dir
                    if (r1 in 0..7) {
                        if (cells[square(f, r1)] == EMPTY) {
                            addPawn(out, from, square(f, r1), r1 == lastRank)
                            if (r == startRank && cells[square(f, r + 2 * dir)] == EMPTY) out.add(Move(from, square(f, r + 2 * dir)))
                        }
                        for (df in intArrayOf(-1, 1)) {
                            val nf = f + df
                            if (nf !in 0..7) continue
                            val to = square(nf, r1)
                            val t = cells[to]
                            if (t != EMPTY && isWhitePiece(t) != white) addPawn(out, from, to, r1 == lastRank)
                            else if (t == EMPTY && to == ep && cells[if (white) to - 8 else to + 8] == makePiece(PAWN, !white)) out.add(Move(from, to))
                        }
                    }
                }
                KNIGHT -> for (o in KNIGHT_OFFSETS) addStep(out, from, f + o[0], r + o[1], white)
                KING -> {
                    for (df in -1..1) for (dr in -1..1) if (df != 0 || dr != 0) addStep(out, from, f + df, r + dr, white)
                    addCastling(out, from, white)
                }
                BISHOP -> addSliding(out, from, BISHOP_DIRS, white)
                ROOK -> addSliding(out, from, ROOK_DIRS, white)
                QUEEN -> {
                    addSliding(out, from, BISHOP_DIRS, white)
                    addSliding(out, from, ROOK_DIRS, white)
                }
            }
        }
        return out
    }

    private fun addPawn(out: MutableList<Move>, from: Int, to: Int, promotes: Boolean) {
        if (promotes) {
            out.add(Move(from, to, QUEEN)); out.add(Move(from, to, ROOK))
            out.add(Move(from, to, BISHOP)); out.add(Move(from, to, KNIGHT))
        } else out.add(Move(from, to))
    }

    private fun addStep(out: MutableList<Move>, from: Int, nf: Int, nr: Int, white: Boolean) {
        if (nf !in 0..7 || nr !in 0..7) return
        val to = square(nf, nr)
        val t = cells[to]
        if (t == EMPTY || isWhitePiece(t) != white) out.add(Move(from, to))
    }

    private fun addSliding(out: MutableList<Move>, from: Int, dirs: Array<IntArray>, white: Boolean) {
        for (d in dirs) {
            var nf = file(from) + d[0]
            var nr = rank(from) + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val to = square(nf, nr)
                val t = cells[to]
                if (t == EMPTY) out.add(Move(from, to))
                else {
                    if (isWhitePiece(t) != white) out.add(Move(from, to))
                    break
                }
                nf += d[0]; nr += d[1]
            }
        }
    }

    private fun addCastling(out: MutableList<Move>, from: Int, white: Boolean) {
        val home = if (white) 4 else 60
        if (from != home) return
        val kSide = if (white) CASTLE_WK else CASTLE_BK
        val qSide = if (white) CASTLE_WQ else CASTLE_BQ
        val rook = makePiece(ROOK, white)
        if (castling and (kSide or qSide) == 0) return
        if (isAttacked(home, !white)) return
        if (castling and kSide != 0 && cells[home + 3] == rook && cells[home + 1] == EMPTY && cells[home + 2] == EMPTY &&
            !isAttacked(home + 1, !white)
        ) out.add(Move(home, home + 2))
        if (castling and qSide != 0 && cells[home - 4] == rook && cells[home - 1] == EMPTY && cells[home - 2] == EMPTY &&
            cells[home - 3] == EMPTY && !isAttacked(home - 1, !white)
        ) out.add(Move(home, home - 2))
    }

    fun legalMoves(): List<Move> {
        val white = whiteToMove
        return pseudoMoves().filter { m ->
            val next = play(m)
            val k = next.kingSquare(white)
            k >= 0 && !next.isAttacked(k, !white)
        }
    }

    fun legalMovesFrom(sq: Int): List<Move> = legalMoves().filter { it.from == sq }

    // ---- playing a move --------------------------------------------------------------------------------------------

    /** Applies [m] (assumed legal) and returns the resulting position. */
    fun play(m: Move): Position {
        val b = cells.copyOf()
        val p = b[m.from]
        val white = isWhitePiece(p)
        val type = pieceType(p)
        val target = b[m.to]
        var isCapture = target != EMPTY
        var newCastling = castling
        b[m.from] = EMPTY
        if (type == PAWN && m.to == ep && target == EMPTY && file(m.from) != file(m.to)) {
            b[if (white) m.to - 8 else m.to + 8] = EMPTY
            isCapture = true
        }
        b[m.to] = if (m.promo != 0) makePiece(m.promo, white) else p
        if (type == KING && abs(m.to - m.from) == 2) {
            if (m.to > m.from) { b[m.from + 1] = b[m.from + 3]; b[m.from + 3] = EMPTY }
            else { b[m.from - 1] = b[m.from - 4]; b[m.from - 4] = EMPTY }
        }
        if (type == KING) newCastling = newCastling and (if (white) (CASTLE_WK or CASTLE_WQ).inv() else (CASTLE_BK or CASTLE_BQ).inv())
        for (s in intArrayOf(m.from, m.to)) when (s) {
            0 -> newCastling = newCastling and CASTLE_WQ.inv()
            7 -> newCastling = newCastling and CASTLE_WK.inv()
            56 -> newCastling = newCastling and CASTLE_BQ.inv()
            63 -> newCastling = newCastling and CASTLE_BK.inv()
        }
        var newEp = -1
        if (type == PAWN && abs(m.to - m.from) == 16) {
            val enemyPawn = makePiece(PAWN, !white)
            val f = file(m.to)
            if ((f > 0 && b[m.to - 1] == enemyPawn) || (f < 7 && b[m.to + 1] == enemyPawn)) newEp = (m.from + m.to) / 2
        }
        val half = if (type == PAWN || isCapture) 0 else halfmove + 1
        return Position(b, !white, newCastling, newEp, half, if (white) fullmove else fullmove + 1)
    }

    // ---- game status -----------------------------------------------------------------------------------------------

    fun status(): GameStatus {
        if (legalMoves().isEmpty()) return if (isInCheck()) GameStatus.CHECKMATE else GameStatus.STALEMATE
        if (hasInsufficientMaterial()) return GameStatus.DRAW_INSUFFICIENT_MATERIAL
        if (halfmove >= 100) return GameStatus.DRAW_FIFTY_MOVES
        return GameStatus.ONGOING
    }

    fun hasInsufficientMaterial(): Boolean {
        val minors = ArrayList<Int>() // squares of bishops/knights
        var bishopsOnLight = 0
        var bishopsOnDark = 0
        for (i in 0 until 64) {
            val p = cells[i]
            when (pieceType(p)) {
                PAWN, ROOK, QUEEN -> return false
                KNIGHT -> minors.add(i)
                BISHOP -> { minors.add(i); if ((file(i) + rank(i)) % 2 == 1) bishopsOnLight++ else bishopsOnDark++ }
            }
        }
        if (minors.size <= 1) return true
        // only bishops, all on the same colour complex
        val onlyBishops = minors.all { pieceType(cells[it]) == BISHOP }
        return onlyBishops && (bishopsOnLight == 0 || bishopsOnDark == 0)
    }

    // ---- SAN -------------------------------------------------------------------------------------------------------

    fun san(m: Move, legal: List<Move> = legalMoves()): String {
        val p = cells[m.from]
        val type = pieceType(p)
        val sb = StringBuilder()
        if (type == KING && abs(m.to - m.from) == 2) {
            sb.append(if (m.to > m.from) "O-O" else "O-O-O")
        } else {
            val capture = cells[m.to] != EMPTY || (type == PAWN && file(m.from) != file(m.to))
            if (type == PAWN) {
                if (capture) sb.append('a' + file(m.from)).append('x')
                sb.append(squareName(m.to))
                if (m.promo != 0) sb.append('=').append(PIECE_LETTERS[m.promo - 1])
            } else {
                sb.append(PIECE_LETTERS[type - 1])
                val others = legal.filter { it.to == m.to && it.from != m.from && cells[it.from] == p }
                if (others.isNotEmpty()) {
                    val sameFile = others.any { file(it.from) == file(m.from) }
                    val sameRank = others.any { rank(it.from) == rank(m.from) }
                    if (!sameFile) sb.append('a' + file(m.from))
                    else if (!sameRank) sb.append('1' + rank(m.from))
                    else sb.append(squareName(m.from))
                }
                if (capture) sb.append('x')
                sb.append(squareName(m.to))
            }
        }
        val after = play(m)
        if (after.isInCheck()) sb.append(if (after.legalMoves().isEmpty()) '#' else '+')
        return sb.toString()
    }

    /** Parses a SAN move (check marks and annotations optional). Returns null if it isn't legal here. */
    fun parseSan(text: String): Move? {
        val wanted = stripSan(text)
        if (wanted.isEmpty()) return null
        val legal = legalMoves()
        return legal.firstOrNull { stripSan(san(it, legal)) == wanted }
            ?: legal.firstOrNull { stripSan(san(it, legal)).replace("x", "") == wanted.replace("x", "") }
    }

    fun parseUci(text: String): Move? {
        val m = Move.fromUci(text) ?: return null
        return legalMoves().firstOrNull { it == m }
    }

    // ---- FEN -------------------------------------------------------------------------------------------------------

    fun toFen(): String {
        val sb = StringBuilder()
        for (r in 7 downTo 0) {
            var empty = 0
            for (f in 0..7) {
                val p = cells[square(f, r)]
                if (p == EMPTY) empty++ else {
                    if (empty > 0) { sb.append(empty); empty = 0 }
                    sb.append(pieceChar(p))
                }
            }
            if (empty > 0) sb.append(empty)
            if (r > 0) sb.append('/')
        }
        sb.append(if (whiteToMove) " w " else " b ")
        var c = ""
        if (castling and CASTLE_WK != 0) c += "K"
        if (castling and CASTLE_WQ != 0) c += "Q"
        if (castling and CASTLE_BK != 0) c += "k"
        if (castling and CASTLE_BQ != 0) c += "q"
        sb.append(if (c.isEmpty()) "-" else c).append(' ')
        sb.append(if (ep >= 0) squareName(ep) else "-").append(' ').append(halfmove).append(' ').append(fullmove)
        return sb.toString()
    }

    fun perft(depth: Int): Long {
        if (depth == 0) return 1
        val moves = legalMoves()
        if (depth == 1) return moves.size.toLong()
        var n = 0L
        for (m in moves) n += play(m).perft(depth - 1)
        return n
    }

    override fun equals(other: Any?): Boolean =
        other is Position && other.whiteToMove == whiteToMove && other.castling == castling && other.ep == ep &&
            other.cells.contentEquals(cells)

    override fun hashCode(): Int = cells.contentHashCode() * 31 + (if (whiteToMove) 1 else 0) + castling * 7 + ep

    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        private const val PIECE_LETTERS = "PNBRQK"
        private val KNIGHT_OFFSETS = arrayOf(
            intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2),
            intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2),
        )
        private val ROOK_DIRS = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        private val BISHOP_DIRS = arrayOf(intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1))

        val start: Position by lazy { fromFen(START_FEN) }

        fun empty(whiteToMove: Boolean = true): Position = Position(IntArray(64), whiteToMove, 0, -1)

        private fun stripSan(s: String): String = s.trim().replace("+", "").replace("#", "").replace("!", "").replace("?", "")
            .replace("0-0-0", "O-O-O").replace("0-0", "O-O").replace("=", "").replace(" ", "")

        /** Parses a FEN string; castling/en-passant fields are taken as given (use [PositionValidator.sanitized] to repair them). */
        fun fromFen(fen: String): Position {
            val parts = fen.trim().split(Regex("\\s+"))
            require(parts.size >= 2) { "FEN needs at least a board and a side to move" }
            val rows = parts[0].split('/')
            require(rows.size == 8) { "FEN board needs 8 ranks" }
            val b = IntArray(64)
            for ((i, row) in rows.withIndex()) {
                val r = 7 - i
                var f = 0
                for (ch in row) {
                    if (ch in '1'..'8') f += ch - '0'
                    else {
                        val p = pieceFromChar(ch)
                        require(p != EMPTY && f < 8) { "Bad FEN piece '$ch'" }
                        b[square(f, r)] = p
                        f++
                    }
                }
                require(f == 8) { "FEN rank ${r + 1} does not have 8 files" }
            }
            val white = when (parts[1]) { "w" -> true; "b" -> false; else -> throw IllegalArgumentException("Bad side to move") }
            var castling = 0
            if (parts.size > 2) for (c in parts[2]) when (c) {
                'K' -> castling = castling or CASTLE_WK
                'Q' -> castling = castling or CASTLE_WQ
                'k' -> castling = castling or CASTLE_BK
                'q' -> castling = castling or CASTLE_BQ
            }
            val ep = if (parts.size > 3) squareFromName(parts[3]) else -1
            val half = parts.getOrNull(4)?.toIntOrNull() ?: 0
            val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
            return Position(b, white, castling, ep, half, full)
        }
    }
}
