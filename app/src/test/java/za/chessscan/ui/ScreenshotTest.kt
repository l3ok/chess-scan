package za.chessscan.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.robolectric.RobolectricTestRunner
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import za.chessscan.*
import za.chessscan.chess.*
import za.chessscan.engine.Analysis
import za.chessscan.engine.Eval
import za.chessscan.engine.PvLine
import za.chessscan.train.*
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1100dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, content: @Composable () -> Unit) {
        val dir = System.getenv("SHOT_DIR") ?: return
        File(dir).mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent(content)
        rule.mainClock.advanceTimeBy(1500)
        val w = 822; val h = 2200
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun analysisFor(game: Game, lines: List<Triple<String, Int, Int?>>): Analysis =
        Analysis(1, game.position.toFen(), game.position.whiteToMove, 24,
            lines.mapIndexed { i, (uci, cp, mate) -> PvLine(i + 1, 24, Eval(cp, mate), listOf(uci) + pv(game.position, uci)) }, nps = 1_200_000)

    /** A plausible continuation: just let the first legal replies follow so the SAN text has something to show. */
    private fun pv(pos: Position, first: String): List<String> {
        val out = ArrayList<String>(); var p = pos
        val m = p.parseUci(first) ?: return out
        p = p.play(m)
        repeat(5) { p.legalMoves().firstOrNull()?.let { out.add(it.uci); p = p.play(it) } }
        return out
    }

    private val controller = AppController(engineFactory = { null })

    @Test fun mainScreenWithTopFive() {
        val g = Openings.all.first { it.name == "Italian Game" }.toGame()
        val a = analysisFor(g, listOf(Triple("g8f6", -25, null), Triple("f8c5", -18, null), Triple("d7d6", -40, null), Triple("c6d4", -60, null), Triple("h7h6", -75, null)))
        val state = UiState(game = g, analysis = a, engineStatus = EngineStatus.READY, thinking = true)
        shot("main-top5") { ChessTheme { MainScreen(state, controller, onScan = {}) } }
    }

    @Test fun learnScreen() {
        val o = Openings.all.first { it.name == "Sicilian: Najdorf" }
        val line = o.toGame().moves.map { it.move }
        val l = LearnState(o, line, false, LearnMode.PRACTICE, index = 4, mistakes = 2, hints = 1, hint = line[5], feedback = "That is not the book move — try again. The arrow shows the move.")
        var g = Game.new(); for (m in line.take(4)) g = g.play(m)
        shot("learn") { ChessTheme { MainScreen(UiState(game = g, flipped = true, learn = l, engineStatus = EngineStatus.READY), controller, onScan = {}) } }
    }

    @Test fun darkWood() {
        val g = Openings.all.first { it.name == "Italian Game" }.toGame()
        val a = analysisFor(g, listOf(Triple("g8f6", -25, null), Triple("f8c5", -18, null), Triple("d7d6", -40, null)))
        shot("dark-wood") { ChessTheme(ThemeMode.DARK, Palette.WOOD) { MainScreen(UiState(game = g, analysis = a, engineStatus = EngineStatus.READY), controller, onScan = {}) } }
    }

    @Test fun onlineWaiting() {
        val o = OnlineUi(OnlinePhase.WAITING, code = "K7P2QX", youWhite = true, link = "https://chess.annandale.me/j/K7P2QX")
        shot("online-waiting") { ChessTheme { MainScreen(UiState(online = o), controller, onScan = {}) } }
    }

    @Test fun onlinePlaying() {
        val line = Openings.all.first { it.name == "Italian Game" }.toGame()
        val o = OnlineUi(OnlinePhase.PLAYING, code = "K7P2QX", youWhite = false, clockKey = "5+0", clock = za.chessscan.online.ClockSpec(300000, 0),
            remainingWhiteMs = 241_000, remainingBlackMs = 187_000, receivedAtMs = 0, connected = true, opponentConnected = true, drawOfferedByYou = false)
        shot("online-playing") { ChessTheme { MainScreen(UiState(game = line, flipped = true, online = o), controller, onScan = {}) } }
    }

    @Test fun learnDialog() {
        shot("learn-dialog") { ChessTheme { LearnDialog(onDismiss = {}) { _, _, _ -> } } }
    }

    private val trainController = AppController(engineFactory = { null }, puzzleSource = { PuzzleThemes.parse(File("src/main/assets/puzzles.tsv").readText()) })

    @Test fun puzzleScreen() {
        val p = PuzzleThemes.parse(File("src/main/assets/puzzles.tsv").readText()).first { "fork" in it.themes }
        val prep = p.prepare()!!
        val run = PuzzleRun(p, "fork", prep.line, sessionSolved = 2, sessionTried = 3)
        shot("train-puzzle") { ChessTheme { MainScreen(UiState(game = prep.game, flipped = !prep.solverWhite, train = run), trainController, onScan = {}) } }
    }

    @Test fun drillScreen() {
        val d = Drills.byId("krk")!!
        val run = DrillRun(d, 0, hint = Move(squareFromName("a1"), squareFromName("a7")))
        shot("train-drill") { ChessTheme { MainScreen(UiState(game = d.startGame(), train = run, vsEngine = VsEngine(true, 3190)), trainController, onScan = {}) } }
    }

    @Test fun quizScreen() {
        val g = Openings.all.first { it.name == "Italian Game" }.toGame()
        val q = QuizRun("Review your game", listOf(QuizItem(g.position.toFen(), "Move 3... Black to move. In the game a6 was played, which gave away about 4.3 pawns. Find a better move.", "a6", 430),
            QuizItem(g.position.toFen(), "x")), 0, QuizPhase.ASKING, feedback = "Not the engine's choice — try again.")
        shot("train-quiz") { ChessTheme { MainScreen(UiState(game = g, flipped = true, train = q), trainController, onScan = {}) } }
    }

    @Test fun cardScreen() {
        val o = Openings.all.first { it.name == "Sicilian: Najdorf" }
        val choices = listOf("Sicilian: Dragon", "Sicilian: Najdorf", "Sicilian: Taimanov", "French Defence")
        val run = CardRun(CardKind.NAME, listOf(CardQuestion(o, "Which opening is this?  ${o.moves}", choices, 1)), 0, 3, chosen = 0)
        shot("train-card") { ChessTheme { MainScreen(UiState(game = o.toGame(), flipped = true, train = run), trainController, onScan = {}) } }
    }

    @Test fun lessonScreen() {
        val l = za.chessscan.train.Lessons.all.first { it.id == "ta-safety" }
        val run = za.chessscan.train.LessonRun(l, 0, answered = true)
        shot("train-lesson") { ChessTheme { MainScreen(UiState(game = l.steps[0].game(), train = run), trainController, onScan = {}) } }
    }

    @Test fun suggestionsOff() {
        val state = UiState(settings = Settings(showHints = false), engineStatus = EngineStatus.READY)
        shot("suggestions-off") { ChessTheme { MainScreen(state, controller, onScan = {}) } }
    }

    @Test fun trainDialog() {
        shot("train-dialog") { ChessTheme { androidx.compose.material3.Surface { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.statusBarsPadding().padding(16.dp)) { TrainMenu(trainController.trainer, canQuiz = true, canReview = false, dueCount = 2, onOpenLearn = {}, onStart = {}) } } } }
    }

    @Test fun learnDialogWithDueLines() {
        val due = listOf(DueOpening(Openings.all.first { it.name == "Ruy Lopez" }, true), DueOpening(Openings.all.first { it.name == "Sicilian: Najdorf" }, false))
        shot("learn-due") { ChessTheme { LearnDialog(onDismiss = {}, due = due) { _, _, _ -> } } }
    }

    @Test fun mainScreenFlippedMate() {
        val g = Game.from(Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"))
        val a = analysisFor(g, listOf(Triple("a1a8", 0, 1)))
        val state = UiState(game = g, analysis = a, flipped = true, engineStatus = EngineStatus.READY, selected = squareFromName("a1"), targets = setOf(squareFromName("a8"), squareFromName("a2")))
        shot("main-mate-flipped") { ChessTheme { MainScreen(state, controller, onScan = {}) } }
    }

    @Test fun invalidAndMissingEngine() {
        val g = Game.from(Position.fromFen("4k3/8/8/8/8/8/8/R3K3 w - - 0 1").let { it.with(board = it.board.also { b -> b[squareFromName("e5")] = makePiece(ROOK, true) }) })
        val state = UiState(game = g, engineStatus = EngineStatus.MISSING, problems = PositionValidator.validate(g.position))
        shot("main-problems") { ChessTheme { MainScreen(state, controller, onScan = {}) } }
    }

    @Test fun editorScreen() {
        val p = Position.start
        val e = EditorState(p.board.toList(), true, p.castling, -1, tool = makePiece(QUEEN, true), fromPhoto = true, suspect = setOf(squareFromName("d4"), squareFromName("g7")))
        shot("editor") { ChessTheme { EditorScreen(e, controller) } }
    }

    private fun fakePhoto(): za.chessscan.vision.ScanSession {
        val w = 800; val h = 600
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val paint = android.graphics.Paint()
        paint.color = 0xFFD8D2C4.toInt(); cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val s = 60f; val x0 = 160f; val y0 = 60f
        for (r in 0 until 8) for (c in 0 until 8) {
            paint.color = if ((r + c) % 2 == 0) 0xFFEEEED2.toInt() else 0xFF769656.toInt()
            cv.drawRect(x0 + c * s + r * 3, y0 + r * s, x0 + (c + 1) * s + r * 3, y0 + (r + 1) * s, paint)
        }
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        val sess = za.chessscan.vision.ScanSession(bmp, za.chessscan.vision.ArrayPixels(w, h, px))
        sess.corners = listOf(za.chessscan.vision.Pt(x0.toDouble() + 6, y0.toDouble()), za.chessscan.vision.Pt(x0 + 8.0 * s + 6, y0.toDouble()),
            za.chessscan.vision.Pt(x0 + 8.0 * s + 24, y0 + 8.0 * s), za.chessscan.vision.Pt(x0.toDouble() + 24, y0 + 8.0 * s))
        return sess
    }

    @Test fun scanChooser() {
        val coord = za.chessscan.vision.ScanCoordinator(rule.activity)
        shot("scan-chooser") { ChessTheme { ScanScreen(controller, coord) } }
    }

    @Test fun scanAdjust() {
        val coord = za.chessscan.vision.ScanCoordinator(rule.activity)
        coord.adopt(fakePhoto())
        shot("scan-adjust") { ChessTheme { ScanScreen(controller, coord) } }
    }
}
