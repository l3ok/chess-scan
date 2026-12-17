package za.chessscan.engine

import kotlin.math.exp
import kotlin.math.abs

/** Score from White's point of view: either centipawns, or a forced mate ([mate] > 0 = White mates in N, < 0 = Black does). */
data class Eval(val cp: Int, val mate: Int? = null) {
    val isMate: Boolean get() = mate != null

    /** "+0.35", "-1.20", "M4" (White mates in 4) or "-M2" (Black mates in 2). */
    fun text(): String = when {
        mate != null && mate > 0 -> "M$mate"
        mate != null -> "-M${abs(mate)}"
        else -> String.format(java.util.Locale.US, "%+.2f", cp / 100.0).let { if (cp == 0) "0.00" else it }
    }

    /** White's winning chances 0..1 (lichess formula), used for the evaluation bar. */
    fun whiteShare(): Double = when {
        mate != null -> if (mate > 0) 1.0 else 0.0
        else -> 0.5 + 0.5 * (2.0 / (1.0 + exp(-0.00368208 * cp)) - 1.0)
    }

    /** Comparable "how good for White" number (mates dominate). */
    val sortKey: Int get() = if (mate != null) (if (mate > 0) 100000 - mate else -100000 - mate) else cp
}

/** A raw score as reported by the engine, from the side to move's point of view. */
data class UciScore(val cp: Int?, val mate: Int?, val lowerBound: Boolean = false, val upperBound: Boolean = false) {
    fun toWhite(whiteToMove: Boolean): Eval {
        val sign = if (whiteToMove) 1 else -1
        return if (mate != null) Eval(if (mate > 0) 30000 * sign else -30000 * sign, mate * sign) else Eval((cp ?: 0) * sign)
    }
}

data class InfoLine(
    val depth: Int,
    val multipv: Int,
    val score: UciScore,
    val pv: List<String>,
    val nodes: Long = 0,
    val nps: Long = 0,
)

/** One ranked candidate line. [moves] are UCI strings beginning with the candidate move. */
data class PvLine(val rank: Int, val depth: Int, val eval: Eval, val moves: List<String>)

data class Analysis(
    val requestId: Long,
    val fen: String,
    val whiteToMove: Boolean,
    val depth: Int,
    val lines: List<PvLine>,
    val nps: Long = 0,
    val finished: Boolean = false,
)

/**
 * [limitElo] null = full strength; otherwise UCI_LimitStrength with that Elo.
 * Exactly one of [movetimeMs] / [depth] may be set; if both are null the search is infinite until stopped.
 */
data class SearchRequest(
    val id: Long,
    val fen: String,
    val whiteToMove: Boolean,
    val multiPv: Int = 5,
    val movetimeMs: Int? = null,
    val depth: Int? = null,
    val limitElo: Int? = null,
)

interface SearchListener {
    fun onUpdate(analysis: Analysis) {}
    /** [bestMove] is a UCI move, or null when the position has no legal move. */
    fun onBestMove(bestMove: String?, analysis: Analysis) {}
}

/** Line-based connection to a UCI engine. */
interface UciTransport {
    fun send(line: String)
    /** Must be called before [start]; [listener] gets every output line, and null when the engine's output ends. */
    fun setListener(listener: (String?) -> Unit)
    fun start()
    fun close()
}
