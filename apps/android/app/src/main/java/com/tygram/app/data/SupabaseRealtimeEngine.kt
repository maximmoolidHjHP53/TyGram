package com.tygram.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent Realtime engine (Phoenix v1 protocol over WebSocket):
 * - Subscribes to postgres_changes on live social tables
 * - Heartbeats every 25s
 * - Reconnects with exponential backoff (1s up to 30s)
 * - Pushes refreshed access tokens to the open socket and uses the latest token on reconnect
 * - Ignores callbacks from sockets that were replaced, so only one socket is ever live
 */
class SupabaseRealtimeEngine(
    private val onDeltaEvent: suspend (table: String, eventType: String, record: JSONObject) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private val refCounter = AtomicInteger(1)
    private var isStopped = false
    private var reconnectAttempt = 0
    private var generation = 0

    @Volatile private var activeToken: String? = null

    /** Set by the repository. Returns a fresh access token before a reconnect. */
    var tokenProvider: (suspend () -> String?)? = null

    var isLiveConnected by mutableStateOf(false)
        private set

    fun start(accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected) return
        activeToken = accessToken
        isStopped = false
        reconnectAttempt = 0
        connectSocket()
    }

    fun stop() {
        isStopped = true
        isLiveConnected = false
        heartbeatJob?.cancel()
        reconnectJob?.cancel()
        generation++
        webSocket?.close(1000, "Session ended")
        webSocket = null
    }

    /** Called after a session refresh. Sends the new JWT over the open socket and keeps it for reconnects. */
    fun updateAccessToken(token: String?) {
        if (token.isNullOrBlank()) return
        activeToken = token
        val ws = webSocket ?: return
        if (!isLiveConnected) return
        val msg = JSONObject().apply {
            put("topic", TOPIC)
            put("event", "access_token")
            put("payload", JSONObject().put("access_token", token))
            put("ref", refCounter.getAndIncrement().toString())
        }
        ws.send(msg.toString())
    }

    private fun connectSocket() {
        if (isStopped) return
        webSocket?.cancel()
        webSocket = null
        val gen = ++generation

        val wsBase = SupabaseConfig.SUPABASE_URL
            .trimEnd('/')
            .replace("https://", "wss://")
            .replace("http://", "ws://")
        val apiKey = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY
        val wsUrl = "$wsBase/realtime/v1/websocket?apikey=$apiKey&vsn=1.0.0"

        val listener = object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (gen != generation) return
                reconnectAttempt = 0
                isLiveConnected = true
                joinRealtimeChannel(ws)
                startHeartbeat(ws)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (gen != generation) return
                handleIncomingFrame(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (gen != generation) return
                handleDrop()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (gen != generation) return
                handleDrop()
            }
        }

        webSocket = client.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
    }

    private fun handleDrop() {
        isLiveConnected = false
        heartbeatJob?.cancel()
        if (!isStopped) scheduleReconnect()
    }

    private fun joinRealtimeChannel(ws: WebSocket) {
        val tables = listOf(
            "threads",
            "thread_media",
            "thread_likes",
            "thread_reposts",
            "thread_polls",
            "poll_options",
            "notifications",
            "follows",
            "profiles"
        )

        val postgresChanges = JSONArray()
        tables.forEach { tbl ->
            postgresChanges.put(JSONObject().apply {
                put("event", "*")
                put("schema", "public")
                put("table", tbl)
            })
        }

        val joinPayload = JSONObject().apply {
            put("topic", TOPIC)
            put("event", "phx_join")
            put("ref", refCounter.getAndIncrement().toString())
            put("payload", JSONObject().apply {
                put("config", JSONObject().apply {
                    put("broadcast", JSONObject().put("self", false))
                    put("presence", JSONObject().put("key", ""))
                    put("postgres_changes", postgresChanges)
                })
                activeToken?.takeIf { it.isNotBlank() }?.let { put("access_token", it) }
            })
        }

        ws.send(joinPayload.toString())
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && !isStopped) {
                delay(25_000L)
                val hb = JSONObject().apply {
                    put("topic", "phoenix")
                    put("event", "heartbeat")
                    put("payload", JSONObject())
                    put("ref", refCounter.getAndIncrement().toString())
                }
                ws.send(hb.toString())
            }
        }
    }

    private fun scheduleReconnect() {
        if (isStopped) return
        reconnectJob?.cancel()
        val delayMs = minOf(30_000L, 1_000L shl minOf(reconnectAttempt, 5))
        reconnectAttempt++
        reconnectJob = scope.launch {
            delay(delayMs)
            if (isStopped) return@launch
            tokenProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { activeToken = it }
            connectSocket()
        }
    }

    private fun handleIncomingFrame(raw: String) {
        runCatching {
            val json = JSONObject(raw)
            if (json.optString("event") != "postgres_changes") return

            val payload = json.optJSONObject("payload") ?: return
            val data = payload.optJSONObject("data") ?: return
            val table = data.optString("table")
            val eventType = data.optString("type")
            val record = data.optJSONObject("record") ?: data.optJSONObject("old_record") ?: JSONObject()

            scope.launch {
                onDeltaEvent(table, eventType, record)
            }
        }
    }

    companion object {
        private const val TOPIC = "realtime:public:tygram_live"
    }
}
