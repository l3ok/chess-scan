package za.chessscan

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import za.chessscan.chess.*
import za.chessscan.engine.*
import za.chessscan.online.*
import za.chessscan.train.*
import za.chessscan.update.*
import java.io.File

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class Palette(val label: String) { GREEN("Green"), BLUE("Blue"), WOOD("Wood"), PURPLE("Purple"), MONO("Grey") }

data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val palette: Palette = Palette.GREEN,
    /** Version code whose release notes the user has already seen (0 = never). */
    val lastSeenVersion: Int = 0,
    /** Look for a newer release on GitHub when the app opens (at most every 12 hours). */
    val autoUpdateCheck: Boolean = true,
    /** Optional GitHub token, only needed while the repository is private. */
    val updateToken: String = "",
    val lastUpdateCheckMs: Long = 0,
    /** A version the user chose to skip. */
    val skippedVersion: Int = 0,
    /** Seconds the engine analyses each position; 0 = keep thinking until the position changes. */
    val thinkSeconds: Int = 10,
    val opponentElo: Int = 1800,
    val showHints: Boolean = true,
    val lines: Int = 5,
    /** Keep each confirmed photo (and the corrected board) on the device so recognition can be improved with the user's own set. */
    val saveSamples: Boolean = true,
)

interface SettingsStore {
    fun load(): Settings
    fun save(s: Settings)
}

class MemorySettings(private var s: Settings = Settings()) : SettingsStore {
    override fun load() = s
    override fun save(s: Settings) { this.s = s }
}

/** [available] is set when a newer release exists; [progress] is 0..1 while downloading; [ready] is the downloaded APK. */
data class UpdateUi(
    val checking: Boolean = false,
    val available: UpdateInfo? = null,
    val dialog: Boolean = false,
    val progress: Float? = null,
    val ready: File? = null,
)

enum class OnlinePhase { CONNECTING, WAITING, SEARCHING, PLAYING, FINISHED }

/** State of an online game; the board itself lives in [UiState.game]. */
data class OnlineUi(
    val phase: OnlinePhase,
    val code: String? = null,
    val youWhite: Boolean = true,
    val clockKey: String = "none",
    val clock: ClockSpec? = null,
    val remainingWhiteMs: Long = 0,
    val remainingBlackMs: Long = 0,
    /** Local time ([AppController]'s elapsed clock) at which the remaining times above were received. */
    val receivedAtMs: Long = 0,
    /** Time the side to move had already used when the state was received. */
    val moverUsedMs: Long = 0,
    val connected: Boolean = false,
    val opponentConnected: Boolean = true,
    /** null = no draw offer; true = you offered; false = the opponent offered. */
    val drawOfferedByYou: Boolean? = null,
    val result: GameResult? = null,
    val link: String? = null,
    /** Engine hints gifted by the opponent that you still hold, how many you gave the opponent that are unspent, how many more you may give. */
    val hintsHave: Int = 0,
    val hintsOpponentHas: Int = 0,
    val giftsLeft: Int = 0,
    /** The move your own engine suggested after you spent a hint; cleared when the position changes. */
    val hint: Move? = null,
    val hintBusy: Boolean = false,
) {
    val active: Boolean get() = phase == OnlinePhase.PLAYING
    /** Time left for a side, counting down for the side to move. Null when there is no clock. */
    fun remainingMs(white: Boolean, whiteToMove: Boolean, nowMs: Long): Long? {
        if (clock == null) return null
        val rem = if (white) remainingWhiteMs else remainingBlackMs
        if (!active || white != whiteToMove) return rem
        return (rem - moverUsedMs - (nowMs - receivedAtMs)).coerceAtLeast(0)
    }
}

interface SessionStore {
    fun load(): Seat?
    fun save(seat: Seat?)
}

class MemorySession(private var s: Seat? = null) : SessionStore {
    override fun load() = s
    override fun save(seat: Seat?) { s = seat }
}

fun onlineResultText(r: GameResult, youWhite: Boolean): String {
    val who = { white: Boolean -> if (white) "White" else "Black" }
    val w = r.winnerWhite
    return when (r.reason) {
        "checkmate" -> "Checkmate — ${who(w!!)} wins" + if (w == youWhite) " (you won)" else " (you lost)"
        "resignation" -> "${who(!w!!)} resigned — ${who(w)} wins"
        "timeout" -> "${who(!w!!)} ran out of time — ${who(w)} wins"
        "stalemate" -> "Stalemate — draw"
        "agreement" -> "Draw by agreement"
        "abandoned" -> "The game was abandoned"
        else -> "Draw"
    }
}

data class VsEngine(val userWhite: Boolean, val elo: Int)

/** STUDY: step through the line yourself. PRACTICE: play your side from memory, hints allowed. TEST: same, no hints. */
enum class LearnMode { STUDY, PRACTICE, TEST }

/** Learn-the-opening session: the user must find the book move for their side; the other side's moves are played automatically. */
data class LearnState(
    val opening: Opening,
    val line: List<Move>,
    val userWhite: Boolean,
    val mode: LearnMode,
    /** Plies of the line already on the board. */
    val index: Int = 0,
    val mistakes: Int = 0,
    val hints: Int = 0,
    /** Wrong tries on the move currently being asked. */
    val wrongTries: Int = 0,
    /** Book move to draw as an arrow (hint). */
    val hint: Move? = null,
    val feedback: String? = null,
) {
    val finished: Boolean get() = index >= line.size
    val userTurn: Boolean get() = !finished && mode != LearnMode.STUDY && (index % 2 == 0) == userWhite
    /** How many of the user's own moves the line contains, and how many are done. */
    val userMovesTotal: Int get() = (line.size + (if (userWhite) 1 else 0)) / 2
    val userMovesDone: Int get() = (index + (if (userWhite) 1 else 0)) / 2
}
enum class EngineStatus { STARTING, READY, MISSING, FAILED }
data class PendingPromotion(val from: Int, val to: Int)

