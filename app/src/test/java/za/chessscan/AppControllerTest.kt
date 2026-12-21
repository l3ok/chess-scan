package za.chessscan

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import za.chessscan.chess.*
import za.chessscan.engine.FakeTransport
import za.chessscan.engine.UciEngine
import za.chessscan.update.*
import java.io.File

class AppControllerTest {
    private lateinit var t: FakeTransport
    private lateinit var c: AppController

    private fun sq(n: String) = squareFromName(n)
    private fun go(c: AppController) = c.state.value
    private fun searches() = t.sentLines().filter { it.startsWith("position fen") }

    @Before fun setUp() {
        t = FakeTransport()
        c = AppController(engineFactory = { UciEngine(t, minEmitIntervalMs = 0) })
        c.start()
        t.emit("id name Stockfish 19"); t.emit("option name UCI_Elo type spin default 1320 min 1320 max 3190")
        t.emit("uciok"); t.emit("readyok")
    }

    @Test fun startupAnalysesStartPositionAndShowsLines() {
        assertEquals(EngineStatus.READY, go(c).engineStatus)
        assertEquals(listOf("position fen ${Position.START_FEN}"), searches())
        assertTrue("setoption name MultiPV value 5" in t.sentLines())
        t.emit("info depth 14 multipv 1 score cp 25 nodes 1 nps 900 pv e2e4 e7e5")
        t.emit("info depth 14 multipv 2 score cp 20 pv d2d4 d7d5")
        val a = go(c).analysis!!
        assertEquals(2, a.lines.size); assertEquals(25, a.lines[0].eval.cp)
        assertTrue(go(c).thinking)
        t.emit("bestmove e2e4")
        assertFalse(go(c).thinking); assertTrue(go(c).analysis!!.finished)
    }

    @Test fun tappingAMoveUpdatesBoardAndReanalyses() {
        c.onSquareTap(sq("e2"))
        assertEquals(setOf(sq("e3"), sq("e4")), go(c).targets)
        c.onSquareTap(sq("e4"))
        assertEquals("e4", go(c).game.moves.single().san)
        assertFalse(go(c).position.whiteToMove)
        t.emit("bestmove e2e4")   // finishes the stopped first search
        assertTrue(searches().last().contains(" b KQkq"))
        assertNull(go(c).analysis)   // cleared until the new search reports
    }

    @Test fun cannotSelectOpponentPiecesOrEmptySquares() {
        c.onSquareTap(sq("e7")); assertNull(go(c).selected)
        c.onSquareTap(sq("e4")); assertNull(go(c).selected)
        c.onSquareTap(sq("g1")); assertEquals(sq("g1"), go(c).selected)
        c.onSquareTap(sq("a5")); assertNull(go(c).selected)   // tap on a non-target clears selection
    }

    @Test fun changingSideToMoveRestartsAnalysisForTheOtherSide() {
        c.setSideToMove(false)
        assertFalse(go(c).position.whiteToMove)
        t.emit("bestmove e2e4")
        assertTrue(searches().last().startsWith("position fen rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq"))
        c.setSideToMove(true)
        assertTrue(go(c).position.whiteToMove)
    }

    @Test fun sideToMoveCreatingAnIllegalPositionIsNotSentToTheEngine() {
        val p = Position.fromFen("4k3/8/8/8/8/8/4R3/4K3 b - - 0 1")   // black to move, in check: fine
        c.openEditorWith(p.board.toList(), false, emptySet()); assertTrue(c.editorApply())
        t.emit("bestmove e2e4"); t.clear()
        c.setSideToMove(true)   // now White to move while Black is in check -> illegal
        assertTrue(go(c).problems.any { "in check" in it })
        assertTrue(t.sentLines().none { it.startsWith("position") || it.startsWith("go") })
        c.onSquareTap(sq("e2"))
        assertNull(go(c).selected)   // board is locked while the position is invalid
    }

    @Test fun promotionAsksWhichPiece() {
        val p = Position.fromFen("7k/P7/8/8/8/8/8/K7 w - - 0 1")
        c.openEditorWith(p.board.toList(), true, emptySet()); c.editorApply()
        c.onSquareTap(sq("a7")); c.onSquareTap(sq("a8"))
        assertNotNull(go(c).promotion)
        c.choosePromotion(KNIGHT)
        assertEquals("a8=N", go(c).game.moves.single().san)
        assertNull(go(c).promotion)
    }

