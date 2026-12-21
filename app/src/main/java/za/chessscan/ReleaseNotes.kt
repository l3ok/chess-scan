package za.chessscan

data class ReleaseNote(val version: Int, val title: String, val items: List<String>)

/** Newest first. Add an entry here for every release that users should hear about; the version is the Android versionCode. */
object ReleaseNotes {
    val all: List<ReleaseNote> = listOf(
        ReleaseNote(8, "Version 8", listOf(
            "Theory lessons in Train: opening principles, early queen attacks, forks, pins, skewers, discovered attacks, back-rank mates, basic endgames and middlegame ideas, with moves for you to find.",
            "A Suggestions switch above the best-move list turns the engine's moves, arrows and score off whenever you like, not only when playing Stockfish.",
            "Screenshots of on-screen boards are now read far better, and the board is found for you.",
        )),
        ReleaseNote(7, "Version 7", listOf(
            "Playing Stockfish: a Suggestions switch next to Stop playing turns the engine's best-move list, arrows and evaluation bar off and on at any time.",
        )),
        ReleaseNote(6, "Version 6", listOf(
            "Online: gift your opponent an engine hint (up to three per game). They choose when to spend it on their own turn; their own engine then shows one move as an arrow.",
            "Analysis now has ◀ Back and ▶ buttons to step through the moves, and you can play both sides yourself.",
            "Edit board: tap a piece, then another square, to move it.",
        )),
        ReleaseNote(5, "Version 5", listOf(
            "New Train menu. Tactics puzzles (mate in 1-3, forks, pins, skewers, back-rank mates, discovered attacks, hanging pieces), easiest first, with your progress remembered.",
            "Opening traps: punish famous tricks such as Légal's mate, the Fried Liver and the Elephant trap.",
            "Endgame drills against Stockfish (queen, rook, two bishops, bishop and knight, king and pawn, Lucena, Philidor) and sparring from tricky middlegames.",
            "Find the best move on any position, and Review this game to replay your biggest mistakes.",
            "Opening quizzes (name it, what is the idea) and spaced repetition: lines you learned come back as due in Learn.",
        )),
        ReleaseNote(4, "Version 4", listOf(
            "Play other people online: tap Online, then create a game and share the invite code, join a friend's code, or find an opponent with quick match.",
            "Choose a clock (3+2, 5, 10 or 15+10 minutes) or play without one. Resign, offer and accept draws, and reconnect if your signal drops.",
            "Engine help is switched off during online games so play is fair. After the game, tap Close and analyse to review it with Stockfish.",
            "Online play talks to a game server (chess.annandale.me). It only sees the moves of the game; no accounts, names or personal details.",
        )),
        ReleaseNote(3, "Version 3", listOf(
            "In-app updates: the app checks GitHub for a newer release when it opens and offers to download and install it. Settings has Check now, an on/off switch and an optional token for a private repository.",
            "This adds two permissions: internet (only to reach GitHub for updates) and installing apps (to hand the update to Android).",
        )),
        ReleaseNote(2, "Version 2", listOf(
            "Learn an opening: study a line move by move, practise it from memory with hints, or test yourself with none.",
            "Colour themes: choose light, dark or follow the phone, and a board palette (green, blue, wood, purple, grey) in Settings.",
            "This What's new page appears the first time you open an updated version. Settings has a button to see it again.",
        )),
        ReleaseNote(1, "Version 1", listOf(
            "Photograph a chess board and let the app read the position.",
            "Stockfish suggests the best five moves with an overall score.",
            "Change whose move it is, start a new game, pick a side and an opening, or play against Stockfish.",
        )),
    )

    /** Notes for versions after [seen] up to [current]; a first install ([seen] == 0) only gets the latest. */
    fun since(seen: Int, current: Int): List<ReleaseNote> {
        val upTo = all.filter { it.version <= current }
        return if (seen <= 0) upTo.take(1) else upTo.filter { it.version > seen }
    }
}
