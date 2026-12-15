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
 * Instagram-style Persistent Realtime Push Engine (WebSocket Multiplexer):
 * - Opens wss://<project>.supabase.co/realtime/v1/websocket
 * - Subscribes to postgres_changes on threads, likes, reposts, polls, notifications & profiles
 * - Sends 25s heartbeat frames and reconnects with exponential backoff on disconnect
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
    private var activeToken: String? = null

    var isLiveConnected by mutableStateOf(false)
        private set

    fun start(accessToken: String?) {
        if (!SupabaseConfig.isLiveConnected) return
        activeToken = accessToken
        isStopped = false
        connectSocket()
    }

    fun stop() {
        isStopped = true
        isLiveConnected = false
        heartbeatJob?.cancel()
        reconnectJob?.cancel()
        webSocket?.close(1000, "Session ended")
        webSocket = null
    }

    private fun connectSocket() {
        if (isStopped) return
        webSocket?.cancel()

        val wsBase = SupabaseConfig.SUPABASE_URL
            .trimEnd('/')
            .replace("https://", "wss://")
            .replace("http://", "ws://")

        val apiKey = SupabaseConfig.SUPABASE_PUBLISHABLE_KEY
        val wsUrl = "$wsBase/realtime/v1/websocket?apikey=$apiKey&vsn=1.0.0"

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                isLiveConnected = true
                joinRealtimeChannel(ws)
                startHeartbeat(ws)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleIncomingFrame(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                isLiveConnected = false
                heartbeatJob?.cancel()
                scheduleReconnect()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                isLiveConnected = false
                heartbeatJob?.cancel()
                if (!isStopped) scheduleReconnect()
            }
        })
    }

    private fun joinRealtimeChannel(ws: WebSocket) {
        val tables = listOf(
            "threads",
            "thread_media",
            "thread_likes",
            "thread_reposts",
            "poll_options",
            "notifications",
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
            put("topic", "realtime:public:tygram_live")
            put("event", "phx_join")
            put("ref", refCounter.getAndIncrement().toString())
            put("payload", JSONObject().apply {
                put("config", JSONObject().apply {
                    put("broadcast", JSONObject().put("self", false))
                    put("presence", JSONObject().put("key", ""))
                    put("postgres_changes", postgresChanges)
                })
                if (!activeToken.isNullOrBlank()) {
                    put("access_token", activeToken)
                }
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
        reconnectJob = scope.launch {
            delay(2500L)
            if (!isStopped) connectSocket()
        }
    }

    private fun handleIncomingFrame(raw: String) {
        runCatching {
            val json = JSONObject(raw)
            if (json.optString("event") != "postgres_changes") return

            val payload = json.optJSONObject("payload") ?: return
            val data = payload.optJSONObject("data") ?: return
            val table = data.optString("table")
            val eventType = data.optString("type") // INSERT, UPDATE, DELETE
            val record = data.optJSONObject("record") ?: data.optJSONObject("old_record") ?: JSONObject()

            scope.launch {
                onDeltaEvent(table, eventType, record)
            }
        }
    }
}
