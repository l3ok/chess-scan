package za.chessscan

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import za.chessscan.chess.*
import za.chessscan.engine.*

data class Settings(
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

data class VsEngine(val userWhite: Boolean, val elo: Int)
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
) {
    val position: Position get() = game.position
    val engineToMove: Boolean get() = vsEngine != null && position.whiteToMove != vsEngine.userWhite
}

/** Photo-import state; the heavy lifting lives in the vision package, the controller only tracks it. */
data class ScanUi(val busy: Boolean = false, val error: String? = null)

class AppController(
    private val engineFactory: () -> UciEngine?,
    private val settingsStore: SettingsStore = MemorySettings(),
    private val post: (() -> Unit) -> Unit = { it() },
) {
    private val _state = MutableStateFlow(UiState(settings = settingsStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var engine: UciEngine? = null
    /** Called when a board that came from a photo is confirmed in the editor. */
    var onPhotoBoardConfirmed: ((Position) -> Unit)? = null
    private var requestId = 0L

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
        engine?.stop()
        val s = _state.value
        val pos = s.game.position
        val problems = PositionValidator.validate(pos)
        val result = if (problems.isEmpty()) resultText(s.game) else null
        requestId++
        _state.update { it.copy(analysis = null, thinking = false, problems = problems, result = result) }
        if (problems.isNotEmpty() || result != null) return
        val vs = s.vsEngine
        val engineTurn = vs != null && pos.whiteToMove != vs.userWhite
        if (!engineTurn && vs != null && !s.settings.showHints) { ensureEngine(); return }
        val e = ensureEngine() ?: return
        val safe = PositionValidator.sanitized(pos)
        val id = requestId
        _state.update { it.copy(thinking = true) }
        if (engineTurn) {
            val req = SearchRequest(id, safe.toFen(), safe.whiteToMove, multiPv = 1, movetimeMs = 900, limitElo = vs!!.elo)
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
        _state.update { it.copy(game = it.game.play(m), selected = null, targets = emptySet(), promotion = null) }
        refresh()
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
        if (s.game.moves.isEmpty()) return
        var g = s.game.undo()
        val vs = s.vsEngine
        if (vs != null && g.moves.isNotEmpty() && g.position.whiteToMove != vs.userWhite) g = g.undo()
        _state.update { it.copy(game = g, selected = null, targets = emptySet(), promotion = null) }
        refresh()
    }

    fun flipBoard() = _state.update { it.copy(flipped = !it.flipped) }

    /** Changes who moves next. The board becomes a fresh game from this position (earlier moves can't be kept). */
    fun setSideToMove(white: Boolean) {
        val s = _state.value
        if (s.position.whiteToMove == white) return
        val p = PositionValidator.sanitized(s.position.withTurn(white))
        _state.update { it.copy(game = Game.from(p), selected = null, targets = emptySet(), promotion = null) }
        refresh()
    }

    // ---- new game -------------------------------------------------------------------------------------------

    fun newGame(userWhite: Boolean, opening: Opening, playEngine: Boolean, elo: Int) {
        val g = opening.toGame()
        _state.update {
            it.copy(
                game = g, flipped = !userWhite, selected = null, targets = emptySet(), promotion = null, editor = null, scan = null,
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

    // ---- settings ---------------------------------------------------------------------------------------------

    fun updateSettings(s: Settings) {
        settingsStore.save(s)
        val changed = _state.value.settings != s
        _state.update { it.copy(settings = s) }
        if (changed) refresh()
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }
    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    // ---- position editor -----------------------------------------------------------------------------------------

    fun openEditor() {
        val s = _state.value
        val p = s.position
        _state.update {
            it.copy(
                editor = EditorState(p.board.toList(), p.whiteToMove, p.castling, epFileOf(p.ep), flipped = it.flipped).validated(),
                selected = null, targets = emptySet(), promotion = null,
            )
        }
        engine?.stop()
    }

    /** Opens the editor with a recognised board. [suspect] marks squares to double-check. */
    fun openEditorWith(board: List<Int>, whiteToMove: Boolean, suspect: Set<Int>, flipped: Boolean = false) {
        val probe = Position(board.toIntArray(), whiteToMove, 0, -1)
        _state.update {
            it.copy(
                editor = EditorState(
                    board, whiteToMove, PositionValidator.possibleCastling(probe), -1,
                    flipped = flipped, fromPhoto = true, suspect = suspect,
                ).validated(),
                scan = null, selected = null, targets = emptySet(), promotion = null,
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

    fun editorSelectTool(tool: Int) = editor { it.copy(tool = if (it.tool == tool) -1 else tool) }

    fun editorTap(sq: Int) = editor { e ->
        if (e.tool < 0) e
        else e.copy(board = e.board.toMutableList().also { it[sq] = if (it[sq] == e.tool) EMPTY else e.tool }, suspect = e.suspect - sq)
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
        _state.update { it.copy(game = Game.from(pos), editor = null, vsEngine = null, flipped = e.flipped, selected = null, targets = emptySet()) }
        refresh()
        return true
    }

    /** The editor's current position (for sampling / tests). */
    fun editorPosition(): Position? = _state.value.editor?.toPosition()

    fun openScan() { engine?.stop(); _state.update { it.copy(scan = ScanUi(), selected = null, targets = emptySet()) } }
    fun closeScan() { _state.update { it.copy(scan = null) }; refresh() }
    fun setScan(scan: ScanUi?) = _state.update { it.copy(scan = scan) }
}