    @Test fun newGameWithOpeningAsWhiteHasEngineAnswerAtChosenStrength() {
        val italian = Openings.all.first { it.name == "Italian Game" }   // ends with Black to move
        c.newGame(userWhite = true, opening = italian, playEngine = true, elo = 1500)
        t.emit("bestmove e2e4")
        assertTrue(go(c).engineToMove)
        assertTrue("setoption name UCI_LimitStrength value true" in t.sentLines())
        assertTrue("setoption name UCI_Elo value 1500" in t.sentLines())
        assertTrue(go(c).flipped.not())
        c.onSquareTap(sq("e4")); assertNull(go(c).selected)   // not the user's turn
        t.emit("bestmove g8f6")
        assertEquals("Nf6", go(c).game.moves.last().san)
        assertFalse(go(c).engineToMove)
        assertEquals(6, go(c).game.moves.size)
        assertTrue("setoption name UCI_LimitStrength value false" in t.sentLines())   // hints back to full strength
    }

    @Test fun newGameAsBlackFlipsBoardAndEngineOpens() {
        c.newGame(userWhite = false, opening = Openings.NONE, playEngine = true, elo = 1800)
        assertTrue(go(c).flipped); assertTrue(go(c).engineToMove)
        t.emit("bestmove e2e4"); t.emit("bestmove d2d4")
        assertEquals("d4", go(c).game.moves.single().san)
    }

    @Test fun undoRemovesBothPliesAgainstTheEngine() {
        c.newGame(true, Openings.NONE, true, 1800)
        t.emit("bestmove e2e4")                          // the start-up analysis stops; hints begin for the new game
        c.onSquareTap(sq("e2")); c.onSquareTap(sq("e4"))
        t.emit("bestmove d2d4")                          // hint search stopped by the user's move
        t.emit("bestmove e7e5")                          // engine's reply
        assertEquals(2, go(c).game.moves.size)
        c.undo()
        assertEquals(0, go(c).game.moves.size)
    }

    @Test fun staleEngineReplyIsIgnoredAfterPositionChanges() {
        c.newGame(true, Openings.all.first { it.name == "Italian Game" }, true, 1800)
        t.emit("bestmove e2e4")
        c.undo()    // user takes back; the pending engine search is cancelled
        t.emit("bestmove g8f6")
        assertFalse(go(c).game.moves.any { it.san == "Nf6" })
    }

    @Test fun editorValidatesAndAppliesPosition() {
        c.openEditor()
        c.editorClear()
        assertTrue(go(c).editor!!.errors.any { "no king" in it })
        assertFalse(c.editorApply())
        c.editorSelectTool(makePiece(KING, true)); c.editorTap(sq("e1"))
        c.editorSelectTool(makePiece(KING, false)); c.editorTap(sq("e8"))
        c.editorSelectTool(makePiece(PAWN, true)); c.editorTap(sq("e8"))   // pawn on the back rank replaces black king
        assertTrue(go(c).editor!!.errors.isNotEmpty())
        c.editorSelectTool(makePiece(KING, false)); c.editorTap(sq("e8"))
        c.editorSelectTool(makePiece(QUEEN, true)); c.editorTap(sq("d1"))
        assertTrue(go(c).editor!!.errors.isEmpty())
        c.editorSetTurn(false)
        assertTrue(c.editorApply())
        assertNull(go(c).editor)
        assertEquals("4k3/8/8/8/8/8/8/3QK3 b - - 0 1", go(c).position.toFen())
        t.emit("bestmove e2e4")
        assertTrue(searches().last().startsWith("position fen 4k3/8/8/8/8/8/8/3QK3 b"))
    }

    @Test fun backAndForwardStepThroughAFreeGameAndBothSidesCanMove() {
        c.playMove(c.state.value.position.parseUci("e2e4")!!)
        c.playMove(c.state.value.position.parseUci("e7e5")!!)          // the same person plays Black too
        c.playMove(c.state.value.position.parseUci("g1f3")!!)
        c.undo(); c.undo()
        assertEquals(1, c.state.value.game.moves.size); assertTrue(c.state.value.canForward)
        c.redo(); assertEquals("e5", c.state.value.game.moves.last().san)
        c.undo(); c.playMove(c.state.value.position.parseUci("c7c5")!!)  // a different move drops the old line
        assertFalse(c.state.value.canForward)
        c.undo(); c.undo(); c.undo(); c.undo()
        assertEquals(0, c.state.value.game.moves.size)
        c.redo(); c.redo(); assertEquals("1. e4 c5", c.state.value.game.moveText())
    }

