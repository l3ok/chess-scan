package za.chessscan.chess

/** [forWhite]: true when White chooses this opening (first move or system), false when it is Black's choice of defence. */
data class Opening(val name: String, val eco: String, val moves: String, val forWhite: Boolean) {
    /** The position reached after [moves]; throws if the line is not legal (guarded by tests). */
    fun toGame(): Game {
        var g = Game.new()
        for (token in moves.split(' ')) {
            if (token.isBlank()) continue
            g = g.playSan(token) ?: throw IllegalStateException("Opening '$name': illegal move $token")
        }
        return g
    }
}

object Openings {
    val NONE = Opening("Standard start", "", "", true)

    val all: List<Opening> = listOf(
        // ---- White's choices
        Opening("Italian Game", "C50", "e4 e5 Nf3 Nc6 Bc4", true),
        Opening("Giuoco Piano", "C54", "e4 e5 Nf3 Nc6 Bc4 Bc5 c3 Nf6 d3", true),
        Opening("Evans Gambit", "C51", "e4 e5 Nf3 Nc6 Bc4 Bc5 b4", true),
        Opening("Ruy Lopez", "C60", "e4 e5 Nf3 Nc6 Bb5", true),
        Opening("Ruy Lopez, Closed", "C84", "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7 Re1 b5 Bb3 d6 c3 O-O", true),
        Opening("Scotch Game", "C45", "e4 e5 Nf3 Nc6 d4 exd4 Nxd4", true),
        Opening("Four Knights Game", "C47", "e4 e5 Nf3 Nc6 Nc3 Nf6", true),
        Opening("Vienna Game", "C25", "e4 e5 Nc3", true),
        Opening("King's Gambit", "C30", "e4 e5 f4", true),
        Opening("Sicilian: Alapin", "B22", "e4 c5 c3", true),
        Opening("French: Advance", "C02", "e4 e6 d4 d5 e5", true),
        Opening("Caro-Kann: Advance", "B12", "e4 c6 d4 d5 e5", true),
        Opening("Queen's Gambit", "D06", "d4 d5 c4", true),
        Opening("London System", "D02", "d4 d5 Nf3 Nf6 Bf4 e6 e3 Bd6", true),
        Opening("Colle System", "D05", "d4 d5 Nf3 Nf6 e3 e6 Bd3 c5 c3", true),
        Opening("Trompowsky Attack", "A45", "d4 Nf6 Bg5", true),
        Opening("Catalan Opening", "E01", "d4 Nf6 c4 e6 g3 d5 Bg2", true),
        Opening("English Opening", "A10", "c4", true),
        Opening("English: Symmetrical", "A30", "c4 c5 Nf3 Nf6 Nc3 Nc6", true),
        Opening("Réti Opening", "A09", "Nf3 d5 c4", true),
        Opening("King's Indian Attack", "A07", "Nf3 d5 g3 Nf6 Bg2 e6 O-O Be7 d3", true),
        Opening("Bird's Opening", "A02", "f4", true),
        // ---- Black's choices
        Opening("Sicilian Defence", "B20", "e4 c5", false),
        Opening("Sicilian: Najdorf", "B90", "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6", false),
        Opening("Sicilian: Dragon", "B70", "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 g6", false),
        Opening("Sicilian: Scheveningen", "B80", "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 e6", false),
        Opening("Sicilian: Sveshnikov", "B33", "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 Nf6 Nc3 e5", false),
        Opening("Sicilian: Taimanov", "B44", "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nc6", false),
        Opening("French Defence", "C00", "e4 e6 d4 d5", false),
        Opening("French: Winawer", "C15", "e4 e6 d4 d5 Nc3 Bb4", false),
        Opening("Caro-Kann Defence", "B10", "e4 c6 d4 d5", false),
        Opening("Scandinavian Defence", "B01", "e4 d5 exd5 Qxd5 Nc3 Qa5", false),
        Opening("Pirc Defence", "B07", "e4 d6 d4 Nf6 Nc3 g6", false),
        Opening("Alekhine's Defence", "B02", "e4 Nf6 e5 Nd5 d4 d6", false),
        Opening("Petrov's Defence", "C42", "e4 e5 Nf3 Nf6", false),
        Opening("Philidor Defence", "C41", "e4 e5 Nf3 d6", false),
        Opening("Two Knights Defence", "C55", "e4 e5 Nf3 Nc6 Bc4 Nf6", false),
        Opening("Queen's Gambit Declined", "D37", "d4 d5 c4 e6 Nc3 Nf6 Bg5 Be7", false),
        Opening("Queen's Gambit Accepted", "D20", "d4 d5 c4 dxc4", false),
        Opening("Slav Defence", "D11", "d4 d5 c4 c6 Nf3 Nf6 Nc3", false),
        Opening("King's Indian Defence", "E60", "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6", false),
        Opening("Grünfeld Defence", "D80", "d4 Nf6 c4 g6 Nc3 d5", false),
        Opening("Nimzo-Indian Defence", "E20", "d4 Nf6 c4 e6 Nc3 Bb4", false),
        Opening("Queen's Indian Defence", "E12", "d4 Nf6 c4 e6 Nf3 b6", false),
        Opening("Modern Benoni", "A60", "d4 Nf6 c4 c5 d5 e6 Nc3 exd5 cxd5 d6", false),
        Opening("Benko Gambit", "A57", "d4 Nf6 c4 c5 d5 b5", false),
        Opening("Budapest Gambit", "A52", "d4 Nf6 c4 e5 dxe5 Ng4", false),
        Opening("Dutch Defence", "A80", "d4 f5", false),
    )

    fun forSide(userIsWhite: Boolean): List<Opening> = all.filter { it.forWhite == userIsWhite }
}