/** Tool: -1 = none (move nothing), 0 = erase, otherwise a piece code. */
data class EditorState(
    val board: List<Int>,
    val whiteToMove: Boolean,
    val castling: Int,
    /** File 0..7 of the en-passant target square, or -1 for none. */
    val epFile: Int,
    val tool: Int = -1,
    val flipped: Boolean = false,
    val errors: List<String> = emptyList(),
    val fromPhoto: Boolean = false,
    /** Squares the recogniser was unsure about (highlighted for checking). */
    val suspect: Set<Int> = emptySet(),
    /** With no tool chosen: the square of the piece picked up, to be moved with the next tap (-1 = none). */
    val moveFrom: Int = -1,
)

data class UiState(
    val game: Game = Game.new(),
    val flipped: Boolean = false,
    val analysis: Analysis? = null,
    val thinking: Boolean = false,
    val engineStatus: EngineStatus = EngineStatus.STARTING,
    val engineName: String = "",
    val problems: List<String> = emptyList(),
    val selected: Int? = null,
    val targets: Set<Int> = emptySet(),
    val promotion: PendingPromotion? = null,
    val vsEngine: VsEngine? = null,
    val settings: Settings = Settings(),
    val editor: EditorState? = null,
    val result: String? = null,
    val message: String? = null,
    val scan: ScanUi? = null,
    val learn: LearnState? = null,
    /** Release notes to show (newest first) because the app was updated; empty when there is nothing new. */
    val whatsNew: List<ReleaseNote> = emptyList(),
    val update: UpdateUi = UpdateUi(),
    val online: OnlineUi? = null,
    /** Puzzle, drill, quiz or opening-card session, if one is running. */
    val train: TrainRun? = null,
    /** Moves taken back with Back, next one first; valid only while the board is at [forwardFen]. */
    val forward: List<Move> = emptyList(),
    val forwardFen: String = "",
) {
    val position: Position get() = game.position
    val canForward: Boolean get() = forward.isNotEmpty() && vsEngine == null && forwardFen == position.toFen()
    val engineToMove: Boolean get() = vsEngine != null && position.whiteToMove != vsEngine.userWhite
}

/** Photo-import state; the heavy lifting lives in the vision package, the controller only tracks it. */
data class ScanUi(val busy: Boolean = false, val error: String? = null)