    @Test fun editorMovesAPlacedPieceWithoutATool() {
        c.openEditor()
        c.editorTap(sq("e2")); assertEquals(sq("e2"), c.state.value.editor!!.moveFrom)
        c.editorTap(sq("e4"))
        val e = c.state.value.editor!!
        assertEquals(EMPTY, e.board[sq("e2")]); assertEquals(makePiece(PAWN, true), e.board[sq("e4")]); assertEquals(-1, e.moveFrom)
        c.editorTap(sq("e5")); assertEquals(-1, c.state.value.editor!!.moveFrom)   // empty square: nothing to pick up
        c.editorTap(sq("a1")); c.editorTap(sq("a1")); assertEquals(-1, c.state.value.editor!!.moveFrom)   // tap again to put it back
    }

    @Test fun editorCastlingRightsOnlyKeptWhenPiecesAreHome() {
        c.openEditor()
        assertEquals(15, go(c).editor!!.castling)
        c.editorToggleCastle(CASTLE_WK)
        c.editorApply()
        assertEquals(CASTLE_WQ or CASTLE_BK or CASTLE_BQ, go(c).position.castling)
        c.openEditor(); c.editorSelectTool(EMPTY.let { 0 }); c.editorTap(sq("a1"))
        c.editorApply()
        assertEquals(CASTLE_BK or CASTLE_BQ, go(c).position.castling)
    }

    @Test fun gameOverIsReportedAndNotAnalysed() {
        val mate = Position.fromFen("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")
        c.openEditorWith(mate.board.toList(), true, emptySet()); t.clear(); c.editorApply()
        assertEquals("Checkmate — Black wins", go(c).result)
        assertTrue(t.sentLines().none { it.startsWith("go") })
    }

    @Test fun suggestionCanBePlayed() {
        t.emit("info depth 14 multipv 1 score cp 25 pv e2e4 e7e5")
        t.emit("info depth 14 multipv 2 score cp 20 pv d2d4 d7d5")
        c.playSuggestion(2)
        assertEquals("d4", go(c).game.moves.single().san)
    }

    @Test fun missingEngineBinaryStillLetsYouMovePieces() {
        val c2 = AppController(engineFactory = { null })
        c2.start()
        assertEquals(EngineStatus.MISSING, c2.state.value.engineStatus)
        c2.onSquareTap(sq("e2")); c2.onSquareTap(sq("e4"))
        assertEquals(1, c2.state.value.game.moves.size)
    }

    @Test fun engineCrashIsReportedAndRestartedOnNextRequest() {
        t.emit(null)   // engine process died
        assertEquals(EngineStatus.FAILED, go(c).engineStatus)
        val t2 = FakeTransport(); var created = 0
        val c3 = AppController(engineFactory = { created++; UciEngine(t2, minEmitIntervalMs = 0) })
        c3.start(); t2.emit("uciok"); t2.emit("readyok"); t2.emit(null)
        c3.onSquareTap(sq("e2")); c3.onSquareTap(sq("e4"))
        assertEquals(2, created)
    }

    @Test fun pauseStopsTheEngineAndResumeRestartsAnalysis() {
        c.resume()    // already analysing: nothing restarts
        assertEquals(1, searches().size)
        c.pause()
        assertTrue("stop" in t.sentLines())
        assertFalse(go(c).thinking)
        t.emit("info depth 9 multipv 1 score cp 11 pv e2e4")   // stale output after pausing is ignored
        t.emit("bestmove e2e4"); t.clear()
        c.resume()
        assertTrue(searches().isNotEmpty() || t.sentLines().any { it.startsWith("go") })
        assertTrue(go(c).thinking)
    }

    // ---- learn an opening ----

    private val italian get() = Openings.all.first { it.name == "Italian Game" }
    private val najdorf get() = Openings.all.first { it.name == "Sicilian: Najdorf" }

    private fun play(from: String, to: String) { c.onSquareTap(sq(from)); c.onSquareTap(sq(to)) }

    @Test fun learnAsWhiteAcceptsBookMovesAndAutoPlaysReplies() {
        c.startLearning(italian, true, LearnMode.PRACTICE)
        assertEquals(0, go(c).learn!!.index); assertTrue(go(c).learn!!.userTurn)
        play("e2", "e4")                       // book; Black replies e5 automatically
        assertEquals(2, go(c).game.moves.size); assertEquals("e5", go(c).game.moves[1].san)
        play("g1", "f3"); play("f1", "c4")     // Nf3 (reply Nc6), Bc4 -> line ends
        val l = go(c).learn!!
        assertTrue(l.finished); assertEquals(0, l.mistakes); assertEquals(3, l.userMovesDone); assertEquals(3, l.userMovesTotal)
        assertTrue(l.feedback!!.startsWith("Perfect"))
    }

