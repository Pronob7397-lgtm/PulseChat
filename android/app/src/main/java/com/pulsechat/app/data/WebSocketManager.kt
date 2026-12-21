package com.pulsechat.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.math.min

class WebSocketManager(
    baseClient: OkHttpClient,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
) {
    private val wsClient: OkHttpClient = baseClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _events = MutableSharedFlow<WsEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<WsEvent> = _events.asSharedFlow()

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var targetServerUrl: String? = null

    @Volatile
    private var targetToken: String? = null

    @Volatile
    private var intentionallyClosed: Boolean = true

    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null
    private var appPingJob: Job? = null

    fun connect(serverUrl: String, token: String) {
        val normalized = PreferencesStore.normalizeServerUrl(serverUrl)
        if (!intentionallyClosed &&
            targetServerUrl == normalized &&
            targetToken == token &&
            activeWebSocket != null
        ) {
            return
        }

        intentionallyClosed = false
        targetServerUrl = normalized
        targetToken = token
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(normalized, token)
    }

    fun disconnect() {
        intentionallyClosed = true
        targetServerUrl = null
        targetToken = null
        reconnectJob?.cancel()
        reconnectJob = null
        appPingJob?.cancel()
        appPingJob = null
        activeWebSocket?.close(1000, "Client disconnected")
        activeWebSocket = null
        _isConnected.value = false
    }

    fun sendTyping(conversationId: String, isTyping: Boolean) {
        val payload = buildJsonObject {
            put("type", "typing")
            put("conversation_id", conversationId)
            put("is_typing", isTyping)
        }.toString()
        activeWebSocket?.send(payload)
    }

    private fun openSocket(serverUrl: String, token: String) {
        activeWebSocket?.cancel()
        activeWebSocket = null

        val wsBase = when {
            serverUrl.startsWith("https://", ignoreCase = true) ->
                "wss://" + serverUrl.substring(8)
            serverUrl.startsWith("http://", ignoreCase = true) ->
                "ws://" + serverUrl.substring(7)
            else -> "ws://$serverUrl"
        }

        val encodedToken = URLEncoder.encode(token, StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("$wsBase/ws?token=$encodedToken")
            .build()

        val socket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (webSocket !== activeWebSocket) return
                reconnectAttempt = 0
                _isConnected.value = true
                startAppPingLoop(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== activeWebSocket) return
                parseEvent(text)?.let { event ->
                    _events.tryEmit(event)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== activeWebSocket) return
                handleDisconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket !== activeWebSocket) return
                handleDisconnect()
            }
        })
        activeWebSocket = socket
    }

    private fun startAppPingLoop(socket: WebSocket) {
        appPingJob?.cancel()
        appPingJob = scope.launch {
            while (isActive && socket === activeWebSocket && !intentionallyClosed) {
                delay(25_000L)
                if (socket === activeWebSocket && !intentionallyClosed) {
                    socket.send("""{"type":"ping"}""")
                }
            }
        }
    }

    private fun handleDisconnect() {
        appPingJob?.cancel()
        appPingJob = null
        activeWebSocket = null
        _isConnected.value = false

        val url = targetServerUrl
        val token = targetToken
        if (intentionallyClosed || url.isNullOrBlank() || token.isNullOrBlank()) {
            return
        }

        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val backoffSeconds = min(15, 1 shl reconnectAttempt.coerceAtMost(4))
            reconnectAttempt += 1
            delay(backoffSeconds * 1000L)
            if (!intentionallyClosed && targetServerUrl == url && targetToken == token) {
                openSocket(url, token)
            }
        }
    }

    private fun parseEvent(raw: String): WsEvent? = runCatching {
        val obj = json.parseToJsonElement(raw).jsonObject
        when (obj["type"]?.jsonPrimitive?.content) {
            "connected" -> {
                val userId = obj["user_id"]?.jsonPrimitive?.content ?: return null
                val onlineIds = obj["online_user_ids"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.content }
                    .orEmpty()
                WsEvent.Connected(userId = userId, onlineUserIds = onlineIds)
            }

            "presence" -> {
                val userId = obj["user_id"]?.jsonPrimitive?.content ?: return null
                val online = obj["online"]?.jsonPrimitive?.booleanOrNull ?: false
                val lastSeen = obj["last_seen"]?.jsonPrimitive?.longOrNull ?: 0L
                WsEvent.Presence(userId = userId, online = online, lastSeen = lastSeen)
            }

            "message_new" -> {
                val msgElement = obj["message"] ?: return null
                val msg = json.decodeFromJsonElement<MessageDto>(msgElement)
                val convId = obj["conversation_id"]?.jsonPrimitive?.content ?: msg.conversationId
                WsEvent.MessageNew(message = msg, conversationId = convId)
            }

            "message_deleted" -> {
                val messageId = obj["message_id"]?.jsonPrimitive?.content ?: return null
                val convId = obj["conversation_id"]?.jsonPrimitive?.content ?: return null
                WsEvent.MessageDeleted(messageId = messageId, conversationId = convId)
            }

            "typing" -> {
                val convId = obj["conversation_id"]?.jsonPrimitive?.content ?: return null
                val userId = obj["user_id"]?.jsonPrimitive?.content ?: return null
                val isTyping = obj["is_typing"]?.jsonPrimitive?.booleanOrNull ?: false
                WsEvent.Typing(conversationId = convId, userId = userId, isTyping = isTyping)
            }

            "read_receipt" -> {
                val convId = obj["conversation_id"]?.jsonPrimitive?.content ?: return null
                val userId = obj["user_id"]?.jsonPrimitive?.content ?: return null
                val readAt = obj["read_at"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                WsEvent.ReadReceipt(conversationId = convId, userId = userId, readAt = readAt)
            }

            else -> null
        }
    }.getOrNull()
}
