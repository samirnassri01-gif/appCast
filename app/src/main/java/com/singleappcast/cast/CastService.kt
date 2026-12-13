package com.singleappcast.cast

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.singleappcast.MainActivity
import com.singleappcast.R
import com.singleappcast.SingleAppCastApp

/**
 * Keeps the capture session alive in the foreground.
 *
 * Android 14 requires the projection to be obtained *after* the service is in
 * the foreground with the mediaProjection type, so the order here matters:
 * startForeground() first, then getMediaProjection().
 */
class CastService : Service() {

    private var projection: MediaProjection? = null

    private val controller: CastController
        get() = (application as SingleAppCastApp).controller

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                controller.stopStreaming()
                stopForegroundNow()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PAUSE -> {
                controller.pause()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                controller.resume()
                return START_NOT_STICKY
            }

            ACTION_START -> startCapture(intent)
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultData == null) {
            Log.e(TAG, "no projection result data")
            controller.onCaptureRefused()
            stopSelf()
            return
        }

        // Foreground first: on API 34+ getMediaProjection throws without it.
        startForegroundWithType()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = try {
            manager.getMediaProjection(resultCode, resultData)
        } catch (e: SecurityException) {
            Log.e(TAG, "projection refused", e)
            null
        }

        if (mediaProjection == null) {
            controller.onCaptureRefused()
            stopForegroundNow()
            stopSelf()
            return
        }

        projection = mediaProjection
        mediaProjection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "system revoked the projection")
                stopForegroundNow()
                stopSelf()
            }
        }, null)

        controller.attachProjection(mediaProjection)
    }

    private fun startForegroundWithType() {
        val notification = buildNotification()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, CastService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val name = controller.state.value.receiverName ?: getString(R.string.app_name)
        return NotificationCompat.Builder(this, SingleAppCastApp.CHANNEL_CASTING)
            .setContentTitle(getString(R.string.notif_title, name))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(R.drawable.ic_stat_cast)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_stop), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun stopForegroundNow() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        projection = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SacService"
        const val ACTION_START = "com.singleappcast.action.START"
        const val ACTION_STOP = "com.singleappcast.action.STOP"
        const val ACTION_PAUSE = "com.singleappcast.action.PAUSE"
        const val ACTION_RESUME = "com.singleappcast.action.RESUME"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val NOTIFICATION_ID = 4711

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, CastService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, CastService::class.java).setAction(action)
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, CastService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
