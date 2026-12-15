package com.singleappcast.cast

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer

/**
 * Fallback path for TVs that cannot decode WebRTC video.
 *
 * The screen is encoded with MediaCodec (H.264/AVC) from a VirtualDisplay,
 * muxed into MPEG-TS by TsMuxer and served as `http://<phone>:<port>/live.ts`,
 * which avplay on the TV plays natively. Control (start / pause / stop) still
 * runs over the signalling WebSocket.
 *
 * Note: the original plan said RTP into avplay. Samsung's avplay has no
 * documented RTP input mode, so a progressive HTTP MPEG-TS stream is used
 * instead - the same container HLS uses, just not segmented. See
 * docs/LIMITATIONS.md.
 */
class FallbackEncoder(
    private val context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onFallbackStarted(url: String)
        fun onFallbackStopped()
        fun onFallbackError(message: String)
        fun onFallbackStats(kbps: Int, width: Int, height: Int)
    }

    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var drainThread: Thread? = null
    private var server: StreamHttpServer? = null
    private var muxer: TsMuxer? = null

    @Volatile
    private var running = false

    /** Access units handed to the muxer; stays 0 when the encoder never starts. */
    @Volatile
    private var frameCount = 0L
    private var lastBytesAt = 0L
    private var lastBytes = 0L
    private var widthPx = 1280
    private var heightPx = 720

    fun start(projection: MediaProjection, height: Int, fps: Int, port: Int): Boolean {
        if (running) return true
        val (width, heightResolved) = dimensionsFor(height)
        widthPx = width
        heightPx = heightResolved

        val http = StreamHttpServer(port)
        if (!http.start()) {
            listener.onFallbackError("stream_port_busy")
            return false
        }
        server = http

        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, widthPx, heightPx).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                setInteger(MediaFormat.KEY_BIT_RATE, if (heightPx >= 1080) 8_000_000 else 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(
                    MediaFormat.KEY_BITRATE_MODE,
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                )
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = encoder.createInputSurface()
            encoder.start()

            codec = encoder
            inputSurface = surface
            muxer = TsMuxer { packet -> http.publish(packet) }

            val density = density()
            virtualDisplay = projection.createVirtualDisplay(
                "sac-fallback",
                widthPx,
                heightPx,
                density,
                android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                null
            )

            running = true
            frameCount = 0L
            drainThread = Thread({ drain(encoder) }, "sac-avc-drain").apply {
                isDaemon = true
                start()
            }

            val host = StreamHttpServer.localAddress() ?: "127.0.0.1"
            listener.onFallbackStarted("http://$host:$port/live.ts")
            true
        } catch (e: Exception) {
            Log.e(TAG, "fallback encoder failed", e)
            stop()
            listener.onFallbackError(e.message ?: "encoder_failed")
            false
        }
    }

    private fun drain(encoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        val config = java.io.ByteArrayOutputStream()
        var pendingConfig = false

        while (running) {
            val index = try {
                encoder.dequeueOutputBuffer(info, 10_000)
            } catch (e: IllegalStateException) {
                break
            }
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> continue
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = encoder.outputFormat
                    format.getByteBuffer("csd-0")?.let { readBytes(it, config) }
                    format.getByteBuffer("csd-1")?.let { readBytes(it, config) }
                    pendingConfig = config.size() > 0
                    if (pendingConfig) muxer?.setCodecConfig(config.toByteArray())
                }
                index >= 0 -> {
                    val buffer: ByteBuffer = encoder.getOutputBuffer(index) ?: continue
                    try {
                        if (info.size > 0) {
                            val data = ByteArray(info.size)
                            buffer.position(info.offset)
                            buffer.get(data, 0, info.size)
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                config.write(data)
                                muxer?.setCodecConfig(config.toByteArray())
                            } else {
                                val keyframe = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                                muxer?.writeAccessUnit(data, info.presentationTimeUs, keyframe)
                                frameCount += 1
                                reportBitrate()
                            }
                        }
                    } finally {
                        encoder.releaseOutputBuffer(index, false)
                    }
                }
            }
        }
    }

    private fun reportBitrate() {
        val now = System.currentTimeMillis()
        val bytes = muxer?.bytesWritten ?: 0L
        if (lastBytesAt == 0L) {
            lastBytesAt = now
            lastBytes = bytes
            return
        }
        if (now - lastBytesAt >= 1000) {
            val kbps = ((bytes - lastBytes) * 8 / (now - lastBytesAt)).toInt()
            lastBytes = bytes
            lastBytesAt = now
            listener.onFallbackStats(kbps, widthPx, heightPx)
        }
    }

    private fun readBytes(buffer: ByteBuffer, out: java.io.ByteArrayOutputStream) {
        val duplicate = buffer.duplicate()
        val bytes = ByteArray(duplicate.remaining())
        duplicate.get(bytes)
        out.write(bytes)
    }

    private fun dimensionsFor(height: Int): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(metrics)
        val aspect = if (metrics.heightPixels > 0) {
            metrics.widthPixels.toDouble() / metrics.heightPixels
        } else 16.0 / 9.0
        var width = (height * aspect).toInt()
        if (width % 2 != 0) width += 1
        return width to height
    }

    private fun density(): Int {
        val metrics = DisplayMetrics()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(metrics)
        return if (metrics.densityDpi > 0) metrics.densityDpi else DisplayMetrics.DENSITY_HIGH
    }

    /** Freeze the encoder without tearing the HTTP stream down. */
    fun pause() {
        val encoder = codec ?: return
        runCatching {
            encoder.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 1)
            })
        }.onFailure { Log.w(TAG, "suspend not supported: ${it.message}") }
    }

    fun resume() {
        val encoder = codec ?: return
        runCatching {
            encoder.setParameters(Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, 0)
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            })
        }.onFailure { Log.w(TAG, "resume not supported: ${it.message}") }
    }

    fun stop() {
        running = false
        drainThread?.join(400)
        drainThread = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        codec?.let { encoder ->
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
        }
        codec = null
        runCatching { inputSurface?.release() }
        inputSurface = null
        server?.stop()
        server = null
        muxer = null
        listener.onFallbackStopped()
    }

    /** Access units written since start(); zero means no picture was produced. */
    fun framesWritten(): Long = frameCount

    /** TS bytes muxed so far, which is what the self-test reports. */
    fun bytesWritten(): Long = muxer?.bytesWritten ?: 0L

    /** avplay (or anything on the LAN) currently pulling the stream. */
    fun clientCount(): Int = server?.clientCount() ?: 0

    /**
     * Real check that the fallback port answers: a loopback TCP connect, so the
     * phone can say "listening" only when it is true.
     */
    fun isListening(port: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 250)
            true
        }
    }.getOrDefault(false)

    companion object {
        private const val TAG = "SacFallback"
    }
}