    @Test fun learnWrongMoveIsRejectedCountedAndHintedAfterTwoTries() {
        c.startLearning(italian, true, LearnMode.PRACTICE)
        play("d2", "d4")
        assertTrue(go(c).game.moves.isEmpty()); assertEquals(1, go(c).learn!!.mistakes); assertNull(go(c).learn!!.hint)
        play("d2", "d3")
        assertEquals(2, go(c).learn!!.mistakes); assertEquals(Move(sq("e2"), sq("e4")), go(c).learn!!.hint); assertEquals(1, go(c).learn!!.hints)
        play("e2", "e4")
        assertEquals(0, go(c).learn!!.wrongTries); assertNull(go(c).learn!!.hint)
    }

    @Test fun learnAsBlackAutoPlaysWhitesFirstMove() {
        c.startLearning(najdorf, false, LearnMode.TEST)
        assertEquals("e4", go(c).game.moves.single().san); assertTrue(go(c).flipped)
        play("c7", "c5")
        assertEquals("Nf3", go(c).game.moves.last().san)
        c.learnHint(); assertNull(go(c).learn!!.hint)   // no hints in test mode
        play("d7", "d6"); play("a7", "a6")             // d6 correct; then a6 is a wrong try (Najdorf's a6 comes later)
        assertEquals(1, go(c).learn!!.mistakes)
    }

    @Test fun studyModeStepsForwardAndBackAndIgnoresBoardTaps() {
        c.startLearning(italian, true, LearnMode.STUDY)
        play("e2", "e4"); assertTrue(go(c).game.moves.isEmpty())
        c.learnNext(); c.learnNext(); assertEquals(2, go(c).game.moves.size)
        c.learnBack(); assertEquals(1, go(c).game.moves.size)
        repeat(10) { c.learnNext() }
        assertTrue(go(c).learn!!.finished); assertEquals(italian.toGame().moves.size, go(c).game.moves.size)
    }

    @Test fun learningDoesNotStartTheEngineAndCanPlayOnAgainstIt() {
        val before = searches().size
        c.startLearning(italian, true, LearnMode.PRACTICE)
        play("e2", "e4")
        assertEquals(before, searches().size)
        c.learnRestart(); assertEquals(0, go(c).game.moves.size)
        repeat(1) { play("e2", "e4"); play("g1", "f3"); play("f1", "c4") }
        c.learnPlayOn()
        assertNull(go(c).learn); assertEquals(true, go(c).vsEngine!!.userWhite)
        assertEquals(5, go(c).game.moves.size)
    }

    @Test fun everyOpeningLineCanBeLearnedFromEitherSide() {
        for (o in Openings.all) for (w in listOf(true, false)) {
            c.startLearning(o, w, LearnMode.PRACTICE)
            val l = go(c).learn!!
            for (i in l.line.indices) {
                val cur = go(c).learn!!
                if (cur.finished) break
                assertTrue("${o.name}: user turn expected at ${cur.index}", cur.userTurn)
                val m = cur.line[cur.index]; c.playMove(m)
            }
            assertTrue("${o.name} white=$w", go(c).learn!!.finished)
            assertEquals(o.toGame().moves.size, go(c).game.moves.size)
        }
    }

    // ---- themes and what's new ----

    @Test fun themeChangeIsSavedWithoutRestartingTheEngine() {
        val before = searches().size
        c.updateSettings(go(c).settings.copy(themeMode = ThemeMode.DARK, palette = Palette.WOOD))
        assertEquals(ThemeMode.DARK, go(c).settings.themeMode); assertEquals(Palette.WOOD, go(c).settings.palette)
        assertEquals(before, searches().size)
    }

    @Test fun whatsNewShownOnceAfterUpdateAndRemembered() {
        val store = MemorySettings(Settings(lastSeenVersion = 1))
        val c2 = AppController({ null }, store)
        c2.checkWhatsNew(2)
        assertEquals(listOf(2), go(c2).whatsNew.map { it.version })
        assertEquals(1, store.load().lastSeenVersion)   // not marked until dismissed
        c2.dismissWhatsNew()
        assertTrue(go(c2).whatsNew.isEmpty()); assertEquals(2, store.load().lastSeenVersion)
        val c3 = AppController({ null }, store); c3.checkWhatsNew(2)
        assertTrue(go(c3).whatsNew.isEmpty())
    }

