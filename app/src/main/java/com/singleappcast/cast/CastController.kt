package com.singleappcast.cast

import android.content.Context
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.gson.JsonObject
import com.singleappcast.core.Envelope
import com.singleappcast.core.IceServerDto
import com.singleappcast.core.Protocol
import com.singleappcast.net.SignallingClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The one place that knows how a session is going: signalling, the WebRTC
 * engine, the fallback encoder and the MediaProjection lifecycle.
 *
 * It is owned by the Application, so the UI can come and go while a cast keeps
 * running in the foreground service.
 */
class CastController(context: Context) {

    data class Session(
        val host: String,
        val port: Int,
        val roomId: String,
        val deviceName: String,
        val token: String,
        val wsUrl: String,
        val iceServers: List<IceServerDto>,
        val tls: Boolean = false
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private var session: Session? = null
    private var signalling: SignallingClient? = null
    private var engine: WebRtcEngine? = null
    private var fallback: FallbackEncoder? = null
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var remoteMode: StreamMode = StreamMode.WEBRTC
    private var paused = false

    fun note(message: String) {
        Log.d(TAG, message)
        _log.update { (it + message).takeLast(80) }
    }

    /* ------------------------------------------------------------- session */

    fun openSession(session: Session, deviceName: String) {
        closeSession(notifyRemote = false)
        this.session = session
        _state.update {
            it.copy(
                session = SessionState.CONNECTING,
                receiverName = session.deviceName,
                mode = StreamMode.WEBRTC,
                error = null,
                stats = null
            )
        }
        val client = SignallingClient(scope, SignallingListener())
        signalling = client
        client.connect(session.wsUrl, session.roomId, session.token, deviceName)
    }

    fun closeSession(notifyRemote: Boolean = true) {
        stopStreaming(notifyRemote = notifyRemote)
        signalling?.close()
        signalling = null
        session = null
        _state.update {
            it.copy(session = SessionState.IDLE, stats = null, audio = AudioStatus.OFF, error = null)
        }
    }

    val activeSession: Session? get() = session

    /* ------------------------------------------------------------ streaming */

    fun attachProjection(projection: MediaProjection) {
        this.projection = projection
        registerProjection(projection)
        val targetMode = remoteMode
        val height = _state.value.qualityHeight
        if (targetMode == StreamMode.FALLBACK) {
            startFallback(projection, height)
        } else {
            startWebRtc(projection, height)
        }
    }

    fun setQuality(height: Int) {
        _state.update { it.copy(qualityHeight = height) }
        when {
            engine != null -> engine?.applyQuality(height)
            fallback != null -> {
                val current = projection
                if (current != null) {
                    fallback?.stop()
                    fallback = null
                    startFallback(current, height)
                }
            }
        }
        signalling?.sendControl(Protocol.Control.QUALITY, mapOf("height" to height))
    }

    fun pause() {
        if (_state.value.session != SessionState.STREAMING) return
        paused = true
        engine?.setPaused(true)
        fallback?.pause()
        signalling?.sendControl(Protocol.Control.PAUSE)
        _state.update { it.copy(session = SessionState.PAUSED) }
    }

    fun resume() {
        if (_state.value.session != SessionState.PAUSED) return
        paused = false
        engine?.setPaused(false)
        projection?.let { engine?.restartAudio(it) }
        fallback?.resume()
        signalling?.sendControl(Protocol.Control.RESUME)
        _state.update { it.copy(session = SessionState.STREAMING) }
    }

    fun stopStreaming(notifyRemote: Boolean = true) {
        if (notifyRemote) signalling?.sendControl(Protocol.Control.STOP)
        engine?.stop()
        engine = null
        fallback?.stop()
        fallback = null
        audioCleanup()
        paused = false
        if (session != null) {
            _state.update {
                it.copy(
                    session = SessionState.CONNECTED,
                    stats = null,
                    audio = AudioStatus.OFF,
                    fallbackUrl = null
                )
            }
        }
    }

    fun onCaptureRefused() {
        stopStreaming(notifyRemote = true)
        _state.update { it.copy(session = SessionState.ERROR, error = "capture_refused") }
    }

    fun endCasting() {
        stopStreaming()
        closeSession()
    }

    private fun audioCleanup() {
        _state.update { it.copy(audio = AudioStatus.OFF, audioDetail = "") }
    }

    private fun registerProjection(projection: MediaProjection) {
        projectionCallback?.let { callback ->
            runCatching { projection.unregisterCallback(callback) }
        }
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                note("screen capture stopped by the system")
                handler.post {
                    stopStreaming(notifyRemote = true)
                    projectionCallback = null
                    this@CastController.projection = null
                    _state.update {
                        it.copy(
                            error = "capture_stopped",
                            session = SessionState.CONNECTED
                        )
                    }
                }
            }
        }
        projectionCallback = callback
        projection.registerCallback(callback, handler)
    }

    /* --------------------------------------------------------- webrtc path */

    private fun startWebRtc(projection: MediaProjection, height: Int) {
        val currentSession = session ?: return
        val engine = WebRtcEngine(appContext, currentSession.iceServers, EngineListener())
        this.engine = engine
        _state.update { it.copy(session = SessionState.CONNECTING, mode = StreamMode.WEBRTC) }
        val started = engine.start(projection, height)
        if (!started) {
            _state.update { it.copy(session = SessionState.ERROR, error = "webrtc_start_failed") }
            return
        }
        signalling?.sendControl(
            Protocol.Control.START,
            mapOf("height" to height, "mode" to Protocol.Mode.WEBRTC, "fps" to 30)
        )
        engine.createOffer()
    }

    /* ------------------------------------------------------- fallback path */

    private fun startFallback(projection: MediaProjection, height: Int) {
        fallback?.stop()
        val port = FALLBACK_PORT
        val encoder = FallbackEncoder(appContext, object : FallbackEncoder.Listener {
            override fun onFallbackStarted(url: String) {
                note("fallback stream at $url")
                _state.update { it.copy(fallbackUrl = url, mode = StreamMode.FALLBACK) }
                signalling?.sendControl(
                    Protocol.Control.PLAY_FALLBACK,
                    mapOf("url" to url, "height" to height)
                )
            }

            override fun onFallbackStopped() = Unit

            override fun onFallbackError(message: String) {
                note("fallback error: $message")
                _state.update { it.copy(error = "fallback_failed: $message") }
            }

            override fun onFallbackStats(kbps: Int, width: Int, height: Int) {
                _state.update {
                    it.copy(
                        stats = QualityStats(
                            bitrateKbps = kbps,
                            width = width,
                            height = height,
                            fps = 30
                        )
                    )
                }
            }
        })
        fallback = encoder
        val ok = encoder.start(projection, height, 30, port)
        if (ok) {
            _state.update { it.copy(session = SessionState.STREAMING, mode = StreamMode.FALLBACK) }
        }
    }

    /* ---------------------------------------------------------- signalling */

    private inner class SignallingListener : SignallingClient.Listener {
        override fun onSignallingOpen() {
            note("signalling connected")
            _state.update {
                if (it.session == SessionState.ERROR) it.copy(session = SessionState.CONNECTING)
                else it.copy(session = SessionState.CONNECTED)
            }
        }

        override fun onSignallingMessage(envelope: Envelope) {
            when (envelope.type) {
                Protocol.Types.HELLO -> {
                    val data = envelope.data
                    if (data.has("deviceName")) {
                        val name = data.get("deviceName").asString
                        _state.update { it.copy(receiverName = name) }
                    }
                    _state.update { it.copy(session = SessionState.CONNECTED) }
                }

                Protocol.Types.PEER -> {
                    val event = envelope.data.get("event")?.takeIf { !it.isJsonNull }?.asString
                    val role = envelope.data.get("role")?.takeIf { !it.isJsonNull }?.asString
                    if (role == "receiver" && event == "left") {
                        note("receiver disconnected")
                        stopStreaming(notifyRemote = false)
                        _state.update {
                            it.copy(session = SessionState.ERROR, error = "peer_left")
                        }
                    }
                }

                Protocol.Types.STATUS -> {
                    val mode = envelope.data.get("mode")?.takeIf { !it.isJsonNull }?.asString
                    val newMode = when (mode) {
                        Protocol.Mode.FALLBACK -> StreamMode.FALLBACK
                        Protocol.Mode.WEBRTC -> StreamMode.WEBRTC
                        else -> remoteMode
                    }
                    val currentProjection = projection
                    // Read the mode before any label update: setting it to FALLBACK
                    // first made the switch guard below impossible to pass, so the
                    // H.264 encoder never started. remoteMode still tracks the TV.
                    val previousMode = _state.value.mode
                    if (newMode != remoteMode) {
                        remoteMode = newMode
                    }
                    // The TV may have declared "fallback" already in its hello,
                    // so a mode change is not the trigger; the stream mode is.
                    if (newMode == StreamMode.FALLBACK &&
                        previousMode != StreamMode.FALLBACK &&
                        currentProjection != null
                    ) {
                        note("receiver asked for the fallback path")
                        // Label it first so a repeated STATUS cannot start it twice.
                        _state.update { it.copy(mode = StreamMode.FALLBACK) }
                        // No engine means there is nothing to tear down; the
                        // fallback still has to start.
                        if (engine != null) stopStreaming(notifyRemote = false)
                        startFallback(currentProjection, _state.value.qualityHeight)
                    } else if (previousMode != newMode) {
                        _state.update { it.copy(mode = newMode) }
                    }
                }

                Protocol.Types.ANSWER -> {
                    val sdp = envelope.data.get("sdp")?.asString ?: return
                    engine?.setRemoteAnswer(sdp)
                }

                Protocol.Types.ICE -> {
                    val candidate = envelope.data.get("candidate")?.asString ?: return
                    val mid = envelope.data.get("sdpMid")?.takeIf { !it.isJsonNull }?.asString
                    val line = envelope.data.get("sdpMLineIndex")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                    engine?.addRemoteIce(candidate, mid, line)
                }

                Protocol.Types.ERROR -> {
                    val code = envelope.data.get("code")?.asString ?: "error"
                    note("server error: $code")
                    if (code == "token_expired" || code == "token_mismatch" || code == "token_rejected") {
                        _state.update { it.copy(error = "session_expired") }
                    }
                }

                Protocol.Types.PIN -> Unit
                Protocol.Types.PONG -> Unit
            }
        }

        override fun onSignallingClosed(reason: String, willRetry: Boolean) {
            note("signalling closed: $reason (retry=$willRetry)")
            if (willRetry) {
                _state.update { it.copy(session = SessionState.RECONNECTING) }
            } else {
                stopStreaming(notifyRemote = false)
                _state.update { it.copy(session = SessionState.IDLE) }
            }
        }

        override fun onSignallingFailure(message: String) {
            note("signalling failure: $message")
        }
    }

    /* -------------------------------------------------------------- engine */

    private inner class EngineListener : WebRtcEngine.Listener {
        override fun onLocalOffer(sdp: String) {
            val data = JsonObject().apply { addProperty("sdp", sdp) }
            signalling?.send(Protocol.Types.OFFER, data)
        }

        override fun onLocalIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
            val data = JsonObject().apply {
                addProperty("candidate", candidate)
                if (sdpMid != null) addProperty("sdpMid", sdpMid)
                addProperty("sdpMLineIndex", sdpMLineIndex)
            }
            signalling?.send(Protocol.Types.ICE, data)
        }

        override fun onConnectionState(state: SessionState, detail: String) {
            note("peer state: $state ($detail)")
            if (paused && state == SessionState.STREAMING) return
            _state.update {
                when (state) {
                    SessionState.STREAMING -> it.copy(session = SessionState.STREAMING)
                    SessionState.ERROR -> it.copy(session = SessionState.ERROR, error = "ice_failed")
                    SessionState.RECONNECTING -> it.copy(session = SessionState.RECONNECTING)
                    else -> it.copy(session = state)
                }
            }
        }

        override fun onStats(stats: QualityStats) {
            _state.update { it.copy(stats = stats) }
        }

        override fun onAudio(status: AudioStatus, detail: String) {
            _state.update { it.copy(audio = status, audioDetail = detail) }
        }

        override fun onError(message: String) {
            note("webrtc error: $message")
            _state.update { it.copy(error = message) }
        }
    }

    companion object {
        private const val TAG = "SacController"

        /** avplay pulls http://<phone>:9090/live.ts in fallback mode. */
        const val FALLBACK_PORT = 9090
    }
}
