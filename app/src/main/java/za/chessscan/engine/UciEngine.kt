package za.chessscan.engine

import java.util.TreeMap

/**
 * Drives a UCI engine: runs one search at a time, and when a new search is requested while another is running it
 * sends `stop`, waits for that search's `bestmove`, and only then starts the new one — so stale output is never
 * mixed into the new analysis.
 */
class UciEngine(
    private val transport: UciTransport,
    private val threads: Int = 2,
    private val hashMb: Int = 64,
    private val minEmitIntervalMs: Long = 100,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Phase { NEW, WAIT_UCIOK, WAIT_READYOK, IDLE, SEARCHING, STOPPING, FAILED, CLOSED }

    private class Active(val req: SearchRequest, val listener: SearchListener) {
        val lines = TreeMap<Int, PvLine>()
        var depth = 0
        var nps = 0L
        var lastEmit = 0L
    }

    private val lock = Any()
    private var phase = Phase.NEW
    private var active: Active? = null
    private var pending: Pair<SearchRequest, SearchListener>? = null
    private val applied = HashMap<String, String>()
    private var failureListener: ((String) -> Unit)? = null
    private var readyListener: (() -> Unit)? = null

    val currentPhase: Phase get() = synchronized(lock) { phase }
    var engineName: String = ""
        private set
    /** Elo range from `option name UCI_Elo ... min X max Y`, if the engine reported one. */
    var eloRange: IntRange? = null
        private set

    fun onFailure(l: (String) -> Unit) { failureListener = l }
    fun onReady(l: () -> Unit) { readyListener = l }

    fun start() {
        synchronized(lock) {
            check(phase == Phase.NEW) { "already started" }
            phase = Phase.WAIT_UCIOK
        }
        transport.setListener { line -> handle(line) }
        transport.start()
        transport.send("uci")
    }

    fun search(req: SearchRequest, listener: SearchListener) {
        val toSend = ArrayList<String>()
        synchronized(lock) {
            when (phase) {
                Phase.FAILED, Phase.CLOSED -> return
                Phase.SEARCHING -> { pending = req to listener; phase = Phase.STOPPING; toSend.add("stop") }
                Phase.IDLE -> { pending = req to listener; beginPending(toSend) }
                else -> pending = req to listener   // starting up or already stopping
            }
        }
        toSend.forEach(transport::send)
    }

    /** Abandons any running or queued search. */
    fun stop() {
        var send = false
        synchronized(lock) {
            pending = null
            if (phase == Phase.SEARCHING) { phase = Phase.STOPPING; send = true }
        }
        if (send) transport.send("stop")
    }

    fun close() {
        synchronized(lock) {
            if (phase == Phase.CLOSED) return
            phase = Phase.CLOSED
            pending = null
        }
        runCatching { transport.send("quit") }
        transport.close()
    }

    // ---- internals -----------------------------------------------------------------------------------------------

    private fun beginPending(out: MutableList<String>) {
        val (req, listener) = pending ?: return
        pending = null
        fun opt(name: String, value: String) {
            if (applied[name] != value) { applied[name] = value; out.add("setoption name $name value $value") }
        }
        opt("MultiPV", req.multiPv.toString())
        if (req.limitElo != null) {
            opt("UCI_LimitStrength", "true")
            opt("UCI_Elo", req.limitElo.coerceIn(eloRange ?: 1320..3190).toString())
        } else opt("UCI_LimitStrength", "false")
        out.add("position fen ${req.fen}")
        out.add(
            when {
                req.movetimeMs != null -> "go movetime ${req.movetimeMs}"
                req.depth != null -> "go depth ${req.depth}"
                else -> "go infinite"
            }
        )
        active = Active(req, listener)
        phase = Phase.SEARCHING
    }

    private fun handle(line: String?) {
        if (line == null) {
            val was: Phase
            synchronized(lock) { was = phase; if (phase != Phase.CLOSED) phase = Phase.FAILED }
            if (was != Phase.CLOSED) failureListener?.invoke("Engine stopped unexpectedly")
            return
        }
        val toSend = ArrayList<String>()
        var emit: (() -> Unit)? = null
        var becameReady = false
        synchronized(lock) {
            when {
                line.startsWith("id name ") -> engineName = line.removePrefix("id name ").trim()
                line.startsWith("option name UCI_Elo ") -> {
                    val min = Regex("min (\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull()
                    val max = Regex("max (\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull()
                    if (min != null && max != null) eloRange = min..max
                }
                line == "uciok" && phase == Phase.WAIT_UCIOK -> {
                    toSend.add("setoption name Threads value $threads")
                    toSend.add("setoption name Hash value $hashMb")
                    toSend.add("isready")
                    phase = Phase.WAIT_READYOK
                }
                line == "readyok" && phase == Phase.WAIT_READYOK -> {
                    phase = Phase.IDLE
                    becameReady = true
                    if (pending != null) beginPending(toSend)
                }
                line.startsWith("info ") && phase == Phase.SEARCHING -> {
                    val a = active
                    val info = UciParser.parseInfo(line)
                    if (a != null && info != null && !info.score.lowerBound && !info.score.upperBound) {
                        a.lines[info.multipv] = PvLine(info.multipv, info.depth, info.score.toWhite(a.req.whiteToMove), info.pv)
                        a.depth = maxOf(a.depth, info.depth)
                        if (info.nps > 0) a.nps = info.nps
                        val now = clock()
                        if (now - a.lastEmit >= minEmitIntervalMs) {
                            a.lastEmit = now
                            val snap = snapshot(a, false)
                            emit = { a.listener.onUpdate(snap) }
                        }
                    }
                }
                line.startsWith("bestmove") && (phase == Phase.SEARCHING || phase == Phase.STOPPING) -> {
                    val a = active
                    val wasSearching = phase == Phase.SEARCHING
                    active = null
                    phase = Phase.IDLE
                    if (wasSearching && a != null) {
                        val snap = snapshot(a, true)
                        val best = UciParser.parseBestMove(line)
                        emit = { a.listener.onBestMove(best, snap) }
                    }
                    if (pending != null) beginPending(toSend)
                }
            }
        }
        toSend.forEach(transport::send)
        emit?.invoke()
        if (becameReady) readyListener?.invoke()
    }

    private fun snapshot(a: Active, finished: Boolean) =
        Analysis(a.req.id, a.req.fen, a.req.whiteToMove, a.depth, a.lines.values.toList(), a.nps, finished)
}
