package za.chessscan.chess

data class PlayedMove(val move: Move, val san: String)

/** A start position plus the moves played from it. Immutable: every change returns a new Game. */
class Game(val start: Position, val moves: List<PlayedMove> = emptyList()) {
    val positions: List<Position> by lazy {
        val out = ArrayList<Position>(moves.size + 1)
        var p = start
        out.add(p)
        for (m in moves) { p = p.play(m.move); out.add(p) }
        out
    }
    val position: Position get() = positions.last()
    val lastMove: Move? get() = moves.lastOrNull()?.move

    fun play(m: Move): Game = Game(start, moves + PlayedMove(m, position.san(m)))

    fun undo(count: Int = 1): Game = Game(start, moves.dropLast(count.coerceAtMost(moves.size)))

    fun playSan(text: String): Game? = position.parseSan(text)?.let { play(it) }

    fun isThreefoldRepetition(): Boolean {
        val cur = position
        return positions.count { it == cur } >= 3
    }

    /** Result of the game so far, taking repetition into account. */
    fun status(): GameStatus = position.status()

    /** "1. e4 e5 2. Nf3" style text, starting numbering from the start position. */
    fun moveText(): String {
        val sb = StringBuilder()
        var white = start.whiteToMove
        var n = start.fullmove
        for ((i, pm) in moves.withIndex()) {
            if (white) sb.append(n).append(". ") else if (i == 0) sb.append(n).append("... ")
            sb.append(pm.san).append(' ')
            if (!white) n++
            white = !white
        }
        return sb.toString().trim()
    }

    companion object {
        fun new(): Game = Game(Position.start)
        fun from(position: Position): Game = Game(position)
    }
}
