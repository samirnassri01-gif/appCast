package com.singleappcast.host

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.singleappcast.core.Protocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mirror of `server/src/config.js`: the tuning the Node server ships with.
 * A home LAN, nothing uploaded, no account, no cloud relay.
 */
object HostConfig {
    const val APP = "single-app-cast"
    const val VERSION = "1.1.0"

    /** Same port as the PC server, so a TV already pointed at a box works here. */
    const val PORT = 8080

    /** A paired session stays valid for 12h; pair again after that. */
    const val SESSION_TTL_MS = 12L * 60L * 60L * 1000L

    /** A PIN that was never used expires and a new one is shown. */
    const val PIN_TTL_MS = 10L * 60L * 1000L
    const val MAX_PIN_ATTEMPTS = 5
    const val PIN_LOCKOUT_MS = 60L * 1000L

    /** Empty rooms are dropped after this long. */
    const val ROOM_IDLE_MS = 6L * 60L * 60L * 1000L

    const val MAX_SENDERS_PER_ROOM = 1

    const val MAX_HEAD_BYTES = 32 * 1024
    const val SWEEP_MS = 15L * 1000L
    const val HEARTBEAT_MS = 30L * 1000L

    /** RFC 6455 handshake salt. */
    const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
}

private const val OPCODE_CONTINUATION = 0x0
private const val OPCODE_TEXT = 0x1
private const val OPCODE_BINARY = 0x2
private const val OPCODE_CLOSE = 0x8
private const val OPCODE_PING = 0x9
private const val OPCODE_PONG = 0xA

private data class WsFrame(val opcode: Int, val fin: Boolean, val payload: ByteArray)

/**
 * Mirror of `server/src/index.js`, running inside the phone.
 *
 * One plain `ServerSocket` on port 8080 speaks both halves of the protocol the
 * TV already expects:
 *
 *   POST /api/rooms, GET /api/info, POST /api/pair, ...   (HTTP, JSON)
 *   ws://<phone>:8080/ws?room=..&role=..&token=..        (RFC 6455)
 *
 * The TV needs no change at all: it is pointed at this phone once instead of
 * at a PC. Nothing is persisted; the process is the source of truth.
 */
