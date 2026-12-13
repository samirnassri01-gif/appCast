package com.singleappcast.discovery

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SSDP M-SEARCH fallback. The signalling server answers as
 * urn:singleappcast:device:1, so this path works even when mDNS is blocked by
 * the access point (which happens on plenty of home routers and guest Wi-Fi).
 */
class SsdpDiscovery(
    private val context: Context,
    private val onFound: (ReceiverTarget) -> Unit,
    private val onLog: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var lock: WifiManager.MulticastLock? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread({ run() }, "sac-ssdp").apply {
            isDaemon = true
            start()
        }
    }

    private fun run() {
        var socket: DatagramSocket? = null
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            lock = wifi?.createMulticastLock("sac-ssdp")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
            socket = DatagramSocket().apply { soTimeout = 700 }
            val group = InetAddress.getByName(GROUP)
            val search = buildSearch().toByteArray(Charsets.US_ASCII)
            repeat(3) { index ->
                if (!running.get()) return
                runCatching {
                    socket.send(DatagramPacket(search, search.size, group, PORT))
                }.onFailure { onLog("SSDP send failed: ${it.message}") }
                Thread.sleep(250L * (index + 1))
            }

            val deadline = System.currentTimeMillis() + WINDOW_MS
            val buffer = ByteArray(4096)
            while (running.get() && System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (timeout: java.net.SocketTimeoutException) {
                    continue
                }
                val text = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                parse(text)?.let(onFound)
            }
            onLog("SSDP sweep done")
        } catch (e: Exception) {
            onLog("SSDP failed: ${e.message}")
        } finally {
            runCatching { socket?.close() }
            runCatching { lock?.release() }
            lock = null
            running.set(false)
        }
    }

    private fun buildSearch(): String = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: $GROUP:$PORT\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: 2\r\n")
        append("ST: urn:singleappcast:device:1\r\n")
        append("USER-AGENT: SingleAppCast/1.0 Android\r\n")
        append("\r\n")
    }

    private fun parse(response: String): ReceiverTarget? {
        if (!response.startsWith("HTTP/1.1 200", ignoreCase = true)) return null
        val headers = response.lines()
            .mapNotNull { line ->
                val index = line.indexOf(':')
                if (index <= 0) null else line.substring(0, index).trim().uppercase() to
                    line.substring(index + 1).trim()
            }
            .toMap()
        val location = headers["LOCATION"] ?: return null
        val url = runCatching { URL(location) }.getOrNull() ?: return null
        val host = url.host ?: return null
        val port = if (url.port > 0) url.port else 8080
        return ReceiverTarget(
            host = host,
            port = port,
            name = null,
            kind = TargetKind.SINGLE_APP_CAST,
            origin = "ssdp"
        )
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
        runCatching { lock?.release() }
        lock = null
    }

    companion object {
        private const val GROUP = "239.255.255.250"
        private const val PORT = 1900
        private const val WINDOW_MS = 3500L
    }
}
