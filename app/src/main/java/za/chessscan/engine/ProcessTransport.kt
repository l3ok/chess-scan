package za.chessscan.engine

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/** Runs a UCI engine executable as a child process (stdin/stdout). */
class ProcessTransport(private val command: List<String>) : UciTransport {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var listener: (String?) -> Unit = {}
    @Volatile private var closed = false

    override fun setListener(listener: (String?) -> Unit) { this.listener = listener }

    override fun start() {
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream))
        Thread({
            try {
                BufferedReader(InputStreamReader(p.inputStream)).use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        listener(line)
                    }
                }
            } catch (_: Exception) {
            }
            if (!closed) listener(null)
        }, "uci-reader").apply { isDaemon = true }.start()
    }

    @Synchronized
    override fun send(line: String) {
        val w = writer ?: return
        try {
            w.write(line); w.write("\n"); w.flush()
        } catch (_: Exception) {
        }
    }

    override fun close() {
        closed = true
        runCatching { writer?.close() }
        runCatching { process?.destroy() }
    }
}
