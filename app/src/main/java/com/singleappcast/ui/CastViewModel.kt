package com.singleappcast.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.singleappcast.R
import com.singleappcast.SingleAppCastApp
import com.singleappcast.cast.CastController
import com.singleappcast.discovery.DiscoveryManager
import com.singleappcast.discovery.ReceiverTarget
import com.singleappcast.discovery.TargetKind
import com.singleappcast.host.HostState
import com.singleappcast.net.PairOutcome
import com.singleappcast.net.PairingClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Host : Screen
    data object Home : Screen
    data object Manual : Screen
    data object Pairing : Screen
    data object Prep : Screen
    data object Cast : Screen
    data object Scanner : Screen
}

class CastViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = application as SingleAppCastApp
    private val controller: CastController = graph.controller
    private val prefs = graph.prefs
    private val api = PairingClient()
    private val discovery = DiscoveryManager(application, viewModelScope)

    val devices = discovery.targets
    val searching = discovery.searching
    val cast = controller.state
    val logs = controller.log

    /** The signalling server this phone is running, for the Host screen. */
    val hostState: StateFlow<HostState> = graph.host.state

    var screen by mutableStateOf<Screen>(
        if (graph.host.isRunning) Screen.Host else Screen.Home
    )
        private set

    /** The TV room on this phone whose PIN and QR are open on the Host screen. */
    var hostRoom by mutableStateOf<String?>(null)
        private set

    var selected by mutableStateOf<ReceiverTarget?>(null)
        private set
    var roomId by mutableStateOf<String?>(null)
        private set

    private val _pin = MutableStateFlow("")
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _pinError = MutableStateFlow<String?>(null)
    val pinError: StateFlow<String?> = _pinError.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    var manualHost by mutableStateOf(prefs.lastHost ?: "")
        private set
    var manualPort by mutableStateOf(prefs.lastPort.toString())
        private set
    var manualRoom by mutableStateOf("")
        private set

    var qualityHeight by mutableStateOf(prefs.preferredHeight)
        private set

    val deviceName: String = Build.MODEL ?: "Android"

    init {
        discovery.start()
    }

    /* -------------------------------------------------------- phone-as-server */

    fun toggleHostServer() {
        val enabled = !graph.host.isRunning
        graph.setHostEnabled(enabled)
        if (!enabled && screen == Screen.Host) hostRoom = null
    }

    fun retryHostServer() {
        graph.setHostEnabled(true)
    }

    fun selectHostRoom(roomId: String?) {
        hostRoom = roomId
    }

    fun openHost() {
        screen = Screen.Host
    }

    /** Leave the phone-as-server screen for the list of other servers. */
    fun openServers() {
        screen = Screen.Home
    }

    fun hostPairingUri(roomId: String, pin: String): String = graph.host.pairingUri(roomId, pin)

    /**
     * Pair with the TV that is waiting on this phone's own server. The request
     * goes over loopback through `/api/pair` exactly as a second phone would do
     * it, so the PIN, the lockout and the token rotation all behave the same.
     */
    fun pairWithHost(roomId: String) {
        if (_busy.value) return
        val targetRoom = roomId
        val pin = graph.host.pinFor(targetRoom)
        if (pin.isNullOrBlank()) {
            _notice.value = getApplication<Application>().getString(R.string.pair_room_gone)
            return
        }
        val port = graph.host.port
        _busy.value = true
        _pinError.value = null
        viewModelScope.launch {
            when (val outcome = api.pair(LOOPBACK, port, targetRoom, pin, deviceName)) {
                is PairOutcome.Success -> {
                    val response = outcome.response
                    val address = graph.host.address()
                    val wsUrl = response.wsUrl ?: "ws://$LOOPBACK:$port/ws"
                    val tvName = response.deviceName ?: "TV"
                    prefs.rememberTarget(address ?: LOOPBACK, port, tvName)
                    selected = ReceiverTarget(
                        host = address ?: LOOPBACK,
                        port = port,
                        name = tvName,
                        roomId = response.roomId ?: targetRoom,
                        kind = TargetKind.SINGLE_APP_CAST,
                        origin = HOST_ORIGIN
                    )
                    this@CastViewModel.roomId = response.roomId ?: targetRoom
                    controller.openSession(
                        CastController.Session(
                            host = address ?: LOOPBACK,
                            port = port,
                            roomId = response.roomId ?: targetRoom,
                            deviceName = tvName,
                            token = response.token.orEmpty(),
                            wsUrl = wsUrl,
                            iceServers = response.iceServers.orEmpty(),
                            tls = false
                        ),
                        deviceName
                    )
                    screen = Screen.Prep
                }

                is PairOutcome.Failure -> _notice.value = messageFor(outcome)
            }
            _busy.value = false
        }
    }

    /* ------------------------------------------------------------------ nav */

    fun refreshDevices() = discovery.refresh()

    fun openManual() {
        screen = Screen.Manual
    }

    fun updateManualHost(value: String) {
        manualHost = value.trim()
    }

    fun updateManualPort(value: String) {
        manualPort = value.filter { it.isDigit() }.take(5)
    }

    fun updateManualRoom(value: String) {
        manualRoom = value.uppercase().take(6)
    }

    fun connectManual() {
        val host = manualHost.trim()
        val port = manualPort.toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535) {
            _notice.value = getApplication<Application>().getString(R.string.manual_invalid)
            return
        }
        prefs.rememberTarget(host, port, null)
        selectDevice(
            ReceiverTarget(
                host = host,
                port = port,
                name = null,
                roomId = manualRoom.ifBlank { null },
                kind = TargetKind.SINGLE_APP_CAST,
                origin = "manual"
            )
        )
    }

    fun back() {
        screen = when (screen) {
            Screen.Manual, Screen.Scanner, Screen.Pairing -> Screen.Home
            Screen.Prep -> if (selected?.origin == HOST_ORIGIN) Screen.Host else Screen.Pairing
            Screen.Cast -> Screen.Prep
            else -> Screen.Host
        }
    }

    fun selectDevice(target: ReceiverTarget) {
        if (target.kind == TargetKind.GOOGLECAST) {
            _notice.value = getApplication<Application>().getString(R.string.home_chromecast_note)
            return
        }
        selected = target
        roomId = target.roomId
        _pin.value = ""
        _pinError.value = null
        _notice.value = null
        screen = Screen.Pairing
        if (roomId == null) {
            viewModelScope.launch {
                val info = api.info(target.host, target.port, target.tls)
                val room = info?.room
                if (room?.roomId != null) {
                    roomId = room.roomId
                    selected = target.copy(name = room.deviceName ?: target.name)
                } else {
                    _pinError.value = getApplication<Application>()
                        .getString(R.string.pair_room_gone)
                }
            }
        }
    }

    fun updatePin(value: String) {
        _pin.value = value.filter { it.isDigit() }.take(6)
        _pinError.value = null
    }

    fun submitPin() {
        val target = selected ?: return
        val room = roomId
        val pinValue = _pin.value
        if (room == null || pinValue.length != 6 || _busy.value) return
        _busy.value = true
        _pinError.value = null
        viewModelScope.launch {
            when (val outcome = api.pair(target.host, target.port, room, pinValue, deviceName, target.tls)) {
                is PairOutcome.Success -> {
                    val response = outcome.response
                    val wsUrl = response.wsUrl ?: "ws://${target.host}:${target.port}/ws"
                    prefs.rememberTarget(target.host, target.port, response.deviceName ?: target.name)
                    controller.openSession(
                        CastController.Session(
                            host = target.host,
                            port = target.port,
                            roomId = response.roomId ?: room,
                            deviceName = response.deviceName ?: target.name ?: "TV",
                            token = response.token.orEmpty(),
                            wsUrl = wsUrl,
                            iceServers = response.iceServers.orEmpty(),
                            tls = target.tls
                        ),
                        deviceName
                    )
                    screen = Screen.Prep
                }

                is PairOutcome.Failure -> _pinError.value = messageFor(outcome)
            }
            _busy.value = false
        }
    }

    private fun messageFor(failure: PairOutcome.Failure): String {
        val res = getApplication<Application>().resources
        return when (failure.code) {
            "pin_mismatch" -> res.getString(R.string.pair_wrong, failure.attemptsLeft ?: 0)
            "pin_locked" -> res.getString(R.string.pair_locked)
            "pin_expired" -> res.getString(R.string.pair_expired)
            "room_not_found" -> res.getString(R.string.pair_room_gone)
            "network" -> res.getString(R.string.error_network)
            "sender_busy" -> res.getString(R.string.error_busy)
            else -> res.getString(R.string.error_server)
        }
    }

    /* -------------------------------------------------------------- qr scan */

    fun openScanner() {
        screen = Screen.Scanner
    }

    fun onQrScanned(text: String) {
        val parsed = parsePairingUri(text)
        if (parsed == null) {
            _notice.value = getApplication<Application>().getString(R.string.scanner_bad)
            screen = Screen.Home
            return
        }
        _pin.value = parsed.pin
        roomId = parsed.room
        selected = ReceiverTarget(
            host = parsed.host,
            port = parsed.port,
            roomId = parsed.room,
            origin = "qr"
        )
        screen = Screen.Pairing
        submitPin()
    }

    private data class PairingLink(val host: String, val port: Int, val room: String, val pin: String)

    private fun parsePairingUri(text: String): PairingLink? {
        val uri = runCatching { Uri.parse(text.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("singleappcast", ignoreCase = true)) return null
        if (!uri.host.equals("pair", ignoreCase = true)) return null
        val host = uri.getQueryParameter("host") ?: return null
        val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8080
        val room = uri.getQueryParameter("room") ?: return null
        val pinValue = uri.getQueryParameter("pin") ?: return null
        if (pinValue.length != 6) return null
        return PairingLink(host, port, room.uppercase(), pinValue)
    }

    /* ------------------------------------------------------------- capture */

    fun onCaptureGranted() {
        screen = Screen.Cast
    }

    fun onCaptureDenied() {
        screen = Screen.Prep
        _notice.value = getApplication<Application>().getString(R.string.action_cancel)
    }

    fun pause() = controller.pause()

    fun resume() = controller.resume()

    fun stopCasting() {
        controller.stopStreaming()
        screen = Screen.Prep
    }

    fun endSession() {
        controller.endCasting()
        selected = null
        roomId = null
        _pin.value = ""
        hostRoom = null
        screen = Screen.Host
    }

    fun setQuality(height: Int) {
        qualityHeight = height
        prefs.preferredHeight = height
        controller.setQuality(height)
    }

    fun clearNotice() {
        _notice.value = null
    }

    override fun onCleared() {
        discovery.stop()
        super.onCleared()
    }

    companion object {
        /** The phone talks to its own server over loopback. */
        const val LOOPBACK = "127.0.0.1"

        /** Where a target came from when this phone is the server. */
        const val HOST_ORIGIN = "host"
    }
}
