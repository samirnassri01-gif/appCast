package com.singleappcast.cast

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import kotlin.math.abs
import kotlin.math.max

/**
 * Captures the audio the shared app is playing, through Android's playback
 * capture API (API 29+, the project's minSdk).
 *
 * What is and is not true about it, because the UI says the same thing:
 *  - the app must allow capture; DRM-protected playback refuses and the system
 *    hands back silence or refuses to start
 *  - this is *app* audio, never the phone microphone
 *  - when nothing is audible we report "silent" instead of pretending
 *
 * Frames are 20 ms of 24 kHz mono PCM16 and go to the receiver over a
 * WebRTC data channel; docs/LIMITATIONS.md explains why not over the audio track.
 */
class AppAudioCapture(
    private val context: Context,
    private val onFrame: (ByteArray) -> Unit,
    private val onStatus: (Status, String) -> Unit
) {
    enum class Status { STARTED, BLOCKED, SILENT, STOPPED, FAILED }

    @Volatile
    private var running = false
    private var record: AudioRecord? = null
    private var thread: Thread? = null

    private val sourceRate = 48_000
    private val targetRate = 24_000
    private val frameSamples = targetRate / 50 // 20 ms
    private var silentWindows = 0

    fun start(projection: MediaProjection): Boolean {
        if (running) return true
        return try {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sourceRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            val minBuffer = AudioRecord.getMinBufferSize(
                sourceRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = max(minBuffer, sourceRate * 2 / 25) // at least 40 ms

            val recorder = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setAudioPlaybackCaptureConfig(config)
                .build()

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                onStatus(Status.BLOCKED, "the system refused playback capture")
                return false
            }

            record = recorder
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                recorder.release()
                record = null
                onStatus(Status.BLOCKED, "recording did not start")
                return false
            }

            running = true
            silentWindows = 0
            onStatus(Status.STARTED, "")
            thread = Thread({ loop(recorder) }, "sac-app-audio").apply {
                isDaemon = true
                start()
            }
            true
        } catch (e: SecurityException) {
            onStatus(Status.BLOCKED, "capture permission refused: ${e.message}")
            false
        } catch (e: IllegalStateException) {
            onStatus(Status.BLOCKED, "capture unavailable: ${e.message}")
            false
        } catch (e: Exception) {
            onStatus(Status.FAILED, e.message ?: "audio capture failed")
            false
        }
    }

    private fun loop(recorder: AudioRecord) {
        val readBuffer = ShortArray(sourceRate / 25) // 40 ms at 48 kHz
        val out = ShortArray(frameSamples)
        var outIndex = 0
        var leftover: Int? = null

        fun push(sample: Int) {
            out[outIndex++] = sample.coerceIn(-32768, 32767).toShort()
            if (outIndex == frameSamples) {
                sendFrame(out)
                outIndex = 0
            }
        }

        while (running) {
            val read = recorder.read(readBuffer, 0, readBuffer.size)
            if (read <= 0) {
                if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                    onStatus(Status.FAILED, "audio read failed ($read)")
                    break
                }
                continue
            }

            var i = 0
            var peak = 0
            val carried = leftover
            leftover = null
            if (carried != null) {
                push((carried + readBuffer[0].toInt()) / 2)
                peak = max(peak, abs(carried))
                i = 1
            }
            while (i + 1 < read) {
                val a = readBuffer[i].toInt()
                val b = readBuffer[i + 1].toInt()
                peak = max(peak, max(abs(a), abs(b)))
                push((a + b) / 2)
                i += 2
            }
            if (i < read) leftover = readBuffer[i].toInt()

            trackSilence(peak)
        }
    }

    private fun sendFrame(samples: ShortArray) {
        if (!running) return
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            bytes[i * 2] = (v and 0xFF).toByte()
            bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        runCatching { onFrame(bytes) }
    }

    private fun trackSilence(peak: Int) {
        if (peak < 8) {
            silentWindows += 1
            if (silentWindows == 50) { // about two seconds of digital silence
                onStatus(Status.SILENT, "the shared app is not playing audio we can capture")
            }
        } else if (silentWindows > 0) {
            silentWindows = 0
            onStatus(Status.STARTED, "")
        }
    }

    fun stop() {
        running = false
        thread?.join(300)
        thread = null
        record?.let { recorder ->
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
        record = null
        onStatus(Status.STOPPED, "")
    }
}
