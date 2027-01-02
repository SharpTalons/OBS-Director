package dev.sharptalons.obsdirector.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The control channel: newline-delimited JSON over TCP to the plugin.
 * Reconnects on its own (every 2 s) after a drop while [autoReconnect] is true; at once when the PC
 * closed the connection itself, so OBS closing or opening changes over to who is answering.
 */
class Connection(
    host: String,
    startPort: Int,
    private val deviceId: String,
    private val device: String,
    private val listener: Listener,
    /** the booth's 4-digit PIN, sent with hello when the PC asked for it (0.28) */
    private val pin: String? = null,
    /** a PC this phone has been on: never given up on, tried quietly until it answers or [close] */
    private val keepTrying: Boolean = false,
) {
    interface Listener {
        fun onWelcome(info: JsonObject)
        fun onMessage(msg: JsonObject)
        fun onLost(reason: String)
        /** [code] is the PC's reason, such as "denied", "pin_needed" or "pin_wrong" */
        fun onRejected(message: String, code: String)
        /** OBS is asking someone at the PC to press Allow for this phone. */
        fun onPending(message: String)
        fun onRetry(attempt: Int)
    }

    var autoReconnect = true
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var socket: Socket? = null
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    @Volatile private var closed = false
    /** where the PC is tried: [moveTo] changes it when its beacon comes from another address */
    @Volatile var peerHost: String = host
        private set
    fun moveTo(address: String) { peerHost = address }
    /** OBS's port, or the PC app's while OBS is closed: after each failed try the other is tried */
    @Volatile private var port = startPort

    fun start() {
        job = scope.launch {
            var attempt = 0
            var everConnected = false
            while (isActive && !closed) {
                val result = runOnce()
                if (closed) break
                var atOnce = false
                when (result) {
                    is Result.Rejected -> { listener.onRejected(result.message, result.code); break }
                    is Result.Lost -> {
                        if (result.wasConnected) {
                            everConnected = true
                            atOnce = closedByPc(result.reason)
                            listener.onLost(result.reason)
                        }
                        if (!everConnected && !keepTrying && attempt >= 2) { listener.onRejected(whyUnreachable(result.reason), "unreachable"); break }
                        if (!autoReconnect && everConnected) break
                    }
                }
                port = when (port) {
                    Protocol.CONTROL_PORT -> Protocol.PC_APP_PORT
                    Protocol.PC_APP_PORT -> Protocol.CONTROL_PORT
                    else -> port
                }
                attempt++
                listener.onRetry(attempt)
                if (!atOnce) delay(if (keepTrying && !everConnected) quietPause(attempt) else 2000)
            }
        }
    }

    /** Looking for a known PC: both ports one after the other, then a pause that grows to 10 s. */
    private fun quietPause(attempt: Int): Long =
        if (attempt % 2 == 1) 0 else longArrayOf(2000, 4000, 7000, 10_000)[(attempt / 2 - 1).coerceIn(0, 3)]

    /** What to tell the person when the PC can't be reached at all, by what went wrong. */
    private fun whyUnreachable(reason: String) = when (reason) {
        NO_ANSWER -> "The PC at $peerHost didn't answer. Windows Firewall is most likely blocking OBS or the OBS Director app: on the PC, run the OBS Director installer again and keep \"Allow phones on this network through Windows Firewall\" ticked."
        REFUSED -> "The PC at $peerHost is there, but nothing on it is accepting phones. Open OBS, or the OBS Director app. OBS needs Tools, OBS Director in its menu (the plugin needs OBS 33 or later)."
        SILENT -> "The PC at $peerHost took the connection but didn't reply. Restart OBS, or the OBS Director app, and try again."
        NO_ROUTE -> "This phone can't reach $peerHost. Check the phone is on the same Wi-Fi as the PC, not a guest or mobile network."
        else -> "Couldn't connect to the PC at $peerHost ($reason). Check OBS (with the plugin) or the OBS Director app is open, and the phone is on the same Wi-Fi."
    }

    companion object {
        /** The PC closed the connection itself (a program closing does), rather than going silent. */
        fun closedByPc(reason: String) = reason == CLOSED || reason.contains("reset", ignoreCase = true)

        private const val NO_ANSWER = "no-answer"
        private const val REFUSED = "refused"
        private const val NO_ROUTE = "no-route"
        private const val SILENT = "silent"
        private const val CLOSED = "closed"
    }

    /** how often the PC has said a message was too long for it (it then closes the connection) */
    @Volatile var tooLarge = 0
        private set

    private sealed class Result {
        data class Rejected(val message: String, val code: String) : Result()
        data class Lost(val reason: String, val wasConnected: Boolean) : Result()
    }

    private suspend fun runOnce(): Result = withContext(Dispatchers.IO) {
        var connected = false
        var tcpUp = false
        try {
            val s = Socket()
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(peerHost, port), 4000)
            tcpUp = true
            // Long enough to wait for someone to press Allow in OBS (the plugin gives up at 2 minutes).
            s.soTimeout = 130_000
            socket = s
            out = s.getOutputStream()
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            write(buildJsonObject {
                put("type", "hello"); put("deviceId", deviceId); put("device", device); put("proto", Protocol.VERSION)
                if (pin != null) put("pin", pin)
            })
            while (isActive && !closed) {
                val line = reader.readLine() ?: return@withContext Result.Lost(CLOSED, connected)
                if (line.isBlank()) continue
                val msg = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                when (msg["type"]?.jsonPrimitive?.content) {
                    "welcome" -> { connected = true; s.soTimeout = 6000; listener.onWelcome(msg) }
                    "pending" -> listener.onPending(msg["message"]?.jsonPrimitive?.content ?: "Waiting for someone to press Allow in OBS.")
                    "error" -> if (connected && msg["code"]?.jsonPrimitive?.content == "too_large") {
                        // not a refusal of this phone: whoever sent it hears why, and the link comes back as after any drop
                        tooLarge++
                        pending.values.forEach { it.complete(buildJsonObject { put("ok", false); put("error", "too_large") }) }
                        pending.clear()
                        return@withContext Result.Lost("too_large", true)
                    } else return@withContext Result.Rejected(msg["message"]?.jsonPrimitive?.content ?: "Rejected by the PC",
                        msg["code"]?.jsonPrimitive?.content ?: "")
                    "result" -> {
                        val id = msg["id"]?.jsonPrimitive?.int ?: -1
                        pending.remove(id)?.complete(msg)
                    }
                    else -> listener.onMessage(msg)
                }
            }
            Result.Lost("stopped", connected)
        } catch (e: SocketTimeoutException) {
            Result.Lost(if (connected) "timeout" else if (tcpUp) SILENT else NO_ANSWER, connected)
        } catch (e: ConnectException) {
            // "Connection refused": the PC answered, but nothing is listening on the port.
            Result.Lost(if (e.message?.contains("refused", ignoreCase = true) == true) REFUSED else (e.message ?: "network error"), connected)
        } catch (e: NoRouteToHostException) {
            Result.Lost(NO_ROUTE, connected)
        } catch (e: Exception) {
            Result.Lost(e.message ?: "network error", connected)
        } finally {
            runCatching { socket?.close() }
            socket = null
            out = null
            pending.values.forEach { it.complete(buildJsonObject { put("ok", false); put("error", "disconnected") }) }
            pending.clear()
        }
    }

    @Synchronized
    private fun write(obj: JsonObject): Boolean {
        val o = out ?: return false
        return runCatching {
            o.write((obj.toString() + "\n").toByteArray(Charsets.UTF_8))
            o.flush()
        }.isSuccess
    }

    /** Sends a command and waits up to 5 s for its result. */
    suspend fun command(cmd: String, args: Map<String, JsonElement> = emptyMap()): JsonObject = withContext(Dispatchers.IO) {
        val id = nextId.getAndIncrement()
        val waiter = CompletableDeferred<JsonObject>()
        pending[id] = waiter
        val sent = write(buildJsonObject {
            put("type", "cmd"); put("id", id); put("cmd", cmd); put("args", JsonObject(args))
        })
        if (!sent) {
            pending.remove(id)
            return@withContext buildJsonObject { put("ok", false); put("error", "not_connected") }
        }
        withTimeoutOrNull(5000) { waiter.await() } ?: run {
            pending.remove(id)
            buildJsonObject { put("ok", false); put("error", "timeout") }
        }
    }

    fun ping() {
        scope.launch { write(buildJsonObject { put("type", "ping"); put("t", JsonPrimitive(System.currentTimeMillis())) }) }
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
        job?.cancel()
        scope.cancel()
    }
}

fun JsonObject.ok(): Boolean = this["ok"]?.jsonPrimitive?.content == "true"
fun JsonObject.data(): JsonObject? = runCatching { this["data"]?.jsonObject }.getOrNull()
