package com.singleappcast.cast

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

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
 * Frames come from SurfaceTextureHelper: it owns the SurfaceTexture the
 * VirtualDisplay renders into, and delivers each new frame to this class as a
 * VideoSink. That is the same path ScreenCapturerAndroid uses; only the
 * projection and the capture size come from outside.
 */
class ScreenShareCapturer(private val projection: MediaProjection) : VideoCapturer, VideoSink {

    private var surfaceHelper: SurfaceTextureHelper? = null
    private var observer: CapturerObserver? = null
    private var appContext: Context? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var surface: Surface? = null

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

        val displaySurface = Surface(helper.surfaceTexture)
        surface = displaySurface

        virtualDisplay = projection.createVirtualDisplay(
            "sac-screen",
            width,
            height,
            density(context),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            displaySurface,
            null,
            null
        )

        running = virtualDisplay != null
        capturerObserver.onCapturerStarted(running)
        if (!running) {
            releaseSurface()
            helper.stopListening()
        }
    }

    override fun stopCapture() {
        if (!running) return
        running = false
        virtualDisplay?.release()
        virtualDisplay = null
        surfaceHelper?.stopListening()
        releaseSurface()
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
        stopCaptureKeepObserver()
        captureWidth = width
        captureHeight = height
        captureFps = framerate
        startCapture(width, height, framerate)
    }

    /** Releases the display and its surface without telling the observer capture stopped. */
    private fun stopCaptureKeepObserver() {
        running = false
        virtualDisplay?.release()
        virtualDisplay = null
        surfaceHelper?.stopListening()
        releaseSurface()
    }

    override fun dispose() {
        stopCapture()
        surfaceHelper = null
        observer = null
        appContext = null
    }

    override fun isScreencast(): Boolean = true

    /** Called by SurfaceTextureHelper for every frame the VirtualDisplay renders. */
    override fun onFrame(frame: VideoFrame) {
        if (!running) return
        observer?.onFrameCaptured(frame)
    }

    private fun releaseSurface() {
        try {
            surface?.release()
        } catch (ignored: Exception) {
            // Already released.
        }
        surface = null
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
