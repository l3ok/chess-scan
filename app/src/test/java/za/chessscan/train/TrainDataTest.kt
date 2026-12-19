package za.chessscan.train

import org.junit.Assert.*
import org.junit.Test
import za.chessscan.chess.*
import java.io.File

class TrainDataTest {
    private val assets = File("src/main/assets/puzzles.tsv")

    @Test fun everyBundledPuzzleIsLegalAndOrdered() {
        val all = PuzzleThemes.parse(assets.readText())
        assertTrue("bundled puzzles: ${all.size}", all.size >= 500)
        assertEquals("ids are unique", all.size, all.map { it.id }.toSet().size)
        for (p in all) {
            val prep = p.prepare()
            assertNotNull("puzzle ${p.id} must be legal", prep)
            assertTrue(prep!!.line.size % 2 == 1)   // ends on the solver's move
        }
        for (t in PuzzleThemes.all.filter { it.key != PuzzleThemes.TRAP }) assertTrue("theme ${t.key} has puzzles", all.count { t.key in it.themes } >= 40)
    }

    @Test fun mateInOnePuzzlesEndInCheckmate() {
        for (p in PuzzleThemes.parse(assets.readText()).filter { "mateIn1" in it.themes }) {
            val prep = p.prepare()!!
            val end = prep.game.position.play(prep.line.last())
            assertEquals("puzzle ${p.id}", GameStatus.CHECKMATE, end.status())
        }
    }

    @Test fun parseSkipsBadLines() {
        val text = "a\tfen\te2e4 e7e5\t900\tpin\nbroken line\nb\tfen\te2e4\t900\tpin\nc\tfen\te2e4 e7e5\tx\tpin\n"
        assertEquals(listOf("a"), PuzzleThemes.parse(text).map { it.id })
    }

    @Test fun illegalPuzzleDataIsRejectedNotCrashed() {
        assertNull(Puzzle("x", Position.START_FEN, listOf("e2e5", "e7e5"), 1000, emptySet()).prepare())
        assertNull(Puzzle("x", "garbage", listOf("e2e4", "e7e5"), 1000, emptySet()).prepare())
    }

    @Test fun trapsAreLegalAndTheSolverMovesFirst() {
        val puzzles = Traps.puzzles()
        assertEquals(Traps.all.size, puzzles.size)
        for (p in puzzles) {
            val prep = p.prepare()!!
            assertEquals(1, prep.line.size % 2)
            assertTrue(p.title.isNotEmpty() && p.note.isNotEmpty())
        }
        val scholar = Traps.all.first { it.name.startsWith("Scholar") }.toPuzzle(0).prepare()!!
        assertTrue(scholar.solverWhite)
        assertEquals(GameStatus.CHECKMATE, scholar.game.position.play(scholar.line.single()).status())
        val legal = Traps.all.first { it.name.startsWith("Légal") }.toPuzzle(1).prepare()!!
        var p = legal.game.position
        for (m in legal.line) p = p.play(m)
        assertEquals(GameStatus.CHECKMATE, p.status())
    }

    @Test fun drillsAreValidPositions() {
        assertEquals(Drills.all.size, Drills.all.map { it.id }.toSet().size)
        for (d in Drills.all) {
            val g = d.startGame()
            assertTrue("drill ${d.id}: ${za.chessscan.chess.PositionValidator.validate(g.position)}", PositionValidator.validate(g.position).isEmpty())
            assertEquals("$d: the engine or the user must be able to move", GameStatus.ONGOING, g.status())
            assertTrue(d.note.isNotEmpty() && d.goalText.isNotEmpty())
        }
        assertTrue(Drills.group(Drills.ENDGAMES).size >= 8 && Drills.group(Drills.SPARRING).size >= 6)
    }

    @Test fun everyOpeningHasAnIdea() {
        for (o in Openings.all) assertTrue("idea for ${o.name}", !OpeningIdeas.of(o.name).isNullOrBlank())
        assertEquals("no ideas for unknown openings", Openings.all.size, OpeningIdeas.ideas.size)
        assertEquals("every idea is different", OpeningIdeas.ideas.size, OpeningIdeas.ideas.values.toSet().size)
    }

    @Test fun progressRoundTripsAndToleratesGarbage() {
        val p = TrainProgress(setOf("a", "b"), setOf("krk"), mapOf("Ruy Lopez|W" to OpeningCard(2, 123456789012L)))
        assertEquals(p, TrainProgress.decode(p.encode()))
        val junk = TrainProgress.decode("p\tx\nzzz\no\tname\tnotanumber\t5\no\tgood|B\t9\t7\n")
        assertEquals(setOf("x"), junk.puzzles)
        assertEquals(OpeningCard(Spaced.MAX_BOX, 7), junk.cards["good|B"])   // box clamped
        assertEquals(TrainProgress(), TrainProgress.decode(null))
    }

    @Test fun spacedRepetitionMovesUpOnPerfectAndDownOtherwise() {
        val day = Spaced.DAY_MS
        val first = Spaced.after(null, 0, 0, 1000)
        assertEquals(OpeningCard(1, 1000 + 3 * day), first)
        val up = Spaced.after(first, 0, 0, 2000)
        assertEquals(2, up.box); assertEquals(2000 + 7 * day, up.dueMs)
        assertEquals(1, Spaced.after(up, 1, 0, 0).box)         // a mistake or a hint drops one box
        assertEquals(1, Spaced.after(up, 0, 1, 0).box)
        assertEquals(0, Spaced.after(up, 5, 0, 0).box)         // a mess starts over
        assertEquals(0, Spaced.after(OpeningCard(0, 0), 2, 0, 0).box)   // never below the first box
        assertEquals(Spaced.MAX_BOX, Spaced.after(OpeningCard(Spaced.MAX_BOX, 0), 0, 0, 0).box)
        assertEquals(OpeningCard(3, 5), Spaced.studied(OpeningCard(3, 5), 100))   // studying doesn't undo practice
        assertEquals(OpeningCard(0, 100), Spaced.studied(null, 100))
    }
}
