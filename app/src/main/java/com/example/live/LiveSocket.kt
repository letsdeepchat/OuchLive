package com.example.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class SocketState { DISCONNECTED, CONNECTING, CONNECTED }

/**
 * The live connection to the server. Reconnects with backoff while [start]ed, and stops
 * for good on [stop]. A dropped socket ends any session on the server side, so the UI
 * is told through [events] and never assumes a session survived a reconnect.
 */
class LiveSocket(
    private val baseUrl: String,
    private val http: OkHttpClient,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(SocketState.DISCONNECTED)
    val state: StateFlow<SocketState> = _state.asStateFlow()

    // Unlimited and single-consumer: events arrive on OkHttp's thread and must keep their order.
    private val _events = Channel<ServerEvent>(Channel.UNLIMITED)

    /** Server events in arrival order. Collect from exactly one place. */
    val events: Flow<ServerEvent> = _events.receiveAsFlow()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var token: String? = null
    @Volatile private var wanted = false
    private var reconnectJob: Job? = null
    private var attempt = 0

    private val wsUrl: String
        get() = baseUrl.trimEnd('/').replaceFirst("https://", "wss://") + "/v1/live"

    fun start(token: String) {
        if (wanted && this.token == token && _state.value != SocketState.DISCONNECTED) return
        this.token = token
        wanted = true
        attempt = 0
        open()
    }

    fun stop() {
        wanted = false
        reconnectJob?.cancel()
        socket?.close(1000, "bye")
        socket = null
        _state.value = SocketState.DISCONNECTED
    }

    /** Returns false if the message could not be queued (not connected). */
    fun send(text: String): Boolean = socket?.takeIf { _state.value == SocketState.CONNECTED }?.send(text) ?: false

    private fun open() {
        val t = token ?: return
        reconnectJob?.cancel()
        socket?.cancel()
        _state.value = SocketState.CONNECTING
        val request = Request.Builder().url(wsUrl).header("Authorization", "Bearer $t").build()
        socket = http.newWebSocket(request, Listener())
    }

    private fun scheduleReconnect() {
        if (!wanted) return
        val wait = com.example.domain.Backoff.delayMs(attempt) { bound -> kotlin.random.Random.nextLong(bound) }
        attempt++
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(wait)
            if (wanted) open()
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (webSocket !== socket) return
            attempt = 0
            _state.value = SocketState.CONNECTED
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket !== socket) return
            Protocol.parse(text)?.let { _events.trySend(it) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket !== socket) return
            socket = null
            _state.value = SocketState.DISCONNECTED
            // 4001: this account connected from somewhere else. Don't fight over the connection.
            if (code == 4001) {
                wanted = false
                _events.trySend(ServerEvent.Error("replaced", "OuchLive was opened on another device."))
                return
            }
            scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket !== socket) return
            socket = null
            _state.value = SocketState.DISCONNECTED
            if (response?.code == 401) {
                wanted = false
                _events.trySend(ServerEvent.Error("unauthorized", "Your live account was signed out. Set it up again."))
                return
            }
            scheduleReconnect()
        }
    }
}
