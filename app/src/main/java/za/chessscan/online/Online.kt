package za.chessscan.online

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Wire protocol version spoken with the game server. */
const val PROTOCOL = 1

/** Time controls offered: key as the server knows it, label for the user. */
enum class ClockChoice(val key: String, val label: String) {
    NONE("none", "No clock"), BLITZ3("3+2", "3 + 2"), BLITZ5("5+0", "5 min"), RAPID10("10+0", "10 min"), RAPID15("15+10", "15 + 10"),
}

data class ClockSpec(val baseMs: Long, val incMs: Long)

/** A seat in a game: [secret] proves who you are when you (re)connect. */
data class Seat(val code: String, val secret: String, val white: Boolean, val clockKey: String)

data class GameResult(val winnerWhite: Boolean?, val reason: String)

/** What the server says about a game (always the full picture, so a reconnect needs nothing else). */
data class ServerState(
    val code: String,
    val white: Boolean,
    val status: String,           // waiting / active / finished
    val moves: List<String>,      // UCI
    val clock: ClockSpec?,
    val remainingWhiteMs: Long,
    val remainingBlackMs: Long,
    val turnSinceMs: Long,        // server time when the side to move started
    val serverNowMs: Long,
    val drawOfferedByWhite: Boolean?,
    val result: GameResult?,
    val opponentConnected: Boolean,
    /** Engine hints: how many you hold (gifted by the opponent), how many the opponent holds, how many more you may give. */
    val hintsHave: Int = 0,
    val hintsOpponentHas: Int = 0,
    val giftsLeft: Int = 0,
)

sealed interface ServerMessage {
    data class State(val s: ServerState) : ServerMessage
    data class Error(val msg: String) : ServerMessage
    data class Matched(val seat: Seat) : ServerMessage
    data object NoMatch : ServerMessage
    /** The server accepted a request to spend a gifted hint: look at the position with your own engine now. */
    data object HintOk : ServerMessage
}

object Protocol {
    fun parse(text: String): ServerMessage? = try {
        val o = JSONObject(text)
        when (o.optString("t")) {
            "state" -> {
                val clock = o.optJSONObject("clock")?.let { ClockSpec(it.getLong("base"), it.getLong("inc")) }
                val rem = o.getJSONObject("remaining")
                val moves = o.getJSONArray("moves").let { a -> List(a.length()) { a.getString(it) } }
                val result = o.optJSONObject("result")?.let {
                    GameResult(when (it.optString("winner")) { "w" -> true; "b" -> false; else -> null }, it.getString("reason"))
                }
                ServerMessage.State(ServerState(
                    o.getString("code"), o.getString("you") == "w", o.getString("status"), moves, clock,
                    rem.getLong("w"), rem.getLong("b"), o.getLong("turnSince"), o.getLong("serverNow"),
                    when (o.optString("drawOffer")) { "w" -> true; "b" -> false; else -> null }, result, o.optBoolean("opponentConnected"),
                    o.optJSONObject("hints")?.optInt("have") ?: 0, o.optJSONObject("hints")?.optInt("opponentHas") ?: 0, o.optJSONObject("hints")?.optInt("canGive") ?: 0,
                ))
            }
            "error" -> ServerMessage.Error(o.optString("msg", "Error"))
            "matched" -> ServerMessage.Matched(Seat(o.getString("code"), o.getString("secret"), o.getString("color") == "w", o.optString("clock", "none")))
            "nomatch" -> ServerMessage.NoMatch
            "hintok" -> ServerMessage.HintOk
            else -> null
        }
    } catch (e: Exception) { null }

    fun move(uci: String) = JSONObject().put("t", "move").put("uci", uci).toString()
    fun simple(t: String) = JSONObject().put("t", t).toString()
}

interface Connection { fun send(text: String); fun close() }

interface ConnectionListener {
    fun onOpen()
    fun onMessage(text: String)
    /** The socket ended. [httpStatus] is set when the server refused the connection (404 = game gone, 403 = not your seat, 426 = old app). */
    fun onClosed(httpStatus: Int?, reason: String)
}

/** Talks to the game server. Calls that return are blocking; run them off the main thread. */
interface OnlineApi {
    @Throws(IOException::class) fun create(color: String, clockKey: String): Seat
    @Throws(IOException::class) fun join(code: String): Seat
    fun connectGame(seat: Seat, listener: ConnectionListener): Connection
    fun connectLobby(clockKey: String, listener: ConnectionListener): Connection
    /** Link to put in an invitation, or null when there is none. */
    fun inviteLink(code: String): String?
}

class HttpOnlineApi(private val baseUrl: String = DEFAULT_SERVER) : OnlineApi {
    private val client = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).build()

    private fun post(path: String, body: JSONObject): JSONObject {
        val c = URL(baseUrl + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15_000; c.readTimeout = 20_000
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            val o = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (code !in 200..299) throw IOException(o.optString("error", "The game server answered $code"))
            return o
        } finally { c.disconnect() }
    }

    private fun seat(o: JSONObject) = Seat(o.getString("code"), o.getString("secret"), o.getString("color") == "w", o.optString("clock", "none"))

    override fun create(color: String, clockKey: String) = seat(post("/api/create", JSONObject().put("color", color).put("clock", clockKey)))
    override fun join(code: String) = seat(post("/api/join", JSONObject().put("code", code)))
    override fun inviteLink(code: String) = "$baseUrl/j/$code"

    /** [seatSecret] goes in the Sec-WebSocket-Protocol header (not the URL) so it never lands in a log. */
    private fun open(url: String, seatSecret: String?, listener: ConnectionListener): Connection {
        val req = Request.Builder().url(url).apply { if (seatSecret != null) header("Sec-WebSocket-Protocol", "seat.$seatSecret") }.build()
        val ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen()
            override fun onMessage(webSocket: WebSocket, text: String) = listener.onMessage(text)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = listener.onClosed(null, reason)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = listener.onClosed(response?.code, t.message ?: "connection failed")
        })
        return object : Connection {
            override fun send(text: String) { ws.send(text) }
            override fun close() { ws.close(1000, "bye") }
        }
    }

    private val ws get() = baseUrl.replaceFirst("http", "ws")
    override fun connectGame(seat: Seat, listener: ConnectionListener) = open("$ws/ws/${seat.code}?v=$PROTOCOL", seat.secret, listener)
    override fun connectLobby(clockKey: String, listener: ConnectionListener) = open("$ws/ws/lobby?v=$PROTOCOL&clock=${URLEncoder.encode(clockKey, "UTF-8")}", null, listener)

    companion object { const val DEFAULT_SERVER = "https://chess.annandale.me" }
}
