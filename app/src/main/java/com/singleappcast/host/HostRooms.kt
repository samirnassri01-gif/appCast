package com.singleappcast.host

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.singleappcast.core.Protocol
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Mirror of `server/src/protocol.js` plus the relay rules, so the Tizen
 * receiver cannot tell whether it is talking to this phone or to the Node
 * server on a PC.
 *
 * Envelope, every message, both directions:
 *   { v: 1, id, type, ts, token, data }
 */
internal object Wire {

    const val MAX_MESSAGE_BYTES = 256 * 1024

    private val gson = Gson()

    private val TYPES = setOf(
        Protocol.Types.HELLO,
        Protocol.Types.PEER,
        Protocol.Types.OFFER,
        Protocol.Types.ANSWER,
        Protocol.Types.ICE,
        Protocol.Types.CONTROL,
        Protocol.Types.STATS,
        Protocol.Types.STATUS,
        Protocol.Types.BYE,
        Protocol.Types.ERROR,
        Protocol.Types.PING,
        Protocol.Types.PONG,
        Protocol.Types.PIN
    )

    /** Message types the server relays to the other peer in the room. */
    private val RELAYED = setOf(
        Protocol.Types.OFFER,
        Protocol.Types.ANSWER,
        Protocol.Types.ICE,
        Protocol.Types.CONTROL,
        Protocol.Types.STATS,
        Protocol.Types.STATUS,
        Protocol.Types.BYE
    )

    fun envelope(type: String, token: String, data: JsonObject): String =
        envelopeWith(type, UUID.randomUUID().toString(), System.currentTimeMillis(), token, data)

    fun envelopeWith(
        type: String,
        id: String,
        ts: Long,
        token: String,
        data: JsonObject
    ): String {
        val obj = JsonObject()
        obj.addProperty("v", Protocol.VERSION)
        obj.addProperty("id", id)
        obj.addProperty("type", type)
        obj.addProperty("ts", ts)
        obj.addProperty("token", token)
        obj.add("data", data)
        return gson.toJson(obj)
    }

    fun errorCode(code: String, message: String): JsonObject = JsonObject().apply {
        addProperty("code", code)
        addProperty("message", message)
    }

    fun isRelayed(type: String): Boolean = RELAYED.contains(type)

    /**
     * Shape check only. Authentication is done by the caller against the live
     * room session; this keeps malformed frames away from the relay path.
     */
    fun validate(raw: String): Checked {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_MESSAGE_BYTES) {
            return Checked(null, "too_large")
        }
        val element = try {
            JsonParser.parseString(raw)
        } catch (e: RuntimeException) {
            return Checked(null, "bad_json")
        }
        if (element == null || !element.isJsonObject) return Checked(null, "not_object")
        val msg = element.asJsonObject

        val version = msg.get("v")
        if (version == null || !version.isJsonPrimitive || !version.asJsonPrimitive.isNumber) {
            return Checked(null, "bad_version")
        }
        if (version.asInt != Protocol.VERSION) return Checked(null, "bad_version")

        val type = msg.string("type") ?: return Checked(null, "bad_type")
        if (!TYPES.contains(type)) return Checked(null, "bad_type")

        val token = msg.string("token") ?: return Checked(null, "missing_token")
        // A session token is 32 hex chars, a dot, 64 hex chars.
        if (token.length < 70) return Checked(null, "missing_token")

        val data = msg.get("data")
        if (data != null && !data.isJsonNull && !data.isJsonObject) {
            return Checked(null, "bad_data")
        }
        return Checked(msg, null)
    }
}

internal data class Checked(val message: JsonObject?, val error: String?)

/** Same reading helpers the Node server gets for free from JavaScript. */
internal fun JsonObject.string(key: String): String? {
    val element = get(key) ?: return null
    if (element.isJsonNull || !element.isJsonPrimitive) return null
    return element.asString
}

internal fun JsonObject.number(key: String): Long? {
    val element = get(key) ?: return null
    if (element.isJsonNull || !element.isJsonPrimitive) return null
    return if (element.asJsonPrimitive.isNumber) element.asLong else null
}

internal fun JsonObject.obj(key: String): JsonObject? {
    val element = get(key) ?: return null
    if (!element.isJsonObject) return null
    return element.asJsonObject
}

/** Raised where the Node server throws `PairError`; `code` is machine-readable. */
class HostPairException(
    val code: String,
    message: String,
    val extra: JsonObject = JsonObject()
) : Exception(message)

