package za.chessscan.train

import za.chessscan.chess.*

/** WIN: checkmate the engine. HOLD: do not lose — a draw, or still alive when the move limit is reached. */
enum class DrillGoal { WIN, HOLD }

/**
 * A practice position played against Stockfish. [fen] or [san] (moves from the start) gives the position; [elo] null means the
 * opponent strength from Settings (sparring), otherwise a fixed Elo (3190 = full strength).
 */
class Drill(
    val id: String,
    val group: String,
    val title: String,
    val goal: DrillGoal,
    val userWhite: Boolean,
    /** Moves of the user's side allowed (WIN: to deliver mate; HOLD: to survive). 0 = no limit. */
    val moveLimit: Int,
    val note: String,
    val fen: String? = null,
    val san: String? = null,
    val elo: Int? = 3190,
) {
    fun startGame(): Game {
        if (fen != null) return Game.from(Position.fromFen(fen))
        var g = Game.new()
        for (t in san.orEmpty().split(' ').filter { it.isNotBlank() }) g = g.playSan(t) ?: throw IllegalStateException("Drill '$title': illegal move $t")
        return g
    }

    val goalText: String
        get() = when (goal) {
            DrillGoal.WIN -> "Checkmate Stockfish" + if (moveLimit > 0) " within $moveLimit moves." else "."
            DrillGoal.HOLD -> "Don't lose: " + if (moveLimit > 0) "draw, or survive $moveLimit moves." else "get a draw."
        }
}

object Drills {
    const val ENDGAMES = "Endgames"
    const val SPARRING = "Sparring"
    const val FULL_STRENGTH = 3190

    val all: List<Drill> = listOf(
        Drill("kqk", ENDGAMES, "King and queen vs king", DrillGoal.WIN, true, 25,
            "Use the queen to shrink the king's box, bring your king up, and avoid stalemate.", fen = "8/8/8/8/5k2/8/8/Q3K3 w - - 0 1"),
        Drill("krk", ENDGAMES, "King and rook vs king", DrillGoal.WIN, true, 40,
            "Cut the king off with the rook, then use the opposition to drive it to the edge and mate.", fen = "8/8/8/8/8/4k3/8/R3K3 w - - 0 1"),
        Drill("kbbk", ENDGAMES, "Two bishops vs king", DrillGoal.WIN, true, 60,
            "The bishops side by side form a wall; march the king in behind them.", fen = "8/8/8/4k3/8/8/8/2B1KB2 w - - 0 1"),
        Drill("kbnk", ENDGAMES, "Bishop and knight vs king", DrillGoal.WIN, true, 50,
            "The hardest basic mate: drive the king to a corner the bishop controls.", fen = "8/8/8/4k3/8/8/8/2B1K1N1 w - - 0 1"),
        Drill("kpk-key", ENDGAMES, "King and pawn: key squares", DrillGoal.WIN, true, 40,
            "Get your king in front of the pawn, promote, then mate.", fen = "4k3/8/4K3/4P3/8/8/8/8 w - - 0 1"),
        Drill("kpk-lead", ENDGAMES, "King and pawn: escort it home", DrillGoal.WIN, true, 40,
            "The king leads and the pawn follows; use the opposition when the kings meet.", fen = "8/8/8/8/4K3/4P3/8/4k3 w - - 0 1"),
        Drill("lucena", ENDGAMES, "Rook ending: Lucena position", DrillGoal.WIN, true, 30,
            "Build a bridge with the rook on the fourth rank to shield your king from checks.", fen = "1K1k4/1P6/8/8/8/8/r7/2R5 w - - 0 1"),
        Drill("philidor", ENDGAMES, "Rook ending: Philidor defence", DrillGoal.HOLD, false, 30,
            "Keep the rook on the third rank until the pawn advances, then check from behind.", fen = "4k3/8/r7/4PK2/8/8/8/1R6 b - - 0 1"),
        Drill("kpk-hold", ENDGAMES, "King and pawn: hold the draw", DrillGoal.HOLD, false, 20,
            "Stay in front of the pawn and take the opposition when you can.", fen = "8/8/8/8/4k3/8/4P3/4K3 b - - 0 1"),

        Drill("sp-london", SPARRING, "London System: equal middlegame", DrillGoal.WIN, true, 0,
            "A balanced position. Outplay the engine at the strength you set in Settings.", san = "d4 d5 Nf3 Nf6 Bf4 e6 e3 c5 c3 Nc6 Nbd2 Bd6", elo = null),
        Drill("sp-najdorf", SPARRING, "Najdorf, Poisoned Pawn: sharp and level", DrillGoal.WIN, true, 0,
            "White has sacrificed the b-pawn for activity. Make the initiative count.", san = "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6 Bg5 e6 f4 Qb6 Qd2 Qxb2", elo = null),
        Drill("sp-caro", SPARRING, "Caro-Kann: equal, Black to outplay", DrillGoal.WIN, false, 0,
            "White is a touch better but it is a long game. Win it.", san = "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Bf5 Ng3 Bg6 h4 h6 Nf3 Nd7", elo = null),
        Drill("sp-albin", SPARRING, "Albin Countergambit: stay afloat", DrillGoal.HOLD, false, 25,
            "Black is a pawn down for activity. Survive 25 moves without losing.", san = "d4 d5 c4 e5 dxe5 d4 Nf3 Nc6", elo = null),
        Drill("sp-liver", SPARRING, "Fried Liver: defend the king", DrillGoal.HOLD, false, 25,
            "White sacrificed a knight; Black's king is exposed. Survive 25 moves.", san = "e4 e5 Nf3 Nc6 Bc4 Nf6 Ng5 d5 exd5 Nxd5 Nxf7 Kxf7 Qf3+ Ke6 Nc3 Nb4", elo = null),
        Drill("sp-kga", SPARRING, "King's Gambit: keep the position together", DrillGoal.HOLD, true, 25,
            "White is a pawn down for open lines. Survive 25 moves.", san = "e4 e5 f4 exf4 Nf3 g5 h4 g4 Ne5", elo = null),
        Drill("sp-danish", SPARRING, "Danish Gambit: make the pawns count", DrillGoal.HOLD, true, 25,
            "White is two pawns down for development. Survive 25 moves.", san = "e4 e5 d4 exd4 c3 dxc3 Bc4 cxb2 Bxb2", elo = null),
    )

    fun group(g: String) = all.filter { it.group == g }
    fun byId(id: String) = all.firstOrNull { it.id == id }
}
