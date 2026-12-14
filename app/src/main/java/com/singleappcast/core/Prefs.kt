package com.singleappcast.core

import android.content.Context
import androidx.core.content.edit

/** Small, boring preference store. Nothing secret is kept here. */
class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("sac_prefs", Context.MODE_PRIVATE)

    var lastHost: String?
        get() = sp.getString(KEY_HOST, null)
        set(value) = sp.edit { putString(KEY_HOST, value) }

    var lastPort: Int
        get() = sp.getInt(KEY_PORT, 8080)
        set(value) = sp.edit { putInt(KEY_PORT, value) }

    var lastDeviceName: String?
        get() = sp.getString(KEY_DEVICE, null)
        set(value) = sp.edit { putString(KEY_DEVICE, value) }

    /** 720 or 1080. Stored because people pick one and keep it. */
    var preferredHeight: Int
        get() = sp.getInt(KEY_HEIGHT, 1080)
        set(value) = sp.edit { putInt(KEY_HEIGHT, value) }

    /**
     * The phone is its own signalling server unless the person turns it off to
     * use a computer or a NAS. Default on: that is the point of this mode.
     */
    var hostServerEnabled: Boolean
        get() = sp.getBoolean(KEY_HOST_SERVER, true)
        set(value) = sp.edit { putBoolean(KEY_HOST_SERVER, value) }

    fun rememberTarget(host: String, port: Int, deviceName: String?) {
        sp.edit {
            putString(KEY_HOST, host)
            putInt(KEY_PORT, port)
            if (deviceName != null) putString(KEY_DEVICE, deviceName)
        }
    }

    companion object {
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_DEVICE = "device"
        private const val KEY_HEIGHT = "height"
        private const val KEY_HOST_SERVER = "host_server"
    }
}
