package com.singleappcast.core

import com.google.gson.JsonObject

/**
 * Wire protocol shared with the Tizen receiver and the Node signalling server.
 * Keep the strings in sync with server/src/protocol.js and tizen/js/protocol.js.
 *
 * Envelope: { v, id, type, ts, token, data }
 */
object Protocol {
    const val VERSION = 1

    object Types {
        const val HELLO = "hello"
        const val PEER = "peer"
        const val OFFER = "offer"
        const val ANSWER = "answer"
        const val ICE = "ice"
        const val CONTROL = "control"
        const val STATS = "stats"
        const val STATUS = "status"
        const val BYE = "bye"
        const val ERROR = "error"
        const val PING = "ping"
        const val PONG = "pong"
        const val PIN = "pin"
    }

    object Control {
        const val START = "start"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val STOP = "stop"
        const val QUALITY = "quality"
        const val AUDIO = "audio"
        const val PLAY_FALLBACK = "play-fallback"
        const val STOP_FALLBACK = "stop-fallback"
        const val PROBE = "probe"
    }

    object Status {
        const val IDLE = "idle"
        const val CONNECTING = "connecting"
        const val CONNECTED = "connected"
        const val STREAMING = "streaming"
        const val PAUSED = "paused"
        const val RECONNECTING = "reconnecting"
        const val ERROR = "error"
    }

    /** Modes a receiver reports for itself in its hello/status payload. */
    object Mode {
        const val WEBRTC = "webrtc"
        const val FALLBACK = "fallback"
    }
}

data class Envelope(
    val v: Int = Protocol.VERSION,
    val id: String,
    val type: String,
    val ts: Long,
    val token: String,
    val data: JsonObject = JsonObject()
)

data class InfoResponse(
    val app: String? = null,
    val version: String? = null,
    val protocol: Int? = null,
    val lanAddress: String? = null,
    val port: Int? = null,
    val tls: Boolean? = null,
    val room: RoomInfo? = null
)

data class RoomInfo(
    val roomId: String? = null,
    val deviceName: String? = null,
    val active: Boolean? = null,
    val pinRequired: Boolean? = null,
    val wsUrl: String? = null,
    val senderConnected: Boolean? = null
)

data class PairResponse(
    val roomId: String? = null,
    val deviceName: String? = null,
    val token: String? = null,
    val tokenExpiresAt: Long? = null,
    val wsUrl: String? = null,
    val iceServers: List<IceServerDto>? = null
)

data class IceServerDto(val urls: List<String>? = null)

data class PairErrorResponse(
    val error: String? = null,
    val message: String? = null,
    val attemptsLeft: Int? = null,
    val retryAfterMs: Long? = null
)

data class IcePayload(
    val candidate: String? = null,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int? = null
)
