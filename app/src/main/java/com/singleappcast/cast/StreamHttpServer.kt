package com.singleappcast.cast

import android.util.Log
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Serves the fallback stream as `http://<phone>:<port>/live.ts`.
 *
 * A tiny HTTP/1.1 server: one request per connection, no keep-alive, no
 * ranges, no TLS. avplay opens it, gets an endless MPEG-TS body and plays it.
 * Slow clients are dropped instead of being allowed to stall the encoder.
 */
class StreamHttpServer(private val port: Int) {

    private data class Client(
        val socket: Socket,
        val queue: LinkedBlockingQueue<ByteArray>
    )

    private val clients = CopyOnWriteArrayList<Client>()
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        return try {
            serverSocket = ServerSocket(port).apply { reuseAddress = true }
            acceptThread = Thread({ acceptLoop() }, "sac-http").apply {
                isDaemon = true
                start()
            }
            true
        } catch (e: Exception) {
            running.set(false)
            Log.e(TAG, "cannot listen on $port", e)
            false
        }
    }

    private fun acceptLoop() {
        while (running.get()) {
            val socket = try {
                serverSocket?.accept() ?: break
            } catch (e: Exception) {
                if (running.get()) Log.w(TAG, "accept failed: ${e.message}")
                break
            }
            Thread({ handle(socket) }, "sac-http-client").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            val input: InputStream = BufferedInputStream(socket.getInputStream())
            val header = readHeader(input) ?: run {
                socket.close()
                return
            }
            val requestLine = header.lineSequence().firstOrNull().orEmpty()
            val path = requestLine.split(' ').getOrNull(1).orEmpty()
            val output: OutputStream = socket.getOutputStream()

            if (!path.startsWith("/live.ts")) {
                output.write(
                    "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII)
                )
                socket.close()
                return
            }

            output.write(
                buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: video/mp2t\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Connection: close\r\n")
                    append("\r\n")
                }.toByteArray(Charsets.US_ASCII)
            )
            output.flush()

            val client = Client(socket, LinkedBlockingQueue(240))
            clients.add(client)
            Log.i(TAG, "stream client connected from ${socket.inetAddress?.hostAddress}")

            while (running.get() && !socket.isClosed) {
                val packet = client.queue.take()
                output.write(packet)
                output.flush()
            }
        } catch (e: Exception) {
            Log.d(TAG, "client gone: ${e.message}")
        } finally {
            clients.removeAll { it.socket == socket }
            runCatching { socket.close() }
        }
    }

    private fun readHeader(input: InputStream): String? {
        val builder = StringBuilder()
        var last = -1
        while (true) {
            val current = input.read()
            if (current == -1) return if (builder.isEmpty()) null else builder.toString()
            builder.append(current.toChar())
            if (last == '\r'.code && current == '\n'.code && builder.endsWith("\r\n\r\n")) {
                return builder.toString()
            }
            if (builder.length > 8192) return builder.toString()
            last = current
        }
    }

    /** Called from the encoder thread. Never blocks: full clients skip a packet. */
    fun publish(packet: ByteArray) {
        for (client in clients) {
            if (!client.queue.offer(packet)) {
                Log.w(TAG, "client buffer full, dropping TS packet")
            }
        }
    }

    fun clientCount(): Int = clients.size

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        for (client in clients) {
            runCatching { client.socket.close() }
        }
        clients.clear()
        acceptThread?.interrupt()
        acceptThread = null
    }

    companion object {
        private const val TAG = "SacStream"

        /**
         * First usable IPv4 address, which is what the TV has to dial.
         *
         * A phone can hold several addresses at once (Wi-Fi, mobile data, a
         * VPN). A private LAN address wins, because that is the one the TV can
         * reach: a carrier address is behind NAT and goes nowhere.
         */
        fun localAddress(): String? {
            return runCatching {
                val all = NetworkInterface.getNetworkInterfaces().toList()
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<InetAddress>()
                    .filter { it is java.net.Inet4Address && !it.isLoopbackAddress }
                (all.firstOrNull { it.isSiteLocalAddress } ?: all.firstOrNull())?.hostAddress
            }.getOrNull()
        }
    }
}
