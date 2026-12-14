package com.singleappcast.net

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.singleappcast.core.Envelope
import com.singleappcast.core.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * WebSocket client for the local signalling server.
 *
 * - the session token travels in the connect query and in every envelope
 * - reconnects with backoff while the user is still casting
 * - never buffers unencrypted state: the token is the only credential
 */
class SignallingClient(
    private val scope: CoroutineScope,
    private val listener: Listener
) {
    interface Listener {
        fun onSignallingOpen()
        fun onSignallingMessage(envelope: Envelope)
        fun onSignallingClosed(reason: String, willRetry: Boolean)
        fun onSignallingFailure(message: String)
    }

    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null
    private var token: String = ""
    private var url: String = ""
    private var roomId: String = ""
    private var deviceName: String = ""
    private var intentionalClose = false
    private var retryJob: Job? = null
    private var attempt = 0

    val isOpen: Boolean get() = socket != null

    fun connect(wsUrl: String, room: String, sessionToken: String, name: String) {
        url = wsUrl
        roomId = room
        token = sessionToken
        deviceName = name
        intentionalClose = false
        attempt = 0
        open()
    }

    private fun open() {
        // OkHttp speaks WebSocket over an http/https URL; the server advertises
        // ws:// or wss://, so the scheme is mapped instead of handed on raw.
        val normalized = when {
            url.startsWith("ws://", ignoreCase = true) -> "http://" + url.substring(5)
            url.startsWith("wss://", ignoreCase = true) -> "https://" + url.substring(6)
            else -> url
        }
        val base = normalized.toHttpUrlOrNull()
        if (base == null) {
            listener.onSignallingFailure("bad_ws_url")
            return
        }
        val target = base.newBuilder()
            .addQueryParameter("room", roomId)
            .addQueryParameter("role", "sender")
            .addQueryParameter("token", token)
            .addQueryParameter("name", deviceName)
            .build()
        val request = Request.Builder().url(target).build()
        socket = client.newWebSocket(request, SocketListener())
    }

    fun send(type: String, data: JsonObject = JsonObject()) {
        val ws = socket ?: return
        val envelope = Envelope(
            id = UUID.randomUUID().toString(),
            type = type,
            ts = System.currentTimeMillis(),
            token = token,
            data = data
        )
        runCatching { ws.send(gson.toJson(envelope)) }
    }

    fun sendControl(action: String, extra: Map<String, Any?> = emptyMap()) {
        val data = JsonObject()
        data.addProperty("action", action)
        extra.forEach { (key, value) ->
            when (value) {
                null -> {}
                is Number -> data.addProperty(key, value)
                is Boolean -> data.addProperty(key, value)
                else -> data.addProperty(key, value.toString())
            }
        }
        send(Protocol.Types.CONTROL, data)
    }

    fun close(reason: String = "bye") {
        intentionalClose = true
        retryJob?.cancel()
        retryJob = null
        send(Protocol.Types.BYE, JsonObject().apply { addProperty("reason", reason) })
        runCatching { socket?.close(1000, reason) }
        socket = null
        attempt = 0
    }

    private inner class SocketListener : WebSocketListener() {

        override fun onOpen(webSocket: WebSocket, response: Response) {
            attempt = 0
            listener.onSignallingOpen()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val envelope = runCatching { gson.fromJson(text, Envelope::class.java) }.getOrNull()
                ?: return
            if (envelope.type.isEmpty()) return
            listener.onSignallingMessage(envelope)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            socket = null
            if (intentionalClose) {
                listener.onSignallingClosed(reason.ifBlank { "closed" }, willRetry = false)
                return
            }
            scheduleRetry(code, reason)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            socket = null
            if (intentionalClose) {
                listener.onSignallingClosed(t.message ?: "closed", willRetry = false)
                return
            }
            listener.onSignallingFailure(t.message ?: "websocket_failure")
            scheduleRetry(0, t.message ?: "failure")
        }
    }

    private fun scheduleRetry(code: Int, reason: String) {
        // 4003/4004 are authoritative: the token or the room is gone.
        if (code == 4003 || code == 4004) {
            listener.onSignallingClosed(reason, willRetry = false)
            return
        }
        if (attempt >= MAX_ATTEMPTS) {
            listener.onSignallingClosed(reason, willRetry = false)
            return
        }
        attempt += 1
        val waitMs = (1000L shl (attempt - 1)).coerceAtMost(8000L)
        listener.onSignallingClosed(reason, willRetry = true)
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(waitMs)
            if (!intentionalClose) open()
        }
    }

    companion object {
        private const val MAX_ATTEMPTS = 6
    }
}
