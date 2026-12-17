package za.chessscan.engine

object UciParser {
    /** Parses `info depth 12 ... multipv 2 score cp 34 ... pv e2e4 e7e5`. Returns null for lines without a score and PV (e.g. `info string`). */
    fun parseInfo(line: String): InfoLine? {
        if (!line.startsWith("info ")) return null
        val t = line.trim().split(Regex("\\s+"))
        var depth = 0
        var multipv = 1
        var cp: Int? = null
        var mate: Int? = null
        var lower = false
        var upper = false
        var nodes = 0L
        var nps = 0L
        var pv: List<String> = emptyList()
        var i = 1
        while (i < t.size) {
            when (t[i]) {
                "depth" -> { depth = t.getOrNull(i + 1)?.toIntOrNull() ?: depth; i += 2 }
                "multipv" -> { multipv = t.getOrNull(i + 1)?.toIntOrNull() ?: multipv; i += 2 }
                "nodes" -> { nodes = t.getOrNull(i + 1)?.toLongOrNull() ?: nodes; i += 2 }
                "nps" -> { nps = t.getOrNull(i + 1)?.toLongOrNull() ?: nps; i += 2 }
                "score" -> {
                    when (t.getOrNull(i + 1)) {
                        "cp" -> cp = t.getOrNull(i + 2)?.toIntOrNull()
                        "mate" -> mate = t.getOrNull(i + 2)?.toIntOrNull()
                    }
                    i += 3
                }
                "lowerbound" -> { lower = true; i++ }
                "upperbound" -> { upper = true; i++ }
                "pv" -> { pv = t.subList(i + 1, t.size); i = t.size }
                "string" -> return null
                else -> i++
            }
        }
        if (cp == null && mate == null) return null
        if (pv.isEmpty()) return null
        return InfoLine(depth, multipv, UciScore(cp, mate, lower, upper), pv, nodes, nps)
    }

    /** `bestmove e2e4 ponder e7e5` -> "e2e4"; `bestmove (none)` -> null. */
    fun parseBestMove(line: String): String? {
        val t = line.trim().split(Regex("\\s+"))
        val m = t.getOrNull(1) ?: return null
        return if (m == "(none)" || m == "0000") null else m
    }
}
