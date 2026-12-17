package com.singleappcast.cast

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Serves the fallback stream as `http://<phone>:<port>/live.ts`.
 *
 * A tiny HTTP/1.1 server: one request per connection, no keep-alive, no
 * ranges, no TLS. avplay opens it, gets an endless MPEG-TS body and plays it.
 *
 * Low latency: the encoder hands over one access unit at a time, the client
 * thread writes it and flushes at once (TCP_NODELAY, a 64 KB buffer so one
 * frame is one syscall), and the backlog for a client is a handful of frames.
 * A slow client loses the oldest frames instead of building up seconds of
 * lag. Every write also records how long the frame took from capture to the
 * socket, which is the delay shown on the phone.
 */
class StreamHttpServer(private val port: Int) {

    private class Chunk(
        val data: ByteArray,
        val enqueuedUs: Long,
        val capturedUs: Long
    )

    private inner class Client(val socket: Socket) {
        /** A few frames at most; full means drop old frames, never grow. */
        val queue = LinkedBlockingDeque<Chunk>(MAX_BACKLOG_CHUNKS)
    }

    private val clients = CopyOnWriteArrayList<Client>()
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val dropped = AtomicLong(0)

    /** Called as a new client starts: ask for PAT/PMT and a keyframe at once. */
    @Volatile
    var onClientConnected: (() -> Unit)? = null

    private val metrics = Any()
    private var capSumUs = 0L
    private var capCount = 0L
    private var pipeSumUs = 0L
    private var pipeCount = 0L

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
            runCatching { socket.tcpNoDelay = true }
            runCatching { socket.sendBufferSize = SOCKET_SEND_BUFFER }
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
                output.flush()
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

            val client = Client(socket)
            clients.add(client)
            runCatching { onClientConnected?.invoke() }
            Log.i(TAG, "stream client connected from ${socket.inetAddress?.hostAddress}")

            val buffered = BufferedOutputStream(output, WRITE_BUFFER_BYTES)
            while (running.get() && !socket.isClosed) {
                val chunk = client.queue.takeFirst()
                buffered.write(chunk.data)
                buffered.flush()
                recordWrite(chunk)
            }
        } catch (e: InterruptedException) {
            // server stopping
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

    /**
     * Called from the encoder thread. Never blocks: a full client loses its
     * oldest frame and keeps the newest, so the picture stays live.
     */
    fun publish(data: ByteArray, capturedUs: Long) {
        if (data.isEmpty() || clients.isEmpty()) return
        val nowUs = System.nanoTime() / 1000
        for (client in clients) {
            val chunk = Chunk(data, nowUs, capturedUs)
            var stored = client.queue.offerLast(chunk)
            var guard = 0
            while (!stored && guard < MAX_BACKLOG_CHUNKS) {
                guard += 1
                if (client.queue.pollFirst() != null) dropped.incrementAndGet()
                stored = client.queue.offerLast(chunk)
            }
            if (!stored) dropped.incrementAndGet()
        }
    }

    /** Records one frame's delay: enqueue to socket, and capture to socket. */
    private fun recordWrite(chunk: Chunk) {
        val nowUs = System.nanoTime() / 1000
        val pipeUs = nowUs - chunk.enqueuedUs
        val captureDelta = nowUs - chunk.capturedUs
        val captureUs = if (chunk.capturedUs > 0 &&
            captureDelta in MIN_CAPTURE_DELTA_US..MAX_CAPTURE_DELTA_US
        ) captureDelta else -1L
        synchronized(metrics) {
            if (pipeUs >= 0) {
                pipeSumUs += pipeUs
                pipeCount += 1
            }
            if (captureUs >= 0) {
                capSumUs += captureUs
                capCount += 1
            }
        }
    }

    /**
     * Average delay in ms over the frames written since the last call:
     * [0] capture frame timestamp to bytes on the socket (-1 when the encoder
     * timestamps are not on the system clock), [1] encoder output to bytes on
     * the socket. Reading resets the window.
     */
    fun takeLatencyMs(): LongArray {
        synchronized(metrics) {
            val capture = if (capCount > 0) capSumUs / capCount / 1000 else -1L
            val pipe = if (pipeCount > 0) pipeSumUs / pipeCount / 1000 else -1L
            capSumUs = 0
            capCount = 0
            pipeSumUs = 0
            pipeCount = 0
            return longArrayOf(capture, pipe)
        }
    }

    /** Frames discarded because a client was too slow, since the last read. */
    fun takeDroppedChunks(): Long = dropped.getAndSet(0L)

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

        /** At most this many access units waiting for one client (0.2 s at 30 fps). */
        private const val MAX_BACKLOG_CHUNKS = 6

        /** Small kernel-side queue: bytes sit there only a few tens of ms. */
        private const val SOCKET_SEND_BUFFER = 16 * 1024

        private const val WRITE_BUFFER_BYTES = 64 * 1024

        /** A capture timestamp older/newer than this is not the system clock. */
        private const val MIN_CAPTURE_DELTA_US = -200_000L
        private const val MAX_CAPTURE_DELTA_US = 10_000_000L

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