    @Test fun freshInstallGetsOnlyTheLatestNotesAndSkippedVersionsAreCombined() {
        assertEquals(listOf(2), ReleaseNotes.since(0, 2).map { it.version })
        assertEquals(listOf(2, 1), ReleaseNotes.since(0, 2).let { ReleaseNotes.all.filter { n -> n.version <= 2 } }.map { it.version })
        assertTrue(ReleaseNotes.since(2, 2).isEmpty())
        assertTrue(ReleaseNotes.all.map { it.version }.let { it == it.sortedDescending() && it.distinct() == it })
    }

    @Test fun reopeningWhatsNewDoesNotChangeTheSeenVersion() {
        val store = MemorySettings(Settings(lastSeenVersion = 2))
        val c2 = AppController({ null }, store)
        c2.showWhatsNew(); assertTrue(go(c2).whatsNew.isNotEmpty())
        c2.dismissWhatsNew(); assertEquals(2, store.load().lastSeenVersion)
    }

    // ---- in-app updates ----

    private class FakeSource(var latest: UpdateInfo?, var fail: Boolean = false) : UpdateSource {
        var tokenSeen: String? = null; var downloads = 0
        override fun fetchLatest(token: String?): UpdateInfo? { tokenSeen = token; if (fail) throw java.io.IOException("offline"); return latest }
        override fun download(info: UpdateInfo, token: String?, dest: File, progress: (Long, Long) -> Unit, keepGoing: () -> Boolean) {
            downloads++; dest.parentFile!!.mkdirs(); dest.writeText("apk"); progress(3, 3)
        }
    }
    private fun info(v: Int) = UpdateInfo(v, "v$v", "notes", "chess-scan-v$v.apk", "api", "pub", 3)
    private fun updater(src: FakeSource, store: SettingsStore = MemorySettings(), now: () -> Long = { 1_000_000_000L }) =
        AppController({ null }, store, updateSource = src, background = { it() }, clock = now).also {
            it.updateDir = java.nio.file.Files.createTempDirectory("upd").toFile()
        }

    @Test fun parsesGitHubLatestReleaseJson() {
        val json = """{"tag_name":"v7","body":"Notes here\n","assets":[{"name":"x.txt","url":"u0","size":1},{"name":"chess-scan-v7.apk","url":"https://api/asset/1","browser_download_url":"https://dl/7.apk","size":123}]}"""
        val i = GitHubReleases.parse(json)!!
        assertEquals(7, i.version); assertEquals("chess-scan-v7.apk", i.apkName); assertEquals("https://api/asset/1", i.apiUrl)
        assertEquals("https://dl/7.apk", i.publicUrl); assertEquals(123L, i.sizeBytes); assertEquals("Notes here", i.notes)
        assertNull(GitHubReleases.parse("""{"tag_name":"nightly","assets":[]}"""))
        assertNull(GitHubReleases.parse("""{"tag_name":"v8","assets":[{"name":"a.zip"}]}"""))
    }

    @Test fun newerReleaseOpensDialogAndOlderOrSameDoesNot() {
        val c2 = updater(FakeSource(info(4)), MemorySettings(Settings(updateToken = "tok")))
        c2.checkForUpdate(3)
        assertTrue(go(c2).update.dialog); assertEquals(4, go(c2).update.available!!.version)
        val same = updater(FakeSource(info(3))); same.checkForUpdate(3)
        assertFalse(go(same).update.dialog); assertNull(go(same).message)
        same.checkForUpdate(3, manual = true); assertEquals("You have the latest version", go(same).message)
    }

    @Test fun tokenIsPassedAndAutoCheckIsThrottledAndRespectsTheSwitch() {
        val src = FakeSource(info(9)); var now = 1_000_000_000L
        val c2 = updater(src, MemorySettings(Settings(updateToken = "secret")), { now })
        c2.checkForUpdate(3); assertEquals("secret", src.tokenSeen)
        c2.dismissUpdate(); src.tokenSeen = null
        c2.checkForUpdate(3); assertNull(src.tokenSeen)            // within 12 h: no new request
        now += 13 * 3600_000L; c2.checkForUpdate(3); assertEquals("secret", src.tokenSeen)
        val off = updater(FakeSource(info(9)), MemorySettings(Settings(autoUpdateCheck = false))); off.checkForUpdate(3)
        assertFalse(go(off).update.dialog)
        off.checkForUpdate(3, manual = true); assertTrue(go(off).update.dialog)   // manual still works
    }

