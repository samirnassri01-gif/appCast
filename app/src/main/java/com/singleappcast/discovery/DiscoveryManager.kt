package com.singleappcast.discovery

import android.content.Context
import android.util.Log
import com.singleappcast.net.PairingClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Merges mDNS and SSDP results into one list, and asks each hit's /api/info so
 * a row can show the TV's own name and whether a pairing room is actually open.
 * Nothing here is a hardcoded list of devices.
 */
class DiscoveryManager(
    context: Context,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val api = PairingClient()

    private val _targets = MutableStateFlow<List<ReceiverTarget>>(emptyList())
    val targets: StateFlow<List<ReceiverTarget>> = _targets.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val probed = mutableSetOf<String>()
    private var nsd: NsdDiscovery? = null
    private var ssdp: SsdpDiscovery? = null
    private var stopJob: Job? = null
    private var running = false

    fun start() {
        if (running) return
        running = true
        _searching.value = true
        nsd = NsdDiscovery(appContext, { target -> add(target) }, { Log.d(TAG, it) }).also { it.start() }
        ssdp = SsdpDiscovery(appContext, { target -> add(target) }, { Log.d(TAG, it) }).also { it.start() }
        stopJob?.cancel()
        stopJob = scope.launch {
            delay(4500)
            _searching.value = false
        }
    }

    fun refresh() {
        stop()
        _targets.value = emptyList()
        probed.clear()
        start()
    }

    fun stop() {
        running = false
        nsd?.stop()
        ssdp?.stop()
        nsd = null
        ssdp = null
        _searching.value = false
        stopJob?.cancel()
    }

    private fun add(target: ReceiverTarget) {
        if (target.host.isBlank() || target.port <= 0) return
        if (target.kind == TargetKind.GOOGLECAST && target.port == 8009) {
            // 8009 is the Cast control port, not HTTP: do not probe it.
            merge(target.copy(name = target.name ?: "Chromecast"))
            return
        }
        merge(target)
        probe(target)
    }

    private fun merge(target: ReceiverTarget) {
        _targets.update { list ->
            val existing = list.firstOrNull { it.id == target.id }
            if (existing == null) {
                list + target
            } else {
                list.map {
                    if (it.id != target.id) it
                    else it.copy(
                        name = target.name ?: it.name,
                        roomId = target.roomId ?: it.roomId,
                        kind = target.kind,
                        tls = target.tls || it.tls
                    )
                }
            }
        }
    }

    private fun probe(target: ReceiverTarget) {
        if (target.kind != TargetKind.SINGLE_APP_CAST) return
        if (!probed.add(target.id)) return
        scope.launch {
            val info = api.info(target.host, target.port, target.tls)
            if (info == null) {
                Log.d(TAG, "no /api/info at ${target.id}")
                return@launch
            }
            val room = info.room
            merge(
                target.copy(
                    name = room?.deviceName ?: target.name,
                    roomId = room?.roomId,
                    tls = info.tls == true
                )
            )
        }
    }

    companion object {
        private const val TAG = "SacDiscovery"
    }
}
