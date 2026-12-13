package com.singleappcast.cast

import android.content.Context
import android.media.projection.MediaProjection
import android.os.SystemClock
import android.util.Log
import com.singleappcast.core.IceServerDto
import com.singleappcast.core.Protocol
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStats
import org.webrtc.RTCStatsCollectorCallback
import org.webrtc.RTCStatsReport
import org.webrtc.RtpParameters
import org.webrtc.RtpSender
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Everything WebRTC on the sending side.
 *
 * - one PeerConnection per session, unified plan
 * - our own ScreenShareCapturer on a single MediaProjection
 * - app audio as 20 ms PCM frames over an unreliable data channel
 * - real stats: RTCStatsReport, not invented numbers
 */
class WebRtcEngine(
    private val context: Context,
    private val iceServers: List<IceServerDto>,
    private val listener: Listener
) {
    interface Listener {
        fun onLocalOffer(sdp: String)
        fun onLocalIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
        fun onConnectionState(state: SessionState, detail: String)
        fun onStats(stats: QualityStats)
        fun onAudio(status: AudioStatus, detail: String)
        fun onError(message: String)
    }

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var videoSender: RtpSender? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var capturer: ScreenShareCapturer? = null
    private var controlChannel: DataChannel? = null
    private var audioChannel: DataChannel? = null
    private var appAudio: AppAudioCapture? = null

    private var targetHeight = 1080
    private var lastBytesSent = 0L
    private var lastStatsAt = 0L
    private var paused = false
    private var disposed = false

    fun start(projection: MediaProjection, height: Int): Boolean {
        targetHeight = height
        return try {
            ensureFactory()
            val pc = createPeerConnection() ?: run {
                listener.onError("peer_connection_failed")
                return false
            }
            peerConnection = pc
            createDataChannels(pc)
            attachVideo(pc, projection)
            startAudio(projection)
            listener.onConnectionState(SessionState.CONNECTING, "negotiating")
            true
        } catch (e: Exception) {
            Log.e(TAG, "start failed", e)
            listener.onError(e.message ?: "webrtc_start_failed")
            false
        }
    }

    private fun ensureFactory() {
        if (factory != null) return
        // initialize() is process wide and safe to call again, but only one
        // factory per engine is ever created (ensureFactory returns early).
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val egl = EglBase.create()
        eglBase = egl
        val adm = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(false)
            .setUseHardwareNoiseSuppressor(false)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
    }

    private fun createPeerConnection(): PeerConnection? {
        val ice = iceServers.mapNotNull { dto ->
            val urls = dto.urls?.filter { it.isNotBlank() } ?: emptyList()
            if (urls.isEmpty()) null
            else PeerConnection.IceServer.builder(urls).createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = PeerConnection.IceTransportsType.ALL
        }
        return factory?.createPeerConnection(config, observer)
    }

    private fun createDataChannels(pc: PeerConnection) {
        controlChannel = pc.createDataChannel("sac-control", DataChannel.Init().apply { ordered = true })
        controlChannel?.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                val state = controlChannel?.state()
                Log.d(TAG, "control channel state: $state")
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                val text = String(bytes, Charsets.UTF_8)
                if (text == "keepalive") return
                Log.d(TAG, "control message: $text")
            }
        })

        // Audio is loss tolerant: a dropped 20 ms frame is a click, a retransmit
        // would be a stall. Unreliable + unordered is the right trade here.
        audioChannel = pc.createDataChannel("sac-audio", DataChannel.Init().apply {
            ordered = false
            maxRetransmits = 0
        })
    }

    private fun attachVideo(pc: PeerConnection, projection: MediaProjection) {
        val factory = factory ?: error("factory missing")
        val egl = eglBase ?: error("egl missing")
        val source = factory.createVideoSource(true)
        videoSource = source
        val helper = SurfaceTextureHelper.create("sac-capture", egl.eglBaseContext)
        surfaceHelper = helper
        val capture = ScreenShareCapturer(projection)
        capturer = capture
        capture.initialize(helper, context, source.capturerObserver)
        val track = factory.createVideoTrack("sac-video0", source)
        videoTrack = track
        track.setEnabled(!paused)
        videoSender = pc.addTrack(track, listOf("sac-stream"))
        val (width, height) = dimensionsFor(targetHeight)
        capture.startCapture(width, height, FRAME_RATE)
        applySenderParameters(targetHeight)
    }

    private fun startAudio(projection: MediaProjection) {
        val capture = AppAudioCapture(
            context = context,
            onFrame = { bytes -> sendAudioFrame(bytes) },
            onStatus = { status, detail ->
                listener.onAudio(
                    when (status) {
                        AppAudioCapture.Status.STARTED -> AudioStatus.ON
                        AppAudioCapture.Status.BLOCKED -> AudioStatus.BLOCKED
                        AppAudioCapture.Status.SILENT -> AudioStatus.SILENT
                        AppAudioCapture.Status.STOPPED -> AudioStatus.OFF
                        AppAudioCapture.Status.FAILED -> AudioStatus.BLOCKED
                    },
                    detail
                )
            }
        )
        appAudio = capture
        if (!capture.start(projection)) {
            listener.onAudio(AudioStatus.BLOCKED, "app audio capture is not available for this app")
        }
    }

    fun createOffer() {
        val pc = peerConnection ?: return
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) {
                pc.setLocalDescription(object : SdpObserver {
                    override fun onCreateSuccess(description: SessionDescription) {}
                    override fun onSetSuccess() {
                        listener.onLocalOffer(sdp.description)
                    }
                    override fun onCreateFailure(error: String) {
                        listener.onError("local_description_failed: $error")
                    }
                    override fun onSetFailure(error: String) {
                        listener.onError("local_description_failed: $error")
                    }
                }, sdp)
            }

            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String) {
                listener.onError("offer_failed: $error")
            }
            override fun onSetFailure(error: String) {
                listener.onError("offer_failed: $error")
            }
        }, MediaConstraints())
    }

    fun setRemoteAnswer(sdp: String) {
        val pc = peerConnection ?: return
        val description = SessionDescription(SessionDescription.Type.ANSWER, sdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) {}
            override fun onSetSuccess() {
                listener.onConnectionState(SessionState.CONNECTED, "answer applied")
                startStatsLoop()
            }
            override fun onCreateFailure(error: String) {}
            override fun onSetFailure(error: String) {
                listener.onError("remote_description_failed: $error")
            }
        }, description)
    }

    fun addRemoteIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        val pc = peerConnection ?: return
        runCatching { pc.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate)) }
            .onFailure { Log.w(TAG, "addIceCandidate failed: ${it.message}") }
    }

    fun setPaused(value: Boolean) {
        paused = value
        videoTrack?.setEnabled(!value)
        if (value) {
            // capture stops while paused; CastController restarts it on resume,
            // because AudioPlaybackCaptureConfiguration needs the projection
            appAudio?.stop()
        }
    }

    fun restartAudio(projection: MediaProjection) {
        if (appAudio == null) {
            startAudio(projection)
        } else if (appAudio?.start(projection) != true) {
            listener.onAudio(AudioStatus.BLOCKED, "app audio capture is not available for this app")
        }
    }

    fun applyQuality(height: Int) {
        targetHeight = height
        val (width, h) = dimensionsFor(height)
        capturer?.changeCaptureFormat(width, h, FRAME_RATE)
        applySenderParameters(height)
    }

    private fun applySenderParameters(height: Int) {
        val sender = videoSender ?: return
        val params: RtpParameters = sender.parameters
        params.encodings.forEach { encoding ->
            encoding.maxBitrateBps = if (height >= 1080) 6_000_000 else 2_500_000
            encoding.maxFramerate = FRAME_RATE
            encoding.scaleResolutionDownBy = 1.0
        }
        runCatching { sender.parameters = params }
            .onFailure { Log.w(TAG, "could not apply sender parameters: ${it.message}") }
    }

    private fun sendAudioFrame(frame: ByteArray) {
        val channel = audioChannel ?: return
        if (channel.state() != DataChannel.State.OPEN) return
        // Never queue more than ~1 s of audio: drop instead of drifting behind.
        if (channel.bufferedAmount() > MAX_AUDIO_BACKLOG) return
        runCatching {
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(frame), true))
        }
    }

    fun sendControl(payload: ByteArray): Boolean {
        val channel = controlChannel ?: return false
        if (channel.state() != DataChannel.State.OPEN) return false
        return runCatching {
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(payload), true))
        }.isSuccess
    }

    private fun startStatsLoop() {
        val pc = peerConnection ?: return
        lastStatsAt = 0
        lastBytesSent = 0
        pc.getStats(object : RTCStatsCollectorCallback {
            override fun onStatsDelivered(report: RTCStatsReport) {
                listener.onStats(parseStats(report))
                if (!disposed) {
                    handler.postDelayed({ startStatsLoop() }, STATS_INTERVAL_MS)
                }
            }
        })
    }

    private fun parseStats(report: RTCStatsReport): QualityStats {
        var outbound: RTCStats? = null
        var remoteInbound: RTCStats? = null
        for (stat in report.statsMap.values) {
            when (stat.type) {
                "outbound-rtp" -> if (outbound == null) outbound = stat
                "remote-inbound-rtp" -> if (remoteInbound == null) remoteInbound = stat
            }
        }
        val members = outbound?.members ?: emptyMap()
        val remoteMembers = remoteInbound?.members ?: emptyMap()
        val now = SystemClock.elapsedRealtime()

        val bytes = number(members["bytesSent"])?.toLong() ?: 0L
        val bitrate = if (lastStatsAt > 0 && now > lastStatsAt) {
            (((bytes - lastBytesSent).coerceAtLeast(0)) * 8.0 / (now - lastStatsAt)).toInt()
        } else 0
        lastBytesSent = bytes
        lastStatsAt = now

        val width = number(members["frameWidth"])?.toInt() ?: dimensionsFor(targetHeight).first
        val height = number(members["frameHeight"])?.toInt() ?: targetHeight
        val fps = number(members["framesPerSecond"])?.roundToInt() ?: 0
        val loss = number(remoteMembers["fractionLost"])?.times(100.0) ?: 0.0
        val rtt = number(remoteMembers["roundTripTime"])?.times(1000.0)?.toInt() ?: 0

        return QualityStats(
            bitrateKbps = bitrate,
            lossPercent = (loss * 10).roundToInt() / 10.0,
            rttMs = rtt,
            width = width,
            height = height,
            fps = fps
        )
    }

    private fun number(value: Any?): Double? = when (value) {
        null -> null
        is Double -> value
        is Float -> value.toDouble()
        is Int -> value.toDouble()
        is Long -> value.toDouble()
        is Number -> value.toDouble()
        else -> null
    }

    fun dimensionsFor(height: Int): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        val aspect = if (metrics.heightPixels > 0) {
            metrics.widthPixels.toDouble() / metrics.heightPixels.toDouble()
        } else 16.0 / 9.0
        val h = height
        var w = (h * aspect).toInt()
        if (w % 2 != 0) w += 1
        return w.coerceAtLeast(320) to h
    }

    fun stop() {
        disposed = true
        appAudio?.stop()
        appAudio = null
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        capturer = null
        runCatching { surfaceHelper?.dispose() }
        surfaceHelper = null
        runCatching { videoTrack?.dispose() }
        videoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { controlChannel?.close() }
        controlChannel = null
        runCatching { audioChannel?.close() }
        audioChannel = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        videoSender = null
    }

    fun dispose() {
        stop()
        runCatching { factory?.dispose() }
        factory = null
        runCatching { eglBase?.release() }
        eglBase = null
    }

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED ->
                    listener.onConnectionState(SessionState.STREAMING, state.name)
                PeerConnection.IceConnectionState.DISCONNECTED ->
                    listener.onConnectionState(SessionState.RECONNECTING, state.name)
                PeerConnection.IceConnectionState.FAILED ->
                    listener.onConnectionState(SessionState.ERROR, "ice_failed")
                PeerConnection.IceConnectionState.CLOSED ->
                    listener.onConnectionState(SessionState.IDLE, state.name)
                else -> listener.onConnectionState(SessionState.CONNECTING, state.name)
            }
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidate(candidate: IceCandidate) {
            listener.onLocalIce(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)
        }

        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: org.webrtc.MediaStream) {}
        override fun onRemoveStream(stream: org.webrtc.MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: org.webrtc.RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {}
    }

    companion object {
        private const val TAG = "SacWebRtc"
        private const val FRAME_RATE = 30
        private const val STATS_INTERVAL_MS = 1000L
        private const val MAX_AUDIO_BACKLOG = 512 * 1024L
        private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    }
}
