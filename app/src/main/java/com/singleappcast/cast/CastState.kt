package com.singleappcast.cast

enum class SessionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    STREAMING,
    PAUSED,
    RECONNECTING,
    ERROR
}

enum class StreamMode {
    /** Normal path: WebRTC, H.264 or VP8 negotiated with the TV. */
    WEBRTC,

    /** TV cannot decode WebRTC video: H.264/MPEG-TS over HTTP into avplay. */
    FALLBACK
}

enum class AudioStatus {
    OFF,
    ON,
    BLOCKED,
    SILENT
}

data class QualityStats(
    val bitrateKbps: Int = 0,
    val lossPercent: Double = 0.0,
    val rttMs: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0
)

data class CastUiState(
    val session: SessionState = SessionState.IDLE,
    val mode: StreamMode = StreamMode.WEBRTC,
    val audio: AudioStatus = AudioStatus.OFF,
    val audioDetail: String = "",
    val stats: QualityStats? = null,
    val qualityHeight: Int = 1080,
    val error: String? = null,
    val receiverName: String? = null,
    val fallbackUrl: String? = null,
    /** One-line proof the fallback stream is alive: URL, port, bytes muxed. */
    val selfTest: String = "",
    /** Live fallback line: measured fps, bitrate and capture-to-socket delay. */
    val fallbackLive: String = ""
)