    @Test fun skippedVersionIsHiddenFromAutoCheckButNotManualCheck() {
        val c2 = updater(FakeSource(info(5)))
        c2.checkForUpdate(3); c2.dismissUpdate(skip = true)
        assertEquals(5, go(c2).settings.skippedVersion)
        c2.checkForUpdate(3, manual = true); assertTrue(go(c2).update.dialog)
        c2.dismissUpdate()
        val c3 = updater(FakeSource(info(5)), MemorySettings(Settings(skippedVersion = 5))); c3.checkForUpdate(3)
        assertFalse(go(c3).update.dialog)
        val c4 = updater(FakeSource(info(6)), MemorySettings(Settings(skippedVersion = 5))); c4.checkForUpdate(3)
        assertTrue(go(c4).update.dialog)   // a newer version than the skipped one is offered
    }

    @Test fun networkErrorsAreSilentUnlessManual() {
        val c2 = updater(FakeSource(null, fail = true))
        c2.checkForUpdate(3); assertNull(go(c2).message); assertFalse(go(c2).update.checking)
        c2.checkForUpdate(3, manual = true); assertTrue(go(c2).message!!.contains("offline"))
    }

    @Test fun downloadThenInstallCallbackAndVerificationFailure() {
        val src = FakeSource(info(4)); val c2 = updater(src)
        var installed: File? = null; c2.onInstallReady = { installed = it }
        c2.checkForUpdate(3); c2.startUpdateDownload()
        assertEquals("chess-scan-v4.apk", installed!!.name); assertEquals(installed, go(c2).update.ready); assertNull(go(c2).update.progress)
        c2.verifyApk = { _, _ -> "The downloaded file has the wrong version" }
        installed = null; c2.startUpdateDownload()
        assertNull(installed); assertNull(go(c2).update.ready); assertEquals("The downloaded file has the wrong version", go(c2).message)
    }

    @Test fun themeAndUpdateBookkeepingDoNotRestartTheEngine() {
        val before = searches().size
        c.updateSettings(go(c).settings.copy(autoUpdateCheck = false, updateToken = "x", skippedVersion = 9))
        assertEquals(before, searches().size)
    }

    @Test fun suggestionsCanBeSwitchedOffOutsideAnEngineGame() {
        c.updateSettings(go(c).settings.copy(showHints = false))
        val before = searches().size
        play("e2", "e4")
        assertEquals(before, searches().size)
        assertNull(go(c).analysis)
        assertFalse(go(c).thinking)
        c.updateSettings(go(c).settings.copy(showHints = true))
        assertTrue(go(c).thinking)
    }

    @Test fun everyLessonCanBeWorkedThroughWithoutTheEngine() {
        val before = searches().size
        for (l in za.chessscan.train.Lessons.all) {
            c.trainer.startLesson(l)
            for (step in l.steps) {
                assertTrue(l.id, za.chessscan.chess.PositionValidator.validate(step.game().position).isEmpty())
                for (m in step.moves) assertNotNull("${l.id} $m", step.game().position.parseUci(m))
                step.moves.firstOrNull()?.let { play(it.substring(0, 2), it.substring(2, 4)) }
                assertTrue(l.id, (go(c).train as za.chessscan.train.LessonRun).answered)
                c.trainer.lessonNext()
            }
            assertTrue(l.id, (go(c).train as za.chessscan.train.LessonRun).finished)
            assertTrue(c.trainer.lessonDone(l.id))
        }
        assertEquals(before, searches().size)
        c.trainer.exit()
    }

    @Test fun wrongLessonMoveIsRefusedAndHintedOnTheSecondTry() {
        c.trainer.startLesson(za.chessscan.train.Lessons.all.first { it.id == "ta-backrank" })
        play("g1", "f1")
        assertNull((go(c).train as za.chessscan.train.LessonRun).hint)
        play("g1", "f1")
        val run = go(c).train as za.chessscan.train.LessonRun
        assertNotNull(run.hint)
        assertFalse(run.answered)
    }

    @Test fun finishedLessonsSurviveSavingProgress() {
        val p = za.chessscan.train.TrainProgress(lessons = setOf("ta-pin"))
        assertEquals(p, za.chessscan.train.TrainProgress.decode(p.encode()))
    }
}
