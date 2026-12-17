package za.chessscan.chess

/** Piece codes: 0 = empty, 1..6 = white P N B R Q K, 9..14 = black p n b r q k. */
const val EMPTY = 0
const val PAWN = 1
const val KNIGHT = 2
const val BISHOP = 3
const val ROOK = 4
const val QUEEN = 5
const val KING = 6

fun pieceType(p: Int): Int = p and 7
fun isWhitePiece(p: Int): Boolean = p in 1..6
fun isBlackPiece(p: Int): Boolean = p in 9..14
fun makePiece(type: Int, white: Boolean): Int = if (white) type else type + 8

private const val PIECE_CHARS = "PNBRQK"

fun pieceChar(p: Int): Char {
    if (p == EMPTY) return '.'
    val c = PIECE_CHARS[pieceType(p) - 1]
    return if (isWhitePiece(p)) c else c.lowercaseChar()
}

fun pieceFromChar(c: Char): Int {
    val i = PIECE_CHARS.indexOf(c.uppercaseChar())
    if (i < 0) return EMPTY
    return makePiece(i + 1, c.isUpperCase())
}

/** Squares are 0..63 with a1 = 0, b1 = 1, ... h1 = 7, a2 = 8, ... h8 = 63. */
fun file(sq: Int): Int = sq and 7
fun rank(sq: Int): Int = sq shr 3
fun square(file: Int, rank: Int): Int = rank * 8 + file
fun squareName(sq: Int): String = "${'a' + file(sq)}${'1' + rank(sq)}"
fun squareFromName(s: String): Int {
    if (s.length != 2 || s[0] !in 'a'..'h' || s[1] !in '1'..'8') return -1
    return square(s[0] - 'a', s[1] - '1')
}

/** [promo] is 0 or one of KNIGHT, BISHOP, ROOK, QUEEN. */
data class Move(val from: Int, val to: Int, val promo: Int = 0) {
    val uci: String
        get() = squareName(from) + squareName(to) + (if (promo != 0) PIECE_CHARS[promo - 1].lowercaseChar().toString() else "")

    override fun toString() = uci

    companion object {
        fun fromUci(s: String): Move? {
            if (s.length < 4) return null
            val f = squareFromName(s.substring(0, 2))
            val t = squareFromName(s.substring(2, 4))
            if (f < 0 || t < 0) return null
            var promo = 0
            if (s.length >= 5) {
                promo = PIECE_CHARS.indexOf(s[4].uppercaseChar()) + 1
                if (promo !in KNIGHT..QUEEN) return null
            }
            return Move(f, t, promo)
        }
    }
}

enum class GameStatus { ONGOING, CHECKMATE, STALEMATE, DRAW_FIFTY_MOVES, DRAW_INSUFFICIENT_MATERIAL }

const val CASTLE_WK = 1
const val CASTLE_WQ = 2
const val CASTLE_BK = 4
const val CASTLE_BQ = 8