class AppController(
    private val engineFactory: () -> UciEngine?,
    private val settingsStore: SettingsStore = MemorySettings(),
    private val post: (() -> Unit) -> Unit = { it() },
    private val updateSource: UpdateSource? = null,
    private val background: (() -> Unit) -> Unit = { Thread(it, "updater").apply { isDaemon = true }.start() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val onlineApi: OnlineApi? = null,
    private val sessionStore: SessionStore = MemorySession(),
    /** Runs a task after a delay (used to retry a dropped connection). */
    private val scheduler: (Long, () -> Unit) -> Unit = { d, r -> retryTimer.schedule(object : java.util.TimerTask() { override fun run() = r() }, d) },
    /** Monotonic milliseconds, for the game clocks. */
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000 },
    puzzleSource: () -> List<Puzzle> = { emptyList() },
    progressStore: ProgressStore = MemoryProgress(),
    random: kotlin.random.Random = kotlin.random.Random.Default,
) {
    private val _state = MutableStateFlow(UiState(settings = settingsStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private companion object { val retryTimer by lazy { java.util.Timer("online-retry", true) } }

    private var engine: UciEngine? = null
    /** Called when a board that came from a photo is confirmed in the editor. */
    var onPhotoBoardConfirmed: ((Position) -> Unit)? = null
    private var requestId = 0L

    private val trainHost = object : TrainHost {
        override val ui: UiState get() = _state.value
        override fun update(f: (UiState) -> UiState) = _state.update(f)
        override fun search(fen: String, whiteToMove: Boolean, multiPv: Int, movetimeMs: Int, done: (Analysis?) -> Unit) = trainSearch(fen, multiPv, movetimeMs, done)
        override fun cancelSearch() { requestId++; engine?.stop() }
        override fun refresh() = this@AppController.refresh()
        override fun now() = clock()
    }
    /** Puzzles, drills, quizzes and opening practice. */
    val trainer = Trainer(trainHost, progressStore, puzzleSource, random)

    /** One engine search for the trainer; any newer search (or a cancel) makes this one's answer be dropped. */
    private fun trainSearch(fen: String, multiPv: Int, movetimeMs: Int, done: (Analysis?) -> Unit) {
        engine?.stop()
        requestId++
        val id = requestId
        val e = ensureEngine() ?: run { done(null); return }
        val pos = PositionValidator.sanitized(Position.fromFen(fen))
        val req = SearchRequest(id, pos.toFen(), pos.whiteToMove, multiPv = multiPv, movetimeMs = movetimeMs)
        e.search(req, object : SearchListener {
            override fun onBestMove(bestMove: String?, analysis: Analysis) { post { if (id == requestId) done(analysis) } }
        })
    }

    // ---- engine lifecycle --------------------------------------------------------------------------------------

    fun start() = refresh()

    /** App went to the background: stop thinking so the engine doesn't drain the battery. */
    fun pause() {
        requestId++
        engine?.stop()
        _state.update { it.copy(thinking = false) }
    }

    /** App is visible again: pick the analysis (or the engine's reply) back up. */
    fun resume() {
        val s = _state.value
        if (s.train is QuizRun) { trainer.resume(); return }
        if (s.train is PuzzleRun || s.train is CardRun || s.train is LessonRun) return
        if (s.online != null) { if (conn == null && lobby == null && seat != null && s.online.phase != OnlinePhase.FINISHED) connectGame(); return }
        if (s.editor != null || s.scan != null || s.thinking || s.analysis?.finished == true) return
        refresh()
    }

    fun shutdown() {
        engine?.close()
        engine = null
    }

    private fun ensureEngine(): UciEngine? {
        engine?.let { if (it.currentPhase != UciEngine.Phase.FAILED && it.currentPhase != UciEngine.Phase.CLOSED) return it }
        engine?.close(); engine = null
        val e = try { engineFactory() } catch (t: Throwable) { null }
        if (e == null) {
            _state.update { it.copy(engineStatus = EngineStatus.MISSING) }
            return null
        }
        _state.update { it.copy(engineStatus = EngineStatus.STARTING) }
        e.onReady { post { _state.update { s -> s.copy(engineStatus = EngineStatus.READY, engineName = e.engineName) } } }
        e.onFailure { msg ->
            post {
                if (engine === e) {
                    _state.update { s -> s.copy(engineStatus = EngineStatus.FAILED, thinking = false, message = msg) }
                }
            }
        }
        try { e.start() } catch (t: Throwable) {
            _state.update { it.copy(engineStatus = EngineStatus.FAILED, message = "Could not start the engine: ${t.message}") }
            return null
        }
        engine = e
        return e
    }

    // ---- analysis ----------------------------------------------------------------------------------------------

    private fun resultText(g: Game): String? = when (g.status()) {
        GameStatus.CHECKMATE -> "Checkmate — ${if (g.position.whiteToMove) "Black" else "White"} wins"
        GameStatus.STALEMATE -> "Stalemate — draw"
        GameStatus.DRAW_FIFTY_MOVES -> "Draw by the fifty-move rule"
        GameStatus.DRAW_INSUFFICIENT_MATERIAL -> "Draw — insufficient material"
        GameStatus.ONGOING -> if (g.isThreefoldRepetition()) "Draw by repetition" else null
    }

    /** (Re)starts analysis, or the engine's reply, for the current position. */
    private fun refresh() {
        val tr = _state.value.train
        if (tr is PuzzleRun || tr is CardRun || tr is QuizRun || tr is LessonRun) return   // these never use the live analysis
        engine?.stop()
        val s = _state.value
        if (s.learn != null || s.online != null) {   // learning an opening, or playing a person: no engine involvement
            requestId++
            _state.update { it.copy(analysis = null, thinking = false, problems = emptyList(), result = null) }
            return
        }
        val pos = s.game.position
        val problems = PositionValidator.validate(pos)
        val result = if (problems.isEmpty()) resultText(s.game) else null
        requestId++
        _state.update { it.copy(analysis = null, thinking = false, problems = problems, result = result) }
        if (problems.isNotEmpty() || result != null) { if (s.train is DrillRun) trainer.drillFinished(); return }
        if (s.train is DrillRun && trainer.drillFinished()) return
        val vs = s.vsEngine
        val engineTurn = vs != null && pos.whiteToMove != vs.userWhite
        if (!engineTurn && (!s.settings.showHints || s.train is DrillRun)) { ensureEngine(); return }
        val e = ensureEngine() ?: return
        val safe = PositionValidator.sanitized(pos)
        val id = requestId
        _state.update { it.copy(thinking = true) }
        if (engineTurn) {
            val req = SearchRequest(id, safe.toFen(), safe.whiteToMove, multiPv = 1, movetimeMs = 900, limitElo = vs!!.elo.takeIf { it < Drills.FULL_STRENGTH })
            e.search(req, object : SearchListener {
                override fun onBestMove(bestMove: String?, analysis: Analysis) {
                    post { if (id == requestId) applyEngineMove(bestMove) }
                }
            })
        } else {
            val ms = if (s.settings.thinkSeconds <= 0) null else s.settings.thinkSeconds * 1000
            val req = SearchRequest(id, safe.toFen(), safe.whiteToMove, multiPv = s.settings.lines, movetimeMs = ms)
            e.search(req, object : SearchListener {
                override fun onUpdate(analysis: Analysis) {
                    post { if (id == requestId) _state.update { it.copy(analysis = analysis) } }
                }
                override fun onBestMove(bestMove: String?, analysis: Analysis) {
                    post { if (id == requestId) _state.update { it.copy(analysis = analysis, thinking = false) } }
                }
            })
        }
    }

    private fun applyEngineMove(uci: String?) {
        val s = _state.value
        val m = uci?.let { s.game.position.parseUci(it) }
        if (m == null) { _state.update { it.copy(thinking = false) }; return }
        _state.update { it.copy(game = it.game.play(m), selected = null, targets = emptySet(), thinking = false) }
        refresh()
    }

    // ---- board interaction -----------------------------------------------------------------------------------

    fun onSquareTap(sq: Int) {
        val s = _state.value
        if (s.promotion != null || s.editor != null || s.result != null || s.problems.isNotEmpty() || s.engineToMove) return
        if (s.learn != null && !s.learn.userTurn) return
        val tr = s.train
        if (tr is CardRun || (tr is LessonRun && !tr.asking) || (tr is PuzzleRun && tr.over) || (tr is QuizRun && tr.phase != QuizPhase.ASKING) || (tr is DrillRun && tr.outcome != null)) return
        if (s.online != null && !(s.online.active && s.position.whiteToMove == s.online.youWhite)) return
        val pos = s.position
        val sel = s.selected
        if (sel != null && sq in s.targets) {
            val moves = pos.legalMovesFrom(sel).filter { it.to == sq }
            if (moves.size > 1) _state.update { it.copy(promotion = PendingPromotion(sel, sq)) }
            else if (moves.size == 1) playMove(moves[0])
            return
        }
        val p = pos[sq]
        if (p != EMPTY && isWhitePiece(p) == pos.whiteToMove && sq != sel) {
            val targets = pos.legalMovesFrom(sq).map { it.to }.toSet()
            _state.update { it.copy(selected = sq, targets = targets) }
        } else _state.update { it.copy(selected = null, targets = emptySet()) }
    }

    fun choosePromotion(pieceType: Int) {
        val pr = _state.value.promotion ?: return
        _state.update { it.copy(promotion = null) }
        val m = _state.value.position.legalMoves().firstOrNull { it.from == pr.from && it.to == pr.to && it.promo == pieceType }
        if (m != null) playMove(m)
    }

    fun cancelPromotion() = _state.update { it.copy(promotion = null, selected = null, targets = emptySet()) }

    fun playMove(m: Move) {
        if (_state.value.learn != null) { learnMove(m); return }
        if (_state.value.online != null) { onlineMove(m); return }
        _state.value.train.let { if (it != null && it !is DrillRun) { trainer.onMove(m); return } }
        _state.update {
            val g = it.game.play(m)
            val keep = it.canForward && it.forward.first() == m
            it.copy(game = g, selected = null, targets = emptySet(), promotion = null,
                forward = if (keep) it.forward.drop(1) else emptyList(), forwardFen = g.position.toFen())
        }
        refresh()
    }

    /** Plays again the move taken back with [undo] (free analysis only). */
    fun redo() {
        val s = _state.value
        if (!s.canForward || s.learn != null || s.online != null || s.train != null) return
        playMove(s.forward.first())
    }

    /** Plays the engine suggestion with the given 1-based rank (from the current analysis). */
    fun playSuggestion(rank: Int) {
        val s = _state.value
        if (s.engineToMove) return
        val line = s.analysis?.lines?.firstOrNull { it.rank == rank } ?: return
        val m = s.position.parseUci(line.moves.first()) ?: return
        playMove(m)
    }

    fun undo() {
        val s = _state.value
        if (s.learn != null || s.online != null || s.train != null || s.game.moves.isEmpty()) return
        var g = s.game.undo()
        val vs = s.vsEngine
        if (vs != null && g.moves.isNotEmpty() && g.position.whiteToMove != vs.userWhite) g = g.undo()
        val back = if (vs == null) listOf(s.game.moves.last().move) + (if (s.canForward) s.forward else emptyList()) else emptyList()
        _state.update { it.copy(game = g, selected = null, targets = emptySet(), promotion = null, forward = back, forwardFen = g.position.toFen()) }
        refresh()
    }

    fun flipBoard() = _state.update { it.copy(flipped = !it.flipped) }

    /** Changes who moves next. The board becomes a fresh game from this position (earlier moves can't be kept). */
    fun setSideToMove(white: Boolean) {
        val s = _state.value
        if (s.online != null) return
        if (s.position.whiteToMove == white) return
        val p = PositionValidator.sanitized(s.position.withTurn(white))
        _state.update { it.copy(game = Game.from(p), selected = null, targets = emptySet(), promotion = null, learn = null, train = null) }
        refresh()
    }

    // ---- new game -------------------------------------------------------------------------------------------

    fun newGame(userWhite: Boolean, opening: Opening, playEngine: Boolean, elo: Int) {
        if (_state.value.online != null) return
        val g = opening.toGame()
        _state.update {
            it.copy(
                game = g, flipped = !userWhite, selected = null, targets = emptySet(), promotion = null, editor = null, scan = null, learn = null, train = null,
                vsEngine = if (playEngine) VsEngine(userWhite, elo) else null,
                message = null,
            )
        }
        refresh()
    }

    /** Stop playing the engine but keep the position (continue as free analysis). */
    fun endEngineGame() {
        _state.update { it.copy(vsEngine = null) }
        refresh()
    }


    // ---- learn an opening --------------------------------------------------------------------------------------

    fun startLearning(opening: Opening, userWhite: Boolean, mode: LearnMode) {
        if (_state.value.online != null) return
        val line = opening.toGame().moves.map { it.move }
        if (line.isEmpty()) return
        val (l, g) = autoReply(LearnState(opening, line, userWhite, mode), Game.new())
        _state.update {
            it.copy(
                game = g, flipped = !userWhite, selected = null, targets = emptySet(), promotion = null,
                editor = null, scan = null, vsEngine = null, message = null, learn = l, train = null,
            )
        }
        refresh()
    }

    /** Plays the book replies for the side the user is not learning, until it is the user's turn or the line ends. */
    private fun autoReply(l0: LearnState, g0: Game): Pair<LearnState, Game> {
        var l = l0; var g = g0
        if (l.mode != LearnMode.STUDY) {
            while (!l.finished && (l.index % 2 == 0) != l.userWhite) {
                g = g.play(l.line[l.index]); l = l.copy(index = l.index + 1)
            }
        }
        if (l.finished) l = l.copy(hint = null, feedback = finishText(l))
        return l to g
    }

    private fun finishText(l: LearnState) = when (l.mode) {
        LearnMode.STUDY -> "That is the whole line. Now try it from memory."
        else -> if (l.mistakes == 0 && l.hints == 0) "Perfect — the whole line with no mistakes."
                else "Line complete — ${l.mistakes} wrong ${if (l.mistakes == 1) "try" else "tries"}, ${l.hints} ${if (l.hints == 1) "hint" else "hints"}."
    }

    private fun learnMove(m: Move) {
        val s = _state.value
        val l = s.learn ?: return
        if (!l.userTurn) return
        val expected = l.line[l.index]
        if (m.from == expected.from && m.to == expected.to && m.promo == expected.promo) {
            val san = s.game.position.san(m)
            val (nl, ng) = autoReply(l.copy(index = l.index + 1, wrongTries = 0, hint = null, feedback = "$san — correct."), s.game.play(m))
            _state.update { it.copy(game = ng, learn = nl, selected = null, targets = emptySet(), promotion = null) }
            if (nl.finished) trainer.recordLearn(nl.opening, nl.userWhite, nl.mode, nl.mistakes, nl.hints)
        } else {
            val tries = l.wrongTries + 1
            val auto = l.mode == LearnMode.PRACTICE && tries >= 2
            _state.update {
                it.copy(
                    learn = l.copy(
                        mistakes = l.mistakes + 1, wrongTries = tries,
                        hint = if (auto) expected else l.hint, hints = if (auto && l.hint == null) l.hints + 1 else l.hints,
                        feedback = "That is not the book move — try again." + if (auto) " The arrow shows the move." else "",
                    ),
                    selected = null, targets = emptySet(), promotion = null,
                )
            }
        }
        refresh()
    }

    fun learnHint() {
        val l = _state.value.learn ?: return
        if (l.mode != LearnMode.PRACTICE || !l.userTurn || l.hint != null) return
        _state.update { it.copy(learn = l.copy(hint = l.line[l.index], hints = l.hints + 1, feedback = "The arrow shows the book move.")) }
    }

    /** Study mode: play the next move of the line. */
    fun learnNext() {
        val s = _state.value
        val l = s.learn ?: return
        if (l.mode != LearnMode.STUDY || l.finished) return
        val m = l.line[l.index]
        val san = s.game.position.san(m)
        val nl = l.copy(index = l.index + 1, feedback = san)
        _state.update { it.copy(game = it.game.play(m), learn = if (nl.finished) nl.copy(feedback = finishText(nl)) else nl, selected = null, targets = emptySet()) }
        if (nl.finished) trainer.recordLearn(nl.opening, nl.userWhite, nl.mode, nl.mistakes, nl.hints)
    }

    fun learnBack() {
        val s = _state.value
        val l = s.learn ?: return
        if (l.mode != LearnMode.STUDY || l.index == 0) return
        _state.update { it.copy(game = it.game.undo(), learn = l.copy(index = l.index - 1, feedback = null), selected = null, targets = emptySet()) }
    }

    fun learnRestart(mode: LearnMode? = null) {
        val l = _state.value.learn ?: return
        startLearning(l.opening, l.userWhite, mode ?: l.mode)
    }

    /** Leave learning but keep the position on the board (free analysis). */
    fun exitLearning() {
        _state.update { it.copy(learn = null, train = null, selected = null, targets = emptySet()) }
        refresh()
    }

    /** After finishing the line: continue the game against Stockfish from here. */
    fun learnPlayOn() {
        val s = _state.value
        val l = s.learn ?: return
        _state.update { it.copy(learn = null, train = null, vsEngine = VsEngine(l.userWhite, s.settings.opponentElo), selected = null, targets = emptySet()) }
        refresh()
    }

    // ---- what's new --------------------------------------------------------------------------------------------

    /** Call once at start-up with the installed version code. */
    fun checkWhatsNew(currentVersion: Int) {
        val seen = settingsStore.load().lastSeenVersion
        if (seen >= currentVersion) return
        val notes = ReleaseNotes.since(seen, currentVersion)
        if (notes.isEmpty()) { markSeen(currentVersion); return }
        _state.update { it.copy(whatsNew = notes) }
        pendingVersion = currentVersion
    }

    private var pendingVersion = 0

    fun showWhatsNew() = _state.update { it.copy(whatsNew = ReleaseNotes.all.take(3)) }

    fun dismissWhatsNew() {
        _state.update { it.copy(whatsNew = emptyList()) }
        if (pendingVersion > 0) { markSeen(pendingVersion); pendingVersion = 0 }
    }

    private fun markSeen(v: Int) = patchSettings { it.copy(lastSeenVersion = v) }

    /** Changes settings from inside the controller, keeping the saved copy and the UI copy in step. */
    private fun patchSettings(f: (Settings) -> Settings) {
        val s = f(_state.value.settings)
        settingsStore.save(s)
        _state.update { it.copy(settings = s) }
    }

    // ---- app updates -------------------------------------------------------------------------------------------

    /** Called by the activity once the downloaded APK should be handed to the installer. */
    var onInstallReady: ((File) -> Unit)? = null
    /** Returns an error text when the downloaded file is not the expected update. */
    var verifyApk: ((File, UpdateInfo) -> String?)? = null
    var updateDir: File? = null
    private var downloadGen = 0

    /** [manual]: the user asked, so say "up to date" / errors and show a skipped version again. */
    fun checkForUpdate(currentVersion: Int, manual: Boolean = false) {
        val src = updateSource ?: run { if (manual) showMessage("Updates are not available in this build"); return }
        val st = _state.value
        if (st.update.checking || st.update.progress != null) return
        if (!manual && (!st.settings.autoUpdateCheck || clock() - st.settings.lastUpdateCheckMs < 12 * 3600_000L)) return
        _state.update { it.copy(update = it.update.copy(checking = true)) }
        val token = st.settings.updateToken
        background {
            val result = runCatching { src.fetchLatest(token) }
            post {
                _state.update { it.copy(update = it.update.copy(checking = false)) }
                result.onFailure { e -> if (manual) showMessage("Could not check for updates: ${e.message ?: e.javaClass.simpleName}") }
                result.onSuccess { info ->
                    patchSettings { it.copy(lastUpdateCheckMs = clock()) }
                    val skipped = _state.value.settings.skippedVersion
                    when {
                        info == null || info.version <= currentVersion -> if (manual) showMessage("You have the latest version")
                        !manual && info.version == skipped -> {}
                        else -> _state.update { it.copy(update = UpdateUi(available = info, dialog = true)) }
                    }
                }
            }
        }
    }

    fun startUpdateDownload() {
        val src = updateSource ?: return
        val info = _state.value.update.available ?: return
        val dir = updateDir ?: return
        val gen = ++downloadGen
        val dest = File(dir, "chess-scan-v${info.version}.apk")
        _state.update { it.copy(update = it.update.copy(progress = 0f, ready = null, dialog = true)) }
        val token = _state.value.settings.updateToken
        background {
            val r = runCatching {
                src.download(info, token, dest, { done, total ->
                    post { if (gen == downloadGen) _state.update { s -> s.copy(update = s.update.copy(progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f)) } }
                }, { gen == downloadGen })
            }
            post {
                if (gen != downloadGen) return@post
                val err = r.exceptionOrNull()?.let { "Download failed: ${it.message ?: it.javaClass.simpleName}" }
                    ?: if (!dest.exists()) "Download failed" else verifyApk?.invoke(dest, info)
                if (err != null) {
                    dest.delete()
                    _state.update { it.copy(update = it.update.copy(progress = null, ready = null)) }
                    showMessage(err)
                } else {
                    _state.update { it.copy(update = it.update.copy(progress = null, ready = dest)) }
                    onInstallReady?.invoke(dest)
                }
            }
        }
    }

    fun installUpdate() { _state.value.update.ready?.let { onInstallReady?.invoke(it) } }

    fun cancelUpdateDownload() {
        downloadGen++
        _state.update { it.copy(update = it.update.copy(progress = null)) }
    }

    /** Closes the update dialog; [skip] stops the automatic check from offering this version again. */
    fun dismissUpdate(skip: Boolean = false) {
        val v = _state.value.update.available?.version
        if (skip && v != null) patchSettings { it.copy(skippedVersion = v) }
        if (_state.value.update.progress != null) downloadGen++
        _state.update { it.copy(update = UpdateUi()) }
    }


    // ---- online games ------------------------------------------------------------------------------------------

    private var conn: Connection? = null
    private var lobby: Connection? = null
    private var seat: Seat? = null
    private var connGen = 0
    private var retries = 0

    /** Create a game and wait for a friend to join with the code. */
    fun onlineCreate(color: String, clock: ClockChoice) {
        val api = onlineApi ?: return showMessage("Online play is not available in this build")
        if (_state.value.online != null) return
        beginOnline(OnlineUi(OnlinePhase.CONNECTING, clockKey = clock.key))
        val gen = connGen
        background {
            val r = runCatching { api.create(color, clock.key) }
            post {
                if (gen != connGen) return@post
                r.onSuccess { enterOnline(it) }.onFailure { failOnline("Could not create the game: ${it.message}") }
            }
        }
    }

    /** Join a friend's game by its code. */
    fun onlineJoin(code: String) {
        val api = onlineApi ?: return showMessage("Online play is not available in this build")
        if (_state.value.online != null) return
        beginOnline(OnlineUi(OnlinePhase.CONNECTING, code = code.trim().uppercase()))
        val gen = connGen
        background {
            val r = runCatching { api.join(code.trim().uppercase()) }
            post {
                if (gen != connGen) return@post
                r.onSuccess { enterOnline(it) }.onFailure { failOnline(it.message ?: "Could not join the game") }
            }
        }
    }

    /** Pair with whoever else is looking for a game with the same clock. */
    fun onlineQuickMatch(clock: ClockChoice) {
        val api = onlineApi ?: return showMessage("Online play is not available in this build")
        if (_state.value.online != null) return
        beginOnline(OnlineUi(OnlinePhase.SEARCHING, clockKey = clock.key))
        val gen = connGen
        lobby = api.connectLobby(clock.key, object : ConnectionListener {
            override fun onOpen() {}
            override fun onMessage(text: String) = post {
                if (gen != connGen) return@post
                when (val m = Protocol.parse(text)) {
                    is ServerMessage.Matched -> { lobby = null; enterOnline(m.seat) }
                    ServerMessage.NoMatch -> failOnline("Nobody else was looking for a game. Try again, or invite a friend.")
                    else -> {}
                }
            }
            override fun onClosed(httpStatus: Int?, reason: String) = post {
                if (gen != connGen || lobby == null) return@post
                failOnline(if (httpStatus == 426) "Please update Chess Scan to play online" else "Could not reach the game server")
            }
        })
    }

    /** Picks up a game that was in progress when the app was closed. */
    fun restoreOnline() {
        val saved = sessionStore.load() ?: return
        if (onlineApi == null || _state.value.online != null) return
        beginOnline(OnlineUi(OnlinePhase.CONNECTING, code = saved.code))
        enterOnline(saved)
    }

    private fun beginOnline(o: OnlineUi) {
        engine?.stop(); requestId++
        connGen++
        _state.update {
            it.copy(
                online = o, game = Game.new(), learn = null, train = null, vsEngine = null, editor = null, scan = null, analysis = null, thinking = false,
                problems = emptyList(), result = null, selected = null, targets = emptySet(), promotion = null,
            )
        }
    }

    private fun failOnline(msg: String) {
        lobby?.close(); lobby = null; conn?.close(); conn = null; connGen++
        sessionStore.save(null); seat = null
        _state.update { it.copy(online = null, message = msg) }
        refresh()
    }

    private fun enterOnline(s: Seat) {
        seat = s; retries = 0
        sessionStore.save(s)
        _state.update {
            it.copy(flipped = !s.white, online = (it.online ?: OnlineUi(OnlinePhase.CONNECTING)).copy(code = s.code, youWhite = s.white, link = onlineApi?.inviteLink(s.code)))
        }
        connectGame()
    }

    private fun connectGame() {
        val api = onlineApi ?: return
        val s = seat ?: return
        val gen = ++connGen
        conn?.close()
        conn = api.connectGame(s, object : ConnectionListener {
            override fun onOpen() = post { if (gen == connGen) { retries = 0; _state.update { st -> st.copy(online = st.online?.copy(connected = true)) } } }
            override fun onMessage(text: String) = post { if (gen == connGen) onServerMessage(Protocol.parse(text)) }
            override fun onClosed(httpStatus: Int?, reason: String) = post { if (gen == connGen) onConnectionLost(httpStatus) }
        })
    }

    private fun onConnectionLost(httpStatus: Int?) {
        conn = null
        val o = _state.value.online ?: return
        _state.update { it.copy(online = o.copy(connected = false)) }
        when (httpStatus) {
            404, 403 -> { if (o.phase == OnlinePhase.FINISHED) return; failOnline("That game has ended or is no longer available") }
            426 -> failOnline("Please update Chess Scan to play online")
            else -> {
                if (o.phase == OnlinePhase.FINISHED) return
                val gen = connGen
                val delay = minOf(15_000L, 1_000L shl minOf(retries++, 4))
                scheduler(delay) { post { if (gen == connGen && conn == null && _state.value.online != null) connectGame() } }
            }
        }
    }

    private fun onServerMessage(m: ServerMessage?) {
        when (m) {
            is ServerMessage.Error -> showMessage(m.msg)
            is ServerMessage.State -> applyServerState(m.s)
            ServerMessage.HintOk -> runOnlineHint()
            else -> {}
        }
    }

    private fun applyServerState(st: ServerState) {
        val o = _state.value.online ?: return
        var g = Game.new()
        for (u in st.moves) {
            val mv = g.position.parseUci(u) ?: run { failOnline("The game went out of sync"); return }
            g = g.play(mv)
        }
        val phase = when (st.status) { "waiting" -> OnlinePhase.WAITING; "active" -> OnlinePhase.PLAYING; else -> OnlinePhase.FINISHED }
        _state.update {
            it.copy(
                game = g, selected = null, targets = emptySet(), promotion = null,
                result = st.result?.let { r -> onlineResultText(r, st.white) },
                online = o.copy(
                    phase = phase, code = st.code, youWhite = st.white, clock = st.clock, clockKey = o.clockKey,
                    remainingWhiteMs = st.remainingWhiteMs, remainingBlackMs = st.remainingBlackMs,
                    receivedAtMs = elapsed(), moverUsedMs = (st.serverNowMs - st.turnSinceMs).coerceAtLeast(0),
                    connected = true, opponentConnected = st.opponentConnected,
                    drawOfferedByYou = st.drawOfferedByWhite?.let { w -> w == st.white }, result = st.result,
                    hintsHave = st.hintsHave, hintsOpponentHas = st.hintsOpponentHas, giftsLeft = st.giftsLeft,
                    hint = if (st.moves.size == it.game.moves.size) o.hint else null,
                ),
            )
        }
        if (phase == OnlinePhase.FINISHED) sessionStore.save(null)
    }

    private fun onlineMove(m: Move) {
        val s = _state.value
        val o = s.online ?: return
        if (!o.active || s.position.whiteToMove != o.youWhite) return
        // Show the move at once; the server's reply replaces the board with the truth (and corrects it if the move was refused).
        _state.update { it.copy(game = it.game.play(m), selected = null, targets = emptySet(), promotion = null, online = o.copy(hint = null)) }
        conn?.send(Protocol.move(m.uci))
    }

    fun nowMs(): Long = elapsed()

    /** Give the opponent one engine hint to use whenever they like (a few per game). */
    fun onlineGiftHint() { conn?.send(Protocol.simple("gift")) }
    /** Spend a hint the opponent gave you: the server checks it is your turn, then your own engine looks at the position. */
    fun onlineUseHint() { if (_state.value.online?.hintBusy != true) conn?.send(Protocol.simple("usehint")) }

    private fun runOnlineHint() {
        val s = _state.value
        val o = s.online ?: return
        val pos = s.position
        _state.update { it.copy(online = o.copy(hintBusy = true)) }
        trainSearch(pos.toFen(), 1, 1500) { a ->
            val m = a?.lines?.firstOrNull()?.moves?.firstOrNull()?.let { pos.parseUci(it) }
            _state.update { cur ->
                val on = cur.online ?: return@update cur
                cur.copy(online = on.copy(hintBusy = false, hint = if (cur.position == pos) m else on.hint))
            }
            if (m == null) showMessage("The engine is not available, so the hint could not be shown")
        }
    }

    fun onlineResign() { conn?.send(Protocol.simple("resign")) }
    fun onlineOfferDraw() { conn?.send(Protocol.simple("draw")) }
    fun onlineAcceptDraw() { conn?.send(Protocol.simple("accept")) }
    fun onlineDeclineDraw() { conn?.send(Protocol.simple("decline")) }

    /** Leave the online screen. After a finished game the position stays for analysis; a game waiting for its opponent is cancelled. */
    fun onlineLeave() {
        val o = _state.value.online ?: return
        if (o.phase == OnlinePhase.PLAYING) return   // resign first: leaving would strand the opponent
        lobby?.close(); lobby = null; conn?.close(); conn = null; connGen++
        sessionStore.save(null); seat = null
        val keep = o.phase == OnlinePhase.FINISHED
        _state.update { it.copy(online = null, result = null, game = if (keep) it.game else Game.new(), flipped = if (keep) it.flipped else false) }
        refresh()
    }

    // ---- settings ---------------------------------------------------------------------------------------------

    fun updateSettings(s: Settings) {
        settingsStore.save(s)
        val engineKey = { x: Settings -> listOf(x.thinkSeconds, x.opponentElo, x.showHints, x.lines) }
        val changed = engineKey(_state.value.settings) != engineKey(s)   // only engine-related settings restart the analysis
        _state.update { it.copy(settings = s) }
        if (changed) refresh()
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }
    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    // ---- position editor -----------------------------------------------------------------------------------------

    fun openEditor() {
        val s = _state.value
        if (s.online != null) return
        val p = s.position
        _state.update {
            it.copy(
                editor = EditorState(p.board.toList(), p.whiteToMove, p.castling, epFileOf(p.ep), flipped = it.flipped).validated(),
                selected = null, targets = emptySet(), promotion = null, learn = null, train = null,
            )
        }
        engine?.stop()
    }

    /** Opens the editor with a recognised board. [suspect] marks squares to double-check. */
    fun openEditorWith(board: List<Int>, whiteToMove: Boolean, suspect: Set<Int>, flipped: Boolean = false) {
        if (_state.value.online != null) return
        val probe = Position(board.toIntArray(), whiteToMove, 0, -1)
        _state.update {
            it.copy(
                editor = EditorState(
                    board, whiteToMove, PositionValidator.possibleCastling(probe), -1,
                    flipped = flipped, fromPhoto = true, suspect = suspect,
                ).validated(),
                scan = null, selected = null, targets = emptySet(), promotion = null, learn = null, train = null,
            )
        }
        engine?.stop()
    }

    private fun epFileOf(ep: Int) = if (ep >= 0) file(ep) else -1

    private fun EditorState.toPosition(): Position {
        val probe = Position(board.toIntArray(), whiteToMove, 0, -1)
        val castling = castling and PositionValidator.possibleCastling(probe)
        val ep = if (epFile in 0..7) square(epFile, if (whiteToMove) 5 else 2) else -1
        return PositionValidator.sanitized(Position(board.toIntArray(), whiteToMove, castling, ep))
    }

    private fun EditorState.validated(): EditorState = copy(errors = PositionValidator.validate(toPosition()))

    private fun editor(f: (EditorState) -> EditorState) = _state.update { s -> s.editor?.let { s.copy(editor = f(it).validated()) } ?: s }

    fun editorSelectTool(tool: Int) = editor { it.copy(tool = if (it.tool == tool) -1 else tool, moveFrom = -1) }

    fun editorTap(sq: Int) = editor { e ->
        if (e.tool >= 0) e.copy(board = e.board.toMutableList().also { it[sq] = if (it[sq] == e.tool) EMPTY else e.tool }, suspect = e.suspect - sq, moveFrom = -1)
        else if (e.moveFrom < 0) { if (e.board[sq] != EMPTY) e.copy(moveFrom = sq) else e }
        else if (sq == e.moveFrom) e.copy(moveFrom = -1)
        else e.copy(board = e.board.toMutableList().also { it[sq] = it[e.moveFrom]; it[e.moveFrom] = EMPTY }, suspect = e.suspect - sq - e.moveFrom, moveFrom = -1)
    }

    fun editorSetTurn(white: Boolean) = editor { it.copy(whiteToMove = white, epFile = -1) }
    fun editorToggleCastle(bit: Int) = editor { it.copy(castling = it.castling xor bit) }
    fun editorSetEp(file: Int) = editor { it.copy(epFile = if (it.epFile == file) -1 else file) }
    fun editorClear() = editor { it.copy(board = List(64) { EMPTY }, castling = 0, epFile = -1, suspect = emptySet()) }
    fun editorStartPosition() = editor {
        val p = Position.start
        it.copy(board = p.board.toList(), whiteToMove = true, castling = p.castling, epFile = -1, suspect = emptySet())
    }
    fun editorFlip() = editor { it.copy(flipped = !it.flipped) }
    fun editorCancel() { _state.update { it.copy(editor = null) }; refresh() }

    /** Commits the edited position if valid. Returns true on success. */
    fun editorApply(): Boolean {
        val e = _state.value.editor ?: return false
        val errors = PositionValidator.validate(e.toPosition())
        if (errors.isNotEmpty()) { _state.update { it.copy(editor = e.copy(errors = errors)) }; return false }
        val pos = e.toPosition()
        if (e.fromPhoto) onPhotoBoardConfirmed?.invoke(pos)
        _state.update { it.copy(game = Game.from(pos), editor = null, vsEngine = null, learn = null, train = null, flipped = e.flipped, selected = null, targets = emptySet()) }
        refresh()
        return true
    }

    /** The editor's current position (for sampling / tests). */
    fun editorPosition(): Position? = _state.value.editor?.toPosition()

    fun openScan() { if (_state.value.online != null) return; engine?.stop(); _state.update { it.copy(scan = ScanUi(), selected = null, targets = emptySet()) } }
    fun closeScan() { _state.update { it.copy(scan = null) }; refresh() }
    fun setScan(scan: ScanUi?) = _state.update { it.copy(scan = scan) }
}
