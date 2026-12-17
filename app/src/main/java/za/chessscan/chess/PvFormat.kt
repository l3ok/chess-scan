package za.chessscan.chess

/** Turns an engine principal variation (UCI moves) into readable SAN text. */
object PvFormat {
    data class Result(val firstSan: String, val text: String)

    /** [text] is "1.Nf3 e5 2.Nc3 Nf6 ..." (numbered from the position's move number); stops at the first illegal move. */
    fun format(pos: Position, uciMoves: List<String>, maxPlies: Int = 10): Result? {
        var p = pos
        val sb = StringBuilder()
        var first = ""
        var n = 0
        for (u in uciMoves) {
            if (n >= maxPlies) break
            val m = p.parseUci(u) ?: break
            val san = p.san(m)
            if (n == 0) first = san
            if (p.whiteToMove) sb.append(p.fullmove).append('.') else if (n == 0) sb.append(p.fullmove).append("...")
            sb.append(san).append(' ')
            p = p.play(m)
            n++
        }
        if (n == 0) return null
        return Result(first, sb.toString().trim())
    }
}