class HostServer(
    val port: Int = HostConfig.PORT,
    private val addressProvider: () -> String? = { null }
) {

    private val registry = HostRegistry()
    private val gson = Gson()

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var scheduler: ScheduledExecutorService? = null
    private var startedAt: Long = 0L

    @Volatile
    private var currentAddress: String? = null

    @Volatile
    private var lastError: String? = null

    private val connections = CopyOnWriteArrayList<WsConnection>()

    private val _state = MutableStateFlow(HostState(port = port))
    val state: StateFlow<HostState> = _state.asStateFlow()

    /* ------------------------------------------------------------- lifecycle */

    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        lastError = null
        val socket = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(port), 50)
            }
        } catch (e: Exception) {
            running.set(false)
            lastError = "port_busy"
            Log.e(TAG, "cannot listen on $port: ${e.message}")
            publish()
            return false
        }
        serverSocket = socket
        startedAt = System.currentTimeMillis()
        currentAddress = addressProvider()

        val accepter = Thread({ acceptLoop(socket) }, "sac-host")
        accepter.isDaemon = true
        accepter.start()
        acceptThread = accepter

        val tasks = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "sac-host-tasks").apply { isDaemon = true }
        }
        tasks.scheduleWithFixedDelay(
            { sweepAndRefresh() },
            HostConfig.SWEEP_MS,
            HostConfig.SWEEP_MS,
            TimeUnit.MILLISECONDS
        )
        tasks.scheduleWithFixedDelay(
            { heartbeat() },
            HostConfig.HEARTBEAT_MS,
            HostConfig.HEARTBEAT_MS,
            TimeUnit.MILLISECONDS
        )
        scheduler = tasks

        Log.i(TAG, "signalling server listening on 0.0.0.0:$port (${currentAddress ?: "no LAN address"})")
        publish()
        return true
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        scheduler?.shutdownNow()
        scheduler = null
        for (connection in connections) connection.shutdown()
        connections.clear()
        registry.closeAll("host stopped")
        try {
            serverSocket?.close()
        } catch (e: IOException) {
            Log.d(TAG, "close failed: ${e.message}")
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        Log.i(TAG, "signalling server stopped")
        publish()
    }

    val isRunning: Boolean get() = running.get()

    /** `192.168.1.20`, or null when there is no LAN address yet. */
    fun address(): String? = currentAddress ?: addressProvider()?.also { currentAddress = it }

    /** The PIN a TV is showing right now, for a pairing done on this phone. */
    fun pinFor(roomId: String): String? = registry.get(roomId)?.ensureFreshPin()

    /** The QR payload: phone address, room and PIN in one string. */
    fun pairingUri(roomId: String, pin: String): String {
        val host = address() ?: "127.0.0.1"
        return "singleappcast://pair?host=$host&port=$port&room=$roomId&pin=$pin&tls=0"
    }

    private fun publish() {
        val up = running.get()
        _state.value = HostState(
            running = up,
            port = port,
            address = if (up) (currentAddress ?: addressProvider()) else currentAddress,
            error = lastError,
            rooms = if (up) registry.summaries() else emptyList(),
            clients = connections.size
        )
    }

    private fun sweepAndRefresh() {
        if (!running.get()) return
        try {
            registry.sweep()
        } catch (e: RuntimeException) {
            Log.w(TAG, "sweep failed: ${e.message}")
        }
        val address = addressProvider()
        if (address != null) currentAddress = address
        publish()
    }

    private fun heartbeat() {
        if (!running.get()) return
        for (connection in connections) {
            if (!connection.alive) {
                Log.w(TAG, "peer stopped answering pings, dropping it")
                connection.shutdown()
                connections.remove(connection)
                continue
            }
            connection.alive = false
            connection.sendFrame(ByteArray(0), OPCODE_PING)
        }
    }

    /* ----------------------------------------------------------------- accept */

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (running.get()) Log.w(TAG, "accept failed: ${e.message}")
                break
            }
            val thread = Thread({ handle(client) }, "sac-host-conn")
            thread.isDaemon = true
            thread.start()
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 15000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val head = readHead(input) ?: return
            val requestLine = head.substringBefore("\r\n")
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.US)
            val target = parts[1]
            val headers = parseHeaders(head)
            val path = target.substringBefore('?')
            val query = if (target.contains('?')) target.substringAfter('?') else ""

            val upgrade = headers["upgrade"]
            if (upgrade != null && upgrade.lowercase(Locale.US).contains("websocket")) {
                if (path != "/ws") {
                    respondText(output, 404, "not found")
                    return
                }
                socket.soTimeout = 0
                serveWebSocket(socket, input, output, query, headers)
                return
            }
            handleHttp(method, path, headers, input, output)
        } catch (e: Exception) {
            // One bad client must never take the server down.
            Log.d(TAG, "connection ended: ${e.message}")
        } finally {
            try {
                socket.close()
            } catch (e: IOException) {
                Log.d(TAG, "socket already closed")
            }
        }
    }

    /* ------------------------------------------------------------------- http */

    private fun handleHttp(
        method: String,
        path: String,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ) {
        val hostHeader = headers["host"]

        if (method == "OPTIONS") {
            respondNoContent(output)
            return
        }

        if (path == "/health" && method == "GET") {
            val stats = registry.stats()
            val body = JsonObject().apply {
                addProperty("ok", true)
                addProperty("app", HostConfig.APP)
                addProperty("protocol", Protocol.VERSION)
                addProperty(
                    "uptimeSec",
                    if (startedAt == 0L) 0 else ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                )
                addProperty("rooms", stats.rooms)
                addProperty("peers", stats.peers)
                addProperty("host", "android")
            }
            respondJson(output, 200, body)
            return
        }

        if (path == "/api/info" && method == "GET") {
            val room = registry.active()
            val body = JsonObject().apply {
                addProperty("app", HostConfig.APP)
                addProperty("version", HostConfig.VERSION)
                addProperty("protocol", Protocol.VERSION)
                addProperty("lanAddress", address() ?: "127.0.0.1")
                addProperty("port", port)
                addProperty("tls", false)
                if (room == null) {
                    add("room", JsonNull.INSTANCE)
                } else {
                    add("room", JsonObject().apply {
                        addProperty("roomId", room.roomId)
                        addProperty("deviceName", room.deviceName)
                        addProperty("active", true)
                        addProperty("pinRequired", true)
                        addProperty("pairing", "/api/pair")
                        addProperty("wsUrl", wsUrlFor(hostHeader))
                    })
                }
            }
            respondJson(output, 200, body)
            return
        }

        if (path == "/device.xml" && method == "GET") {
            respondText(output, 200, deviceXml(hostHeader, registry.active()), "text/xml; charset=utf-8")
            return
        }

        if (path == "/api/rooms" && method == "POST") {
            val body = readJsonBody(input, headers)
            if (body == null) {
                respondJson(output, 400, errorBody("invalid_json", "invalid JSON body"))
                return
            }
            val deviceName = body.string("deviceName")
            val room = registry.create(deviceName)
            val receiverToken = room.issueSession(ROLE_RECEIVER, deviceName ?: "Samsung TV")
            room.ensureFreshPin()
            val payload = JsonObject().apply {
                addProperty("roomId", room.roomId)
                addProperty("pin", room.pin)
                addProperty("pinExpiresAt", room.pinExpiresAt)
                addProperty("receiverToken", receiverToken)
                addProperty("tokenExpiresAt", System.currentTimeMillis() + HostConfig.SESSION_TTL_MS)
                addProperty("wsUrl", wsUrlFor(hostHeader))
                addProperty("pairingUrl", pairingUrl(hostHeader, room))
                add("iceServers", JsonArray())
            }
            respondJson(output, 201, payload)
            publish()
            return
        }

        val roomMatch = ROOM_PATH.matchEntire(path)
        if (roomMatch != null && method == "GET") {
            val room = registry.get(roomMatch.groupValues[1])
            if (room == null) {
                respondJson(output, 404, errorBody("room_not_found", "No such room"))
                return
            }
            respondJson(output, 200, JsonObject().apply {
                addProperty("roomId", room.roomId)
                addProperty("deviceName", room.deviceName)
                addProperty("active", true)
                addProperty("pinRequired", true)
                addProperty("senderConnected", room.senderCount() > 0)
            })
            return
        }

        val pinMatch = PIN_PATH.matchEntire(path)
        if (pinMatch != null && method == "POST") {
            val room = registry.get(pinMatch.groupValues[1])
            if (room == null) {
                respondJson(output, 404, errorBody("room_not_found", "No such room"))
                return
            }
            val token = (headers["authorization"] ?: "").removePrefix("Bearer ").trim()
            val checked = room.authenticate(token, null)
            val session = checked.session
            if (session == null || session.role != ROLE_RECEIVER) {
                respondJson(output, 401, errorBody(checked.code ?: "unauthorized", "Receiver token required"))
                return
            }
            val fresh = room.rotatePin()
            respondJson(output, 200, JsonObject().apply {
                addProperty("pin", fresh)
                addProperty("pinExpiresAt", room.pinExpiresAt)
                addProperty("pairingUrl", pairingUrl(hostHeader, room))
            })
            publish()
            return
        }

        if (path == "/api/pair" && method == "POST") {
            val body = readJsonBody(input, headers)
            if (body == null) {
                respondJson(output, 400, errorBody("invalid_json", "invalid JSON body"))
                return
            }
            try {
                val room = registry.require(body.string("roomId"))
                room.checkPin(body.string("pin"))
                val deviceName = body.string("deviceName")
                val token = room.issueSession(ROLE_SENDER, deviceName ?: "android")
                // Rotate after every successful pair: the PIN on screen is one-shot.
                room.rotatePin()
                Log.i(TAG, "room ${room.roomId}: sender \"${deviceName ?: "android"}\" paired")
                respondJson(output, 200, JsonObject().apply {
                    addProperty("roomId", room.roomId)
                    addProperty("deviceName", room.deviceName)
                    addProperty("token", token)
                    addProperty("tokenExpiresAt", System.currentTimeMillis() + HostConfig.SESSION_TTL_MS)
                    addProperty("wsUrl", wsUrlFor(hostHeader))
                    add("iceServers", JsonArray())
                })
                publish()
            } catch (e: HostPairException) {
                val status = when (e.code) {
                    "room_not_found" -> 404
                    "pin_locked" -> 429
                    else -> 403
                }
                val payload = errorBody(e.code, e.message ?: e.code)
                for (entry in e.extra.entrySet()) payload.add(entry.key, entry.value)
                respondJson(output, status, payload)
            }
            return
        }

        respondJson(output, 404, JsonObject().apply {
            addProperty("error", "not_found")
            addProperty("path", path)
        })
    }

    /* -------------------------------------------------------------- websocket */

    private fun serveWebSocket(
        socket: Socket,
        input: InputStream,
        output: OutputStream,
        query: String,
        headers: Map<String, String>
    ) {
        val key = headers["sec-websocket-key"]
        if (key.isNullOrBlank()) {
            respondText(output, 400, "missing Sec-WebSocket-Key")
            return
        }
        val accept = HostAuth.sha1Base64(key.trim() + HostConfig.WS_GUID)
        output.write(
            (
                "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: " + accept + "\r\n" +
                    "\r\n"
                ).toByteArray(Charsets.US_ASCII)
        )
        output.flush()

        val params = parseQuery(query)
        val roomId = params["room"].orEmpty().uppercase(Locale.US)
        val role = if (params["role"] == ROLE_RECEIVER) ROLE_RECEIVER else ROLE_SENDER
        val token = params["token"].orEmpty()
        val name = params["name"].orEmpty().take(64)

        val connection = WsConnection(socket, input, output)
        connections.add(connection)

        val room = registry.get(roomId)
        if (room == null) {
            connection.send(
                Wire.envelope(
                    Protocol.Types.ERROR,
                    "",
                    Wire.errorCode("room_not_found", "That room does not exist any more")
                )
            )
            connection.close(4004, "room_not_found")
            connections.remove(connection)
            return
        }

        val auth = room.authenticate(token, null)
        val session = auth.session
        if (session == null || session.role != role) {
            connection.send(
                Wire.envelope(
                    Protocol.Types.ERROR,
                    "",
                    Wire.errorCode(auth.code ?: "role_mismatch", "Session token rejected")
                )
            )
            connection.close(4003, auth.code ?: "unauthorized")
            connections.remove(connection)
            return
        }

        val peer = try {
            room.attach(connection, role, session, name.ifBlank { session.deviceName })
        } catch (e: HostPairException) {
            connection.send(
                Wire.envelope(
                    Protocol.Types.ERROR,
                    token,
                    Wire.errorCode(e.code, e.message ?: "attach_failed")
                )
            )
            connection.close(4009, "room_full")
            connections.remove(connection)
            return
        }
        connection.peerId = peer.id

        room.send(peer, Protocol.Types.HELLO, helloData(room, role, peer))
        room.broadcastExcept(peer.id, Protocol.Types.PEER, JsonObject().apply {
            addProperty("event", "joined")
            addProperty("peerId", peer.id)
            addProperty("role", role)
            addProperty("deviceName", peer.deviceName)
        })
        publish()
        Log.i(TAG, "room ${room.roomId}: $role ${peer.id} connected (${peer.deviceName.ifBlank { "unnamed" }})")

        try {
            readLoop(room, peer, connection)
        } catch (e: IOException) {
            Log.d(TAG, "socket closed: ${e.message}")
        } finally {
            room.detach(peer.id)
            connection.shutdown()
            connections.remove(connection)
            publish()
            Log.i(TAG, "room ${room.roomId}: $role ${peer.id} disconnected")
        }
    }

    private fun readLoop(room: HostRoom, peer: HostPeer, connection: WsConnection) {
        val buffer = ByteArrayOutputStream()
        var fragmenting = false
        while (running.get() && connection.isOpen) {
            val frame = readFrame(connection.input) ?: return
            connection.alive = true
            when (frame.opcode) {
                OPCODE_CLOSE -> {
                    connection.sendClose(1000, "bye")
                    return
                }
                OPCODE_PING -> connection.sendFrame(frame.payload, OPCODE_PONG)
                OPCODE_PONG -> connection.alive = true
                OPCODE_TEXT -> {
                    if (frame.fin) {
                        handleText(room, peer, String(frame.payload, Charsets.UTF_8))
                    } else {
                        buffer.reset()
                        buffer.write(frame.payload)
                        fragmenting = true
                    }
                }
                OPCODE_CONTINUATION -> {
                    if (fragmenting) {
                        buffer.write(frame.payload)
                        if (frame.fin) {
                            fragmenting = false
                            handleText(room, peer, String(buffer.toByteArray(), Charsets.UTF_8))
                            buffer.reset()
                        }
                    }
                }
                OPCODE_BINARY -> room.send(
                    peer,
                    Protocol.Types.ERROR,
                    Wire.errorCode("bad_message", "not_text")
                )
            }
        }
    }

    /** Mirror of `ws.on('message')` in index.js. */
    private fun handleText(room: HostRoom, peer: HostPeer, raw: String) {
        val checked = Wire.validate(raw)
        val msg = checked.message
        if (msg == null) {
            room.send(
                peer,
                Protocol.Types.ERROR,
                Wire.errorCode("bad_message", checked.error ?: "bad_message")
            )
            return
        }
        val type = msg.string("type").orEmpty()

        // Token check on every single message, not only on connect.
        val own = room.authenticate(msg.string("token"), peer)
        if (!own.ok) {
            Log.w(TAG, "room ${room.roomId}: rejected $type from ${peer.id}: ${own.code}")
            room.send(
                peer,
                Protocol.Types.ERROR,
                Wire.errorCode(own.code ?: "token_rejected", "Session token rejected")
            )
            peer.socket.close(4003, "token_rejected")
            return
        }

        when (type) {
            Protocol.Types.PING -> {
                val clientTs = msg.obj("data")?.number("ts") ?: msg.number("ts") ?: 0L
                room.send(peer, Protocol.Types.PONG, JsonObject().apply {
                    addProperty("clientTs", clientTs)
                })
            }

            Protocol.Types.HELLO -> room.send(
                peer,
                Protocol.Types.HELLO,
                helloData(room, peer.role, peer)
            )

            Protocol.Types.BYE -> {
                room.relay(peer, msg)
                peer.socket.close(1000, "bye")
            }

            else -> room.relay(peer, msg)
        }
    }

    private fun helloData(room: HostRoom, role: String, peer: HostPeer): JsonObject {
        val data = JsonObject()
        data.addProperty("role", role)
        data.addProperty("peerId", peer.id)
        data.addProperty("roomId", room.roomId)
        data.addProperty("deviceName", room.deviceName)
        val peers = JsonArray()
        for (other in room.peerList()) {
            peers.add(JsonObject().apply {
                addProperty("peerId", other.id)
                addProperty("role", other.role)
                addProperty("deviceName", other.deviceName)
            })
        }
        data.add("peers", peers)
        data.add("iceServers", JsonArray())
        if (role == ROLE_RECEIVER) data.addProperty("pin", room.pin)
        return data
    }

    private fun readFrame(input: InputStream): WsFrame? {
        val b0 = input.read()
        if (b0 < 0) return null
        val b1 = input.read()
        if (b1 < 0) return null

        val fin = (b0 and 0x80) != 0
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var length = (b1 and 0x7F).toLong()

        if (length == 126L) {
            val ext = readFully(input, 2) ?: return null
            length = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
        } else if (length == 127L) {
            val ext = readFully(input, 8) ?: return null
            var value = 0L
            for (b in ext) value = (value shl 8) or (b.toLong() and 0xFF)
            length = value
        }
        if (length < 0L || length > Wire.MAX_MESSAGE_BYTES.toLong()) return null

        val mask = if (masked) readFully(input, 4) else null
        if (masked && mask == null) return null
        val payload = readFully(input, length.toInt()) ?: return null
        if (mask != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(opcode, fin, payload)
    }

    private fun readFully(input: InputStream, length: Int): ByteArray? {
        if (length == 0) return ByteArray(0)
        val out = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(out, read, length - read)
            if (count <= 0) return null
            read += count
        }
        return out
    }

    private class WsConnection(
        private val socket: Socket,
        val input: InputStream,
        private val output: OutputStream
    ) : HostSocket {

        private val writeLock = Any()

        @Volatile
        var alive: Boolean = true

        @Volatile
        var peerId: String = ""

        @Volatile
        private var closed: Boolean = false

        override val isOpen: Boolean get() = !closed

        override fun send(text: String): Boolean =
            sendFrame(text.toByteArray(Charsets.UTF_8), OPCODE_TEXT)

        fun sendFrame(payload: ByteArray, opcode: Int): Boolean {
            if (closed) return false
            return try {
                synchronized(writeLock) {
                    writeHeader(payload.size, opcode)
                    if (payload.isNotEmpty()) output.write(payload)
                    output.flush()
                }
                true
            } catch (e: IOException) {
                closed = true
                false
            }
        }

        override fun close(code: Int, reason: String) {
            sendClose(code, reason)
            shutdown()
        }

        fun sendClose(code: Int, reason: String) {
            val text = reason.toByteArray(Charsets.UTF_8)
            val body = if (text.size > 120) text.copyOf(120) else text
            val payload = ByteArray(2 + body.size)
            payload[0] = ((code shr 8) and 0xFF).toByte()
            payload[1] = (code and 0xFF).toByte()
            System.arraycopy(body, 0, payload, 2, body.size)
            sendFrame(payload, OPCODE_CLOSE)
        }

        fun shutdown() {
            closed = true
            try {
                socket.close()
            } catch (e: IOException) {
                Log.d("SacHost", "socket already closed")
            }
        }

        /** Server frames are never masked (RFC 6455, section 5.1). */
        private fun writeHeader(length: Int, opcode: Int) {
            val first = (0x80 or opcode).toByte()
            when {
                length < 126 -> output.write(byteArrayOf(first, length.toByte()))
                length <= 0xFFFF -> output.write(
                    byteArrayOf(
                        first,
                        126.toByte(),
                        (length shr 8).toByte(),
                        (length and 0xFF).toByte()
                    )
                )
                else -> {
                    val header = ByteArray(10)
                    header[0] = first
                    header[1] = 127
                    var value = length.toLong()
                    var index = 9
                    while (index >= 2) {
                        header[index] = (value and 0xFF).toByte()
                        value = value shr 8
                        index -= 1
                    }
                    output.write(header)
                }
            }
        }
    }

    /* ------------------------------------------------------------------- wire */

    private fun wsUrlFor(hostHeader: String?): String {
        val host = hostHeader?.takeIf { it.isNotBlank() }
            ?: ((address() ?: "127.0.0.1") + ":" + port)
        return "ws://$host/ws"
    }

    private fun pairingUrl(hostHeader: String?, room: HostRoom): String {
        val host = hostHeader?.substringBefore(':')?.takeIf { it.isNotBlank() }
            ?: (address() ?: "127.0.0.1")
        val portPart = hostHeader?.substringAfter(':', "")?.takeIf { it.isNotBlank() }
            ?: port.toString()
        return "singleappcast://pair?host=$host&port=$portPart" +
            "&room=${room.roomId}&pin=${room.pin}&tls=0"
    }

    private fun deviceXml(hostHeader: String?, room: HostRoom?): String {
        val host = hostHeader?.takeIf { it.isNotBlank() }
            ?: ((address() ?: "127.0.0.1") + ":" + port)
        val name = room?.deviceName ?: "Single App Cast"
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">\n" +
            "  <specVersion><major>1</major><minor>1</minor></specVersion>\n" +
            "  <device>\n" +
            "    <deviceType>urn:singleappcast:device:1</deviceType>\n" +
            "    <friendlyName>${escapeXml(name)}</friendlyName>\n" +
            "    <manufacturer>Single App Cast</manufacturer>\n" +
            "    <modelName>Signalling Server on the phone</modelName>\n" +
            "    <UDN>uuid:singleappcast-${address() ?: "127.0.0.1"}</UDN>\n" +
            "    <serviceList>\n" +
            "      <service>\n" +
            "        <serviceType>urn:singleappcast:device:1</serviceType>\n" +
            "        <serviceId>urn:singleappcast:service:signalling:1</serviceId>\n" +
            "        <controlURL>http://$host/api/info</controlURL>\n" +
            "        <eventSubURL>http://$host/api/info</eventSubURL>\n" +
            "        <SCPDURL>http://$host/api/info</SCPDURL>\n" +
            "      </service>\n" +
            "    </serviceList>\n" +
            "  </device>\n" +
            "</root>"
    }

    private fun escapeXml(value: String): String {
        val out = StringBuilder(value.length)
        for (c in value) {
            when (c) {
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '&' -> out.append("&amp;")
                '\'' -> out.append("&apos;")
                '"' -> out.append("&quot;")
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    /* --------------------------------------------------------------- request */

    private fun readHead(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        var last = -1
        while (true) {
            val current = input.read()
            if (current == -1) {
                return if (buffer.size() == 0) null else String(buffer.toByteArray(), Charsets.ISO_8859_1)
            }
            buffer.write(current)
            if (last == '\r'.code && current == '\n'.code && buffer.size() >= 4) {
                val bytes = buffer.toByteArray()
                val size = bytes.size
                if (bytes[size - 4] == '\r'.code.toByte() && bytes[size - 3] == '\n'.code.toByte() &&
                    bytes[size - 2] == '\r'.code.toByte() && bytes[size - 1] == '\n'.code.toByte()
                ) {
                    return String(bytes, Charsets.ISO_8859_1)
                }
            }
            if (buffer.size() > HostConfig.MAX_HEAD_BYTES) {
                return String(buffer.toByteArray(), Charsets.ISO_8859_1)
            }
            last = current
        }
    }

    private fun parseHeaders(head: String): Map<String, String> {
        val map = HashMap<String, String>()
        val lines = head.split("\r\n")
        for (index in 1 until lines.size) {
            val line = lines[index]
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase(Locale.US)
            map[key] = line.substring(colon + 1).trim()
        }
        return map
    }

    private fun parseQuery(query: String): Map<String, String> {
        val map = HashMap<String, String>()
        if (query.isBlank()) return map
        for (pair in query.split("&")) {
            if (pair.isEmpty()) continue
            val split = pair.indexOf('=')
            val key = if (split < 0) pair else pair.substring(0, split)
            val value = if (split < 0) "" else pair.substring(split + 1)
            map[decode(key)] = decode(value)
        }
        return map
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (e: IllegalArgumentException) {
        value
    }

    private fun readJsonBody(input: InputStream, headers: Map<String, String>): JsonObject? {
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length <= 0) return JsonObject()
        if (length > 64 * 1024) return null
        val body = readFully(input, length) ?: return null
        if (body.isEmpty()) return JsonObject()
        val element: JsonElement = try {
            JsonParser.parseString(String(body, Charsets.UTF_8))
        } catch (e: RuntimeException) {
            return null
        }
        if (!element.isJsonObject) return null
        return element.asJsonObject
    }

    /* --------------------------------------------------------------- replies */

    private fun errorBody(code: String, message: String): JsonObject = JsonObject().apply {
        addProperty("error", code)
        addProperty("message", message)
    }

    private fun respondJson(output: OutputStream, status: Int, body: JsonObject) {
        respondText(output, status, gson.toJson(body), "application/json; charset=utf-8")
    }

    private fun respondText(
        output: OutputStream,
        status: Int,
        body: String,
        contentType: String = "text/plain; charset=utf-8"
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(statusText(status)).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: content-type, authorization\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun respondNoContent(output: OutputStream) {
        val head = buildString {
            append("HTTP/1.1 204 No Content\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: content-type, authorization\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun statusText(status: Int): String = when (status) {
        200 -> "OK"
        201 -> "Created"
        204 -> "No Content"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        else -> "Error"
    }

    companion object {
        private const val TAG = "SacHost"

        private val ROOM_PATH = Regex("^/api/rooms/([A-Za-z0-9]{6})$")
        private val PIN_PATH = Regex("^/api/rooms/([A-Za-z0-9]{6})/pin$")

        /**
         * The address the TV has to dial: the IPv4 of the network the phone is
         * on right now, preferring Wi-Fi over anything else.
         */
        fun lanAddress(context: Context): String? {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = manager?.activeNetwork
            if (manager != null && network != null) {
                val properties = manager.getLinkProperties(network)
                val address = properties?.linkAddresses
                    ?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
                    ?.address
                    ?.hostAddress
                if (!address.isNullOrBlank()) return address
            }
            return try {
                NetworkInterface.getNetworkInterfaces().toList()
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            } catch (e: IOException) {
                null
            }
        }
    }
}
