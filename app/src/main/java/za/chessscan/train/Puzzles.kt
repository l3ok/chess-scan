package za.chessscan.train

import za.chessscan.chess.*

/**
 * A tactics puzzle in the Lichess layout: [fen] is the position BEFORE the opponent's move, [moves] are UCI and the first one
 * is that opponent move. The solver answers from the second move on; later odd moves are the opponent's forced replies.
 */
data class Puzzle(
    val id: String,
    val fen: String,
    val moves: List<String>,
    val rating: Int,
    val themes: Set<String>,
    /** Shown while solving (traps carry their name here). */
    val title: String = "",
    /** Shown after solving. */
    val note: String = "",
) {
    /** The board after the opponent's move, and the solver's line (solver, reply, solver, ...); null if the data is not legal. */
    fun prepare(): Prepared? {
        val start = runCatching { Position.fromFen(fen) }.getOrNull() ?: return null
        val setup = start.parseUci(moves[0]) ?: return null
        var game = Game.from(start).play(setup)
        var p = game.position
        val line = ArrayList<Move>()
        for (u in moves.drop(1)) {
            val m = p.parseUci(u) ?: return null
            line.add(m); p = p.play(m)
        }
        if (line.isEmpty()) return null
        return Prepared(game, line)
    }

    class Prepared(val game: Game, val line: List<Move>) { val solverWhite: Boolean get() = game.position.whiteToMove }
}

class PuzzleTheme(val key: String, val label: String, val blurb: String)

object PuzzleThemes {
    const val MIXED = "mixed"
    const val TRAP = "trap"

    val all = listOf(
        PuzzleTheme("mateIn1", "Mate in 1", "Find the move that checkmates."),
        PuzzleTheme("mateIn2", "Mate in 2", "Force mate on the next move, whatever the reply."),
        PuzzleTheme("mateIn3", "Mate in 3", "A forced mate in three moves."),
        PuzzleTheme("fork", "Forks", "One piece attacks two things at once."),
        PuzzleTheme("pin", "Pins", "Use a piece that cannot move without exposing something more valuable."),
        PuzzleTheme("skewer", "Skewers", "Attack a valuable piece so that it must move and drops the piece behind it."),
        PuzzleTheme("backRankMate", "Back-rank mates", "The king is trapped behind its own pawns."),
        PuzzleTheme("discoveredAttack", "Discovered attacks", "Move one piece to unleash another."),
        PuzzleTheme("hangingPiece", "Hanging pieces", "Spot the piece left undefended."),
        PuzzleTheme(TRAP, "Opening traps", "Famous opening tricks: the opponent has just fallen in — punish it."),
    )

    fun label(key: String): String = all.firstOrNull { it.key == key }?.label ?: "Mixed puzzles"

    /** Lines are tab separated: id, fen, uci moves, rating, themes (space separated). Bad lines are skipped. */
    fun parse(text: String): List<Puzzle> = text.lineSequence().mapNotNull { line ->
        val f = line.split('\t')
        if (f.size < 5) return@mapNotNull null
        val moves = f[2].trim().split(' ').filter { it.isNotEmpty() }
        val rating = f[3].trim().toIntOrNull() ?: return@mapNotNull null
        if (moves.size < 2 || f[0].isBlank()) null else Puzzle(f[0].trim(), f[1].trim(), moves, rating, f[4].trim().split(' ').filter { it.isNotEmpty() }.toSet())
    }.toList()
}

/** A famous opening trap: [setup] ends with the opponent's mistake, [solution] is the punishment (solver move first). */
class Trap(val name: String, val note: String, val setup: String, val solution: String) {
    fun toPuzzle(index: Int): Puzzle {
        var g = Game.new()
        val setupMoves = setup.split(' ').filter { it.isNotBlank() }
        for (t in setupMoves.dropLast(1)) g = g.playSan(t) ?: throw IllegalStateException("Trap '$name': illegal move $t")
        val before = g.position
        val last = before.parseSan(setupMoves.last()) ?: throw IllegalStateException("Trap '$name': illegal move ${setupMoves.last()}")
        var p = before.play(last)
        val uci = arrayListOf(last.uci)
        for (t in solution.split(' ').filter { it.isNotBlank() }) {
            val m = p.parseSan(t) ?: throw IllegalStateException("Trap '$name': illegal move $t")
            uci.add(m.uci); p = p.play(m)
        }
        return Puzzle("trap-$index", before.toFen(), uci, 1000 + index, setOf(PuzzleThemes.TRAP), title = name, note = note)
    }
}

object Traps {
    val all = listOf(
        Trap("Scholar's mate", "A queen and bishop aimed at f7 end the game quickly when Black ignores the threat.",
            "e4 e5 Bc4 Nc6 Qh5 Nf6", "Qxf7#"),
        Trap("Légal's mate", "Black took the queen, but the bishop sacrifice on f7 and the knight on d5 mate with just minor pieces.",
            "e4 e5 Nf3 d6 Bc4 Bg4 Nc3 g6 Nxe5 Bxd1", "Bxf7+ Ke7 Nd5#"),
        Trap("Petrov trap", "After Nxe5 the e-file opens: the knight's discovered check wins Black's queen.",
            "e4 e5 Nf3 Nf6 Nxe5 Nxe4 Qe2 Nf6", "Nc6+ Qe7 Nxe7"),
        Trap("Fried Liver", "Sacrifice the knight on f7 to drag the king into the open.",
            "e4 e5 Nf3 Nc6 Bc4 Nf6 Ng5 d5 exd5 Nxd5", "Nxf7 Kxf7 Qf3+ Ke6 Nc3"),
        Trap("Elephant trap", "Greedy White took on d5 — the pin on the d-file wins a whole piece for Black.",
            "d4 d5 c4 e6 Nc3 Nf6 Bg5 Nbd7 cxd5 exd5 Nxd5", "Nxd5 Bxd8 Bb4+ Qd2 Kxd8"),
        Trap("Blackburne Shilling gambit", "White grabbed a pawn and a second one on f7; the queen on g2 and the knight on d4 turn it into a mating attack.",
            "e4 e5 Nf3 Nc6 Bc4 Nd4 Nxe5 Qg5 Nxf7", "Qxg2 Rf1 Qxe4+ Be2 Nf3#"),
        Trap("Budapest trap", "White's quiet a3 allowed Black's knight to take on e5 with a mate on d3.",
            "d4 Nf6 c4 e5 dxe5 Ng4 Bf4 Nc6 Nf3 Bb4+ Nbd2 Qe7 a3", "Ngxe5 axb4 Nd3#"),
        Trap("Lasker trap (Albin)", "Taking the bishop on b4 loses to the under-promotion: a knight with check wins the queen's rook.",
            "d4 d5 c4 e5 dxe5 d4 e3 Bb4+ Bd2 dxe3 Bxb4", "exf2+ Ke2 fxg1=N+ Rxg1 Bg4+"),
    )

    fun puzzles(): List<Puzzle> = all.mapIndexed { i, t -> t.toPuzzle(i) }
}
