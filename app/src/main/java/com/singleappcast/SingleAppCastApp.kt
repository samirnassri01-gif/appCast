package com.singleappcast

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.singleappcast.cast.CastController
import com.singleappcast.core.Prefs
import com.singleappcast.host.HostServer

class SingleAppCastApp : Application() {

    lateinit var controller: CastController
        private set
    lateinit var prefs: Prefs
        private set

    /**
     * The signalling server that runs on this phone. It lives at process level
     * (not in an Activity) so it keeps serving while the screen is off and the
     * cast is running: the foreground CastService keeps this process alive.
     */
    lateinit var host: HostServer
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        controller = CastController(this)
        createNotificationChannel()

        host = HostServer(addressProvider = { HostServer.lanAddress(this) })
        if (prefs.hostServerEnabled) {
            val started = host.start()
            Log.i(TAG, if (started) "phone hosting signalling" else "signalling server did not start")
        }
    }

    /** Start or stop the embedded server, remembering the choice. */
    fun setHostEnabled(enabled: Boolean) {
        prefs.hostServerEnabled = enabled
        if (enabled) host.start() else host.stop()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_CASTING,
            getString(R.string.notif_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_text)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "SacApp"
        const val CHANNEL_CASTING = "casting"

        lateinit var instance: SingleAppCastApp
            private set
    }
}