const val ROLE_RECEIVER = "receiver"
const val ROLE_SENDER = "sender"

/** The transport one peer speaks on; implemented by the WebSocket connection. */
interface HostSocket {
    val isOpen: Boolean
    fun send(text: String): Boolean
    fun close(code: Int, reason: String)
}

class HostSession(
    val sid: String,
    val role: String,
    val token: String,
    val expiresAt: Long,
    val deviceName: String
)

class HostPeer(
    val id: String,
    val socket: HostSocket,
    val role: String,
    val session: HostSession,
    val deviceName: String
) {
    val since: Long = System.currentTimeMillis()
}

data class AuthResult(val session: HostSession?, val code: String?) {
    val ok: Boolean get() = session != null
}

/**
 * A room is one TV. It holds the pairing PIN, the sessions issued against it
 * and at most two live sockets (one receiver, one sender). Nothing is
 * persisted: this process is the source of truth.
 */
class HostRoom(
    val roomId: String,
    deviceName: String,
    private val secret: ByteArray
) {
    @Volatile
    var deviceName: String = deviceName.take(64)

    @Volatile
    var pin: String = HostAuth.newPin()
        private set

    @Volatile
    private var pinIssuedAt: Long = System.currentTimeMillis()

    val createdAt: Long = System.currentTimeMillis()

    @Volatile
    var lastActivity: Long = System.currentTimeMillis()

    private val sessions = ConcurrentHashMap<String, HostSession>()
    private val peers = ConcurrentHashMap<String, HostPeer>()
    private val pinLock = Any()

    private var failedPinAttempts = 0
    private var lockedUntil = 0L

    val pinExpiresAt: Long get() = pinIssuedAt + HostConfig.PIN_TTL_MS

    val pinValid: Boolean
        get() = System.currentTimeMillis() - pinIssuedAt < HostConfig.PIN_TTL_MS

    val hasReceiver: Boolean
        get() = peers.values.any { it.role == ROLE_RECEIVER }

    val peerCount: Int get() = peers.size

    fun senderCount(): Int = peers.values.count { it.role == ROLE_SENDER }

    fun peerList(): List<HostPeer> = peers.values.toList()

    fun issueSession(role: String, deviceName: String): String {
        val expiresAt = System.currentTimeMillis() + HostConfig.SESSION_TTL_MS
        val issued = HostAuth.makeToken(secret, roomId, role, expiresAt)
        sessions[issued.sid] =
            HostSession(issued.sid, role, issued.token, expiresAt, deviceName.take(64))
        touch()
        return issued.token
    }

    /** A fresh PIN, pushed to the TV so it redraws the QR. */
    fun rotatePin(): String {
        val fresh = HostAuth.newPin()
        synchronized(pinLock) {
            pin = fresh
            pinIssuedAt = System.currentTimeMillis()
            failedPinAttempts = 0
            lockedUntil = 0L
        }
        Log.i(TAG, "room $roomId: PIN rotated")
        broadcastToRole(
            ROLE_RECEIVER,
            Protocol.Types.PIN,
            JsonObject().apply {
                addProperty("pin", fresh)
                addProperty("expiresAt", pinExpiresAt)
            }
        )
        return fresh
    }

    fun ensureFreshPin(): String {
        if (!pinValid) rotatePin()
        return pin
    }

    /** PIN check with lockout. Throws [HostPairException] with a machine code. */
    fun checkPin(rawPin: String?) {
        val now = System.currentTimeMillis()
        synchronized(pinLock) {
            if (lockedUntil > now) {
                throw HostPairException(
                    "pin_locked",
                    "Too many wrong PIN attempts",
                    JsonObject().apply { addProperty("retryAfterMs", lockedUntil - now) }
                )
            }
            if (!pinValid) {
                throw HostPairException(
                    "pin_expired",
                    "This PIN has expired, look at the TV for the new one"
                )
            }
            if (!HostAuth.safeEqual((rawPin ?: "").trim(), pin)) {
                failedPinAttempts += 1
                val left = (HostConfig.MAX_PIN_ATTEMPTS - failedPinAttempts).coerceAtLeast(0)
                if (left == 0) {
                    lockedUntil = now + HostConfig.PIN_LOCKOUT_MS
                    failedPinAttempts = 0
                    throw HostPairException(
                        "pin_locked",
                        "Too many wrong PIN attempts",
                        JsonObject().apply { addProperty("retryAfterMs", HostConfig.PIN_LOCKOUT_MS) }
                    )
                }
                throw HostPairException(
                    "pin_mismatch",
                    "Wrong PIN",
                    JsonObject().apply { addProperty("attemptsLeft", left) }
                )
            }
            failedPinAttempts = 0
        }
    }

    /** Full token check: signature, live session, expiry, socket binding. */
    fun authenticate(token: String?, peer: HostPeer?): AuthResult {
        if (token == null) return AuthResult(null, "token_missing")
        val parts = HostAuth.splitToken(token) ?: return AuthResult(null, "token_malformed")
        val session = sessions[parts.sid] ?: return AuthResult(null, "token_unknown")
        if (session.expiresAt < System.currentTimeMillis()) {
            sessions.remove(parts.sid)
            return AuthResult(null, "token_expired")
        }
        if (session.token != token) return AuthResult(null, "token_mismatch")
        if (!HostAuth.verifySignature(secret, token, roomId, session.role, session.expiresAt)) {
            return AuthResult(null, "token_bad_signature")
        }
        if (peer != null && peer.session.sid != session.sid) {
            return AuthResult(null, "token_wrong_socket")
        }
        return AuthResult(session, null)
    }

    fun attach(
        socket: HostSocket,
        role: String,
        session: HostSession,
        deviceName: String
    ): HostPeer {
        if (role == ROLE_RECEIVER) {
            // Only one receiver per room; the new one replaces a stale socket.
            for (peer in peers.values.toList()) {
                if (peer.role == ROLE_RECEIVER) {
                    peers.remove(peer.id)
                    try {
                        peer.socket.close(4000, "replaced by a newer receiver")
                    } catch (e: RuntimeException) {
                        Log.d(TAG, "close failed: ${e.message}")
                    }
                }
            }
        } else {
            if (senderCount() >= HostConfig.MAX_SENDERS_PER_ROOM) {
                throw HostPairException(
                    "sender_busy",
                    "Another sender is already connected to this TV"
                )
            }
        }
        val peer = HostPeer(
            id = UUID.randomUUID().toString().replace("-", "").take(8),
            socket = socket,
            role = role,
            session = session,
            deviceName = deviceName.take(64)
        )
        peers[peer.id] = peer
        touch()
        return peer
    }

    fun detach(peerId: String) {
        val peer = peers.remove(peerId) ?: return
        touch()
        broadcastExcept(peerId, Protocol.Types.PEER, JsonObject().apply {
            addProperty("event", "left")
            addProperty("peerId", peer.id)
            addProperty("role", peer.role)
        })
    }

    fun send(peer: HostPeer?, type: String, data: JsonObject): Boolean {
        if (peer == null || !peer.socket.isOpen) return false
        return try {
            peer.socket.send(Wire.envelope(type, peer.session.token, data))
        } catch (e: RuntimeException) {
            Log.w(TAG, "room $roomId: send failed: ${e.message}")
            false
        }
    }

    fun broadcastToRole(role: String, type: String, data: JsonObject) {
        for (peer in peers.values) {
            if (peer.role == role) send(peer, type, data)
        }
    }

    fun broadcastExcept(fromPeerId: String?, type: String, data: JsonObject) {
        for (peer in peers.values) {
            if (fromPeerId != null && peer.id == fromPeerId) continue
            send(peer, type, data)
        }
    }

    /** Relay to every peer except `from`. */
    fun relay(from: HostPeer, msg: JsonObject) {
        val type = msg.string("type").orEmpty()
        if (!Wire.isRelayed(type)) {
            send(from, Protocol.Types.ERROR, Wire.errorCode("not_relayable", "type $type is not relayed"))
            return
        }
        val others = peers.values.filter { it.id != from.id }
        if (others.isEmpty()) {
            send(from, Protocol.Types.ERROR, Wire.errorCode("no_peer", "Nobody else is in this room yet"))
            return
        }
        val payload = Wire.envelopeWith(
            type = type,
            id = msg.string("id") ?: UUID.randomUUID().toString(),
            ts = msg.number("ts") ?: System.currentTimeMillis(),
            token = from.session.token,
            data = msg.obj("data") ?: JsonObject()
        )
        for (peer in others) {
            if (!peer.socket.isOpen) continue
            try {
                peer.socket.send(payload)
            } catch (e: RuntimeException) {
                Log.w(TAG, "room $roomId: relay failed: ${e.message}")
            }
        }
        touch()
    }

    fun touch() {
        lastActivity = System.currentTimeMillis()
    }

    /** Housekeeping: drop expired sessions and keep an unused PIN fresh. */
    fun sweep() {
        val now = System.currentTimeMillis()
        for (session in sessions.values) {
            if (session.expiresAt < now) {
                val live = peers.values.any { it.session.sid == session.sid }
                if (!live) sessions.remove(session.sid)
            }
        }
        if (!pinValid && hasReceiver && !anyLiveSenderSession()) {
            // Nobody is paired yet: keep the TV screen alive with a fresh PIN.
            rotatePin()
        }
    }

    fun anyLiveSenderSession(): Boolean {
        val now = System.currentTimeMillis()
        return sessions.values.any { it.role == ROLE_SENDER && it.expiresAt > now }
    }

    fun closeAll(reason: String?) {
        for (peer in peers.values) {
            try {
                peer.socket.close(1001, reason ?: "server shutting down")
            } catch (e: RuntimeException) {
                Log.d(TAG, "close failed: ${e.message}")
            }
        }
        peers.clear()
        sessions.clear()
    }

    companion object {
        private const val TAG = "SacHost"
    }
}

