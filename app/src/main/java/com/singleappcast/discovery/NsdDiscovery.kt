package com.singleappcast.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.util.ArrayDeque

/**
 * mDNS discovery through NsdManager.
 *
 * Two service types are browsed:
 *  - _singleappcast._tcp  the receiver's own advertisement (if anything on the
 *                         network publishes it, for example an mDNS bridge)
 *  - _googlecast._tcp     every Cast device, so the list can tell the user
 *                         "this TV is a Chromecast, install the receiver app"
 *
 * NsdManager only resolves one service at a time on many devices, so resolves
 * are queued instead of fired in parallel.
 */
class NsdDiscovery(
    private val context: Context,
    private val onFound: (ReceiverTarget) -> Unit,
    private val onLog: (String) -> Unit
) {
    private val nsd: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val lock = Any()
    private val queue = ArrayDeque<Pending>()
    private var resolving = false

    private data class Pending(val info: NsdServiceInfo, val kind: TargetKind)

    fun start() {
        val manager = nsd ?: run {
            onLog("mDNS unavailable on this device")
            return
        }
        startType(manager, SERVICE_TYPE, TargetKind.SINGLE_APP_CAST)
        startType(manager, CAST_TYPE, TargetKind.GOOGLECAST)
    }

    private fun startType(manager: NsdManager, type: String, kind: TargetKind) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                onLog("mDNS browsing $serviceType")
            }

            override fun onServiceFound(info: NsdServiceInfo) {
                enqueue(manager, Pending(info, kind))
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                onLog("mDNS lost ${info.serviceName}")
            }

            override fun onDiscoveryStopped(serviceType: String) {
                onLog("mDNS stopped $serviceType")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                onLog("mDNS start failed for $serviceType (code $errorCode)")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                onLog("mDNS stop failed for $serviceType (code $errorCode)")
            }
        }
        listeners += listener
        runCatching {
            manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { onLog("mDNS discovery rejected: ${it.message}") }
    }

    private fun enqueue(manager: NsdManager, pending: Pending) {
        synchronized(lock) { queue.addLast(pending) }
        pump(manager)
    }

    private fun pump(manager: NsdManager) {
        val next: Pending
        synchronized(lock) {
            if (resolving) return
            if (queue.isEmpty()) return
            next = queue.removeFirst()
            resolving = true
        }
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                onLog("mDNS resolve failed for ${serviceInfo.serviceName} ($errorCode)")
                finish(manager)
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                val host = hostOf(serviceInfo)
                if (host.isNullOrBlank()) {
                    finish(manager)
                    return
                }
                val name = serviceInfo.serviceName
                    ?.removeSuffix(".")
                    ?.replace("._singleappcast._tcp", "")
                    ?.replace("._googlecast._tcp", "")
                    ?.trim()
                onFound(
                    ReceiverTarget(
                        host = host,
                        port = serviceInfo.port,
                        name = name,
                        kind = next.kind,
                        origin = "mdns"
                    )
                )
                finish(manager)
            }
        }
        runCatching { manager.resolveService(next.info, resolveListener) }
            .onFailure {
                onLog("mDNS resolve rejected: ${it.message}")
                finish(manager)
            }
    }

    private fun finish(manager: NsdManager) {
        synchronized(lock) { resolving = false }
        pump(manager)
    }

    @Suppress("DEPRECATION")
    private fun hostOf(info: NsdServiceInfo): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull()?.hostAddress ?: info.host?.hostAddress
        } else {
            info.host?.hostAddress
        }
    }

    fun stop() {
        val manager = nsd ?: return
        listeners.forEach { listener ->
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        listeners.clear()
        synchronized(lock) {
            queue.clear()
            resolving = false
        }
    }

    companion object {
        const val SERVICE_TYPE = "_singleappcast._tcp"
        const val CAST_TYPE = "_googlecast._tcp"
    }
}
