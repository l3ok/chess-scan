package za.chessscan.chess

import org.junit.Assert.*
import org.junit.Test

class GameTest {
    @Test fun everyOpeningLineIsLegalAndNamesAreUnique() {
        for (o in Openings.all) {
            val g = o.toGame()
            assertTrue("${o.name} should have moves", g.moves.isNotEmpty())
            assertTrue(PositionValidator.isValid(g.position))
        }
        assertEquals(Openings.all.size, Openings.all.map { it.name }.toSet().size)
        assertTrue(Openings.forSide(true).isNotEmpty() && Openings.forSide(false).isNotEmpty())
    }

    @Test fun openingEndsWithTheRightSideToMove() {
        assertFalse(Openings.all.first { it.name == "Italian Game" }.toGame().position.whiteToMove)  // e4 e5 Nf3 Nc6 Bc4 -> Black
        assertTrue(Openings.all.first { it.name == "Sicilian Defence" }.toGame().position.whiteToMove)
        assertEquals(Position.START_FEN, Openings.NONE.toGame().position.toFen())
    }

    @Test fun moveTextAndUndo() {
        val g = Game.new().playSan("e4")!!.playSan("c5")!!.playSan("Nf3")!!
        assertEquals("1. e4 c5 2. Nf3", g.moveText())
        assertEquals("1. e4 c5", g.undo().moveText())
        assertEquals(Position.START_FEN, g.undo(10).position.toFen())
        val fromBlack = Game.from(Position.fromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")).playSan("e5")!!.playSan("Nf3")!!
        assertEquals("1... e5 2. Nf3", fromBlack.moveText())
    }

    @Test fun illegalSanRejected() { assertNull(Game.new().playSan("e5")) }

    @Test fun threefoldRepetition() {
        var g = Game.new()
        for (s in listOf("Nf3", "Nf6", "Ng1", "Ng8", "Nf3", "Nf6", "Ng1", "Ng8")) g = g.playSan(s)!!
        assertTrue(g.isThreefoldRepetition())
        assertFalse(g.undo(4).isThreefoldRepetition())
    }
}