class HostRegistry {

    val secret: ByteArray = HostAuth.newSecret()

    private val rooms = ConcurrentHashMap<String, HostRoom>()

    fun create(deviceName: String?): HostRoom {
        var roomId = HostAuth.newRoomId()
        var guard = 0
        while (rooms.containsKey(roomId) && guard++ < 50) roomId = HostAuth.newRoomId()
        val room = HostRoom(roomId, deviceName ?: "Samsung TV", secret)
        rooms[roomId] = room
        Log.i(TAG, "room $roomId created for \"${room.deviceName}\"")
        return room
    }

    fun get(roomId: String?): HostRoom? {
        if (roomId.isNullOrBlank()) return null
        return rooms[roomId.trim().uppercase()]
    }

    fun require(roomId: String?): HostRoom =
        get(roomId) ?: throw HostPairException(
            "room_not_found",
            "No such room, is the TV app running?"
        )

    /** The busiest recent room, which is the one a phone writing to /api/info means. */
    fun mostRecent(): HostRoom? = rooms.values.maxByOrNull { it.lastActivity }

    fun active(): HostRoom? {
        val room = mostRecent() ?: return null
        if (System.currentTimeMillis() - room.lastActivity > HostConfig.ROOM_IDLE_MS) return null
        return room
    }

