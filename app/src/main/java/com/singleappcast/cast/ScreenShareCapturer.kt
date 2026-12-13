package com.singleappcast.cast

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.WindowManager
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame

/**
 * A VideoCapturer that mirrors a MediaProjection into WebRTC frames.
 *
 * Why not org.webrtc.ScreenCapturerAndroid? That class calls
 * MediaProjectionManager.getMediaProjection() itself, from the consent Intent.
 * This project needs exactly one MediaProjection instance, shared by the video
 * capturer, the app-audio capture and the H.264 fallback encoder, because the
 * consent token is meant to be used once. So the projection is created by the
 * foreground service and handed in here.
 *
 * The capture size is chosen by us, which is what makes the 720p / 1080p
 * selector real: the VirtualDisplay is recreated at the requested size.
 */
class ScreenShareCapturer(private val projection: MediaProjection) :
    VideoCapturer, SurfaceTextureHelper.OnTextureFrameAvailableListener {

    private var surfaceHelper: SurfaceTextureHelper? = null
    private var observer: CapturerObserver? = null
    private var appContext: Context? = null
    private var virtualDisplay: VirtualDisplay? = null

    @Volatile
    private var running = false

    private var captureWidth = 1280
    private var captureHeight = 720
    private var captureFps = 30

    override fun initialize(
        surfaceTextureHelper: SurfaceTextureHelper,
        applicationContext: Context,
        capturerObserver: CapturerObserver
    ) {
        surfaceHelper = surfaceTextureHelper
        appContext = applicationContext
        observer = capturerObserver
    }

    override fun startCapture(width: Int, height: Int, framerate: Int) {
        if (running) return
        val helper = surfaceHelper ?: error("initialize() must be called before startCapture()")
        val context = appContext ?: error("initialize() must be called before startCapture()")
        val capturerObserver = observer ?: error("initialize() must be called before startCapture()")

        captureWidth = width
        captureHeight = height
        captureFps = framerate

        helper.setTextureSize(width, height)
        helper.startListening(this)

        val densityDpi = density(context)
        virtualDisplay = projection.createVirtualDisplay(
            "sac-screen",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            helper.surface,
            null,
            null
        )
        running = virtualDisplay != null
        capturerObserver.onCapturerStarted(running)
    }

    override fun stopCapture() {
        if (!running) return
        running = false
        virtualDisplay?.release()
        virtualDisplay = null
        surfaceHelper?.stopListening()
        observer?.onCapturerStopped()
    }

    override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) {
        if (!running) {
            captureWidth = width
            captureHeight = height
            captureFps = framerate
            return
        }
        if (width == captureWidth && height == captureHeight && framerate == captureFps) return
        // Recreate the virtual display at the new size; the encoder keeps running.
        running = false
        virtualDisplay?.release()
        virtualDisplay = null
        surfaceHelper?.stopListening()
        startCapture(width, height, framerate)
    }

    override fun dispose() {
        stopCapture()
        surfaceHelper = null
        observer = null
        appContext = null
    }

    override fun isScreencast(): Boolean = true

    override fun onTextureFrameAvailable(oesTextureId: Int, transformMatrix: FloatArray?, timestampNs: Long) {
        if (!running) return
        val helper = surfaceHelper ?: return
        val capturerObserver = observer ?: return
        val buffer = helper.createTextureBuffer(captureWidth, captureHeight, transformMatrix) ?: return
        val frame = VideoFrame(buffer, 0, timestampNs / 1_000_000L)
        try {
            capturerObserver.onFrameCaptured(frame)
        } finally {
            frame.release()
        }
    }

    private fun density(context: Context): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(metrics)
        return if (metrics.densityDpi > 0) metrics.densityDpi else DisplayMetrics.DENSITY_HIGH
    }

    val currentWidth: Int get() = captureWidth
    val currentHeight: Int get() = captureHeight
}
