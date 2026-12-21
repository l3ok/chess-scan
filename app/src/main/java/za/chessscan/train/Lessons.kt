package za.chessscan.train

import za.chessscan.chess.Game
import za.chessscan.chess.Position

/** One screen of a lesson. With [moves] (UCI) the user must find one of them on the board before going on. */
class LessonStep(val fen: String, val text: String, val moves: List<String> = emptyList(), val praise: String = "") {
    fun game(): Game = Game.from(Position.fromFen(fen))
}

/** [puzzles] (a puzzle theme) or [drill] (a drill id) is where to practise the idea afterwards. */
class Lesson(
    val id: String,
    val group: String,
    val title: String,
    val blurb: String,
    val steps: List<LessonStep>,
    val puzzles: String? = null,
    val drill: String? = null,
)

object Lessons {
    private const val OPENING = "Opening"
    private const val TACTICS = "Tactics"
    private const val ENDGAME = "Endgames"
    private const val MIDDLE = "Middlegame"

    val all: List<Lesson> = listOf(
        Lesson("op-principles", OPENING, "Opening principles", "Centre, pieces out, king safe", listOf(
            LessonStep("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                "Start by taking space in the centre with a pawn. It also opens lines for your pieces.",
                listOf("e2e4", "d2d4"), "the centre is yours."),
            LessonStep("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2",
                "Now bring out a knight. Knights usually come out before bishops, and towards the centre.",
                listOf("g1f3", "b1c3"), "developed, and aiming at the centre."),
            LessonStep("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3",
                "Develop a bishop to an active square.", listOf("f1b5", "f1c4"), "another piece in play."),
            LessonStep("r1bqk1nr/pppp1ppp/2n5/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4",
                "Your kingside is clear. Castle: the king gets safe and the rook comes towards the centre.",
                listOf("e1g1"), "safe. Next come the other knight, bishop and rooks."),
        )),
        Lesson("op-queen", OPENING, "Early queen attacks", "Stop the four-move mate", listOf(
            LessonStep("r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3",
                "White's queen and bishop both aim at f7 and threaten mate. Block the queen with a pawn that also chases it.",
                listOf("g7g6"), "no mate, and the queen has to move."),
            LessonStep("r1bqkbnr/pppp1p1p/2n3p1/4p3/2B1P3/5Q2/PPPP1PPP/RNB1K1NR b KQkq - 1 4",
                "The queen has retreated and threatens f7 again. Develop a piece that stands in the way.",
                listOf("g8f6"), "you are developing while White moves the queen again. That is why early queen trips rarely pay."),
        )),
        Lesson("ta-fork", TACTICS, "The fork", "One piece, two targets", listOf(
            LessonStep("r3k3/8/8/3N4/8/8/5PPP/4K3 w - - 0 1",
                "A fork attacks two things at once; only one can be saved. Knights are the best forkers. Attack the king and the rook.",
                listOf("d5c7"), "check, and the rook falls next."),
        ), puzzles = "fork"),
        Lesson("ta-pin", TACTICS, "The pin", "Freeze a piece in place", listOf(
            LessonStep("4k3/8/2q5/8/P7/8/5PPP/4KB2 w - - 0 1",
                "A pinned piece cannot move without exposing something behind it. Pin the queen to the king.",
                listOf("f1b5"), "the queen is pinned and can only take the bishop, which your pawn defends."),
        ), puzzles = "pin"),
        Lesson("ta-skewer", TACTICS, "The skewer", "A pin the other way round", listOf(
            LessonStep("8/8/8/4k2q/8/8/8/R3K3 w - - 0 1",
                "A skewer attacks the more valuable piece first; when it moves, you take what was behind it. Check the king.",
                listOf("a1a5"), "the king must step aside and the queen is yours."),
        ), puzzles = "skewer"),
        Lesson("ta-discovered", TACTICS, "Discovered attack", "Move one piece, unleash another", listOf(
            LessonStep("4k3/8/8/1q6/4B3/8/8/4R1K1 w - - 0 1",
                "When your bishop steps off the e-file, the rook gives check. Use that free move so the bishop also attacks the queen.",
                listOf("e4d3", "e4c6"), "Black must answer the check, and the queen is in trouble."),
        ), puzzles = "discoveredAttack"),
        Lesson("ta-backrank", TACTICS, "Back-rank mate", "A king shut in by its own pawns", listOf(
            LessonStep("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1",
                "Black's king has no way off the last rank. Finish the game.", listOf("d1d8"),
                "mate. Give your own king an escape square (h3 or g3) before this happens to you."),
        ), puzzles = "backRankMate"),
        Lesson("ta-safety", TACTICS, "Check before you move", "Hanging pieces and threats", listOf(
            LessonStep("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3",
                "Before every move ask: what did their last move attack or threaten? Which checks, captures and threats are there for both sides? Is the piece I move safe on its new square, and what does it stop defending?"),
            LessonStep("rnb1kbnr/pppp1ppp/8/4p1q1/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 0 3",
                "Black has just made a careless move. Look at every capture you have.",
                listOf("f3g5"), "a free queen. Always check whether a piece is defended."),
        ), puzzles = "hangingPiece"),
        Lesson("en-queen", ENDGAME, "Mate with the queen", "The king must help", listOf(
            LessonStep("7k/8/5K2/8/8/8/6Q1/8 w - - 0 1",
                "Use the queen to shut the king in at the edge, bring your own king up, then mate. Avoid stalemate: the enemy king needs a move until you give check. Mate in one.",
                listOf("g2g7"), "mate. The king protects the queen."),
        ), drill = "kqk"),
        Lesson("en-rook", ENDGAME, "Mate with the rook", "Kings face to face, then check", listOf(
            LessonStep("4k3/8/4K3/8/8/8/8/7R w - - 0 1",
                "The rook cuts the king off, your king takes away squares. When the kings face each other, a rook check on the edge is mate.",
                listOf("h1h8"), "mate."),
        ), drill = "krk"),
        Lesson("en-opposition", ENDGAME, "The opposition", "King and pawn against king", listOf(
            LessonStep("4k3/8/8/4K3/8/8/4P3/8 w - - 0 1",
                "Put your king in front of your pawn. Kings facing each other with one square between have the opposition: whoever does not have to move holds it. Take it.",
                listOf("e5e6"), "Black must give way, and your pawn gets through."),
        ), drill = "kpk-key"),
        Lesson("en-square", ENDGAME, "The square of the pawn", "Can the king catch it?", listOf(
            LessonStep("8/8/8/5k2/P7/8/8/7K b - - 0 1",
                "Picture a square from the pawn to its queening rank (a4 to e8). If the king can step inside it, it catches the pawn. Step in.",
                listOf("f5e5", "f5e6", "f5e4"), "inside the square: the pawn will be caught."),
        )),
        Lesson("mi-files", MIDDLE, "Rooks on open files", "Give your rooks a road", listOf(
            LessonStep("r5k1/pp3ppp/8/8/8/8/PP3PPP/R5K1 w - - 0 1",
                "A file with no pawns is open. A rook there can get into the enemy camp. Take the open file that is safe to take.",
                listOf("a1c1", "a1d1", "a1e1"), "your rook controls a file and can head for the seventh rank."),
        )),
        Lesson("mi-worst", MIDDLE, "Improve your worst piece", "What to do when nothing is forced", listOf(
            LessonStep("r1bq1rk1/pppp1ppp/2n2n2/2b1p3/2B1P3/2PP1N2/PP3PPP/RNBQ1RK1 w - - 0 7",
                "No checks or captures that help? Find your piece that does the least and give it a better square. Here the knight on b1 is still at home."),
            LessonStep("r1bq1rk1/pppp1ppp/2n2n2/2b1p3/2B1P3/2PP1N2/PP3PPP/RNBQ1RK1 w - - 0 7",
                "Bring that knight out. From d2 it can travel on to f1 and g3.", listOf("b1d2"), "every piece now has a job."),
        )),
        Lesson("mi-trade", MIDDLE, "Trade when ahead", "Swap pieces, keep pawns", listOf(
            LessonStep("3r2k1/3q1ppp/8/8/8/2N5/3Q1PPP/3R2K1 w - - 0 1",
                "You are a knight up. Every pair of pieces traded makes the extra one count for more and removes chances to trick you. Offer the biggest trade.",
                listOf("d2d7"), "queens come off and the extra knight will decide it. Trade pieces, not pawns."),
        )),
    )
}