    fun sweep() {
        val now = System.currentTimeMillis()
        for (room in rooms.values) {
            room.sweep()
            if (room.peerCount == 0 && now - room.lastActivity > HostConfig.ROOM_IDLE_MS) {
                rooms.remove(room.roomId)
                Log.i(TAG, "room ${room.roomId} dropped after ${(now - room.lastActivity) / 60000} min idle")
            }
        }
    }

    fun summaries(): List<HostRoomSummary> {
        val now = System.currentTimeMillis()
        return rooms.values
            .filter { room ->
                // Show what a person can act on: a TV connected now, or one that
                // was here in the last ten minutes.
                room.hasReceiver || now - room.lastActivity < 10 * 60 * 1000
            }
            .sortedByDescending { it.lastActivity }
            .map { room ->
                HostRoomSummary(
                    roomId = room.roomId,
                    deviceName = room.deviceName,
                    pin = room.pin,
                    pinExpiresAt = room.pinExpiresAt,
                    hasReceiver = room.hasReceiver,
                    senderConnected = room.senderCount() > 0,
                    lastActivity = room.lastActivity
                )
            }
    }

    fun stats(): HostStats = HostStats(
        rooms = rooms.size,
        peers = rooms.values.sumOf { it.peerCount }
    )

    fun closeAll(reason: String?) {
        for (room in rooms.values) room.closeAll(reason)
        rooms.clear()
    }

    companion object {
        private const val TAG = "SacHost"
    }
}

data class HostStats(val rooms: Int, val peers: Int)

data class HostRoomSummary(
    val roomId: String,
    val deviceName: String,
    val pin: String,
    val pinExpiresAt: Long,
    val hasReceiver: Boolean,
    val senderConnected: Boolean,
    val lastActivity: Long
)

/** What the UI watches: is the server up, where is it, which TVs are waiting. */
data class HostState(
    val running: Boolean = false,
    val port: Int = HostConfig.PORT,
    val address: String? = null,
    val error: String? = null,
    val rooms: List<HostRoomSummary> = emptyList(),
    val clients: Int = 0
)
