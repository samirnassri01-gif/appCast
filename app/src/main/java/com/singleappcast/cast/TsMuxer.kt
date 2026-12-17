package com.singleappcast.cast

import java.io.ByteArrayOutputStream

/**
 * A small MPEG-TS muxer for one H.264 elementary stream.
 *
 * Written by hand because the fallback path needs no dependencies: PAT + PMT
 * plus PES packets with PTS/DTS and PCR, packed into 188-byte transport
 * packets. avplay can play the result as a progressive HTTP stream.
 *
 * Not a general muxer. One program, one video stream, no audio.
 *
 * Latency: the sink gets the packets of one access unit in a single call, so
 * the HTTP server writes and flushes one frame at a time; PAT/PMT go out at
 * the start, every few seconds and whenever a new client asks for them, not
 * on every keyframe.
 */
class TsMuxer(private val sink: (ByteArray, Long) -> Unit) {

    private var byteCount = 0L
    private var ccPat = 0
    private var ccPmt = 0
    private var ccVideo = 0
    private var codecConfig: ByteArray? = null
    private var lastPsiAt = 0L
    private var basePtsUs = Long.MIN_VALUE

    /** Set when a client joins, so it gets PAT/PMT on the next frame. */
    @Volatile
    private var psiRequested = true

    fun setCodecConfig(config: ByteArray) {
        codecConfig = config.copyOf()
    }

    fun requestPsi() {
        psiRequested = true
    }

    /**
     * Muxes one access unit. [presentationTimeUs] is also handed to the sink,
     * which measures the delay from the capture timestamp to the socket.
     */
    @Synchronized
    fun writeAccessUnit(data: ByteArray, presentationTimeUs: Long, keyframe: Boolean) {
        if (data.isEmpty()) return
        val payload = ByteArrayOutputStream(data.size + 64)
        if (keyframe) {
            codecConfig?.let { payload.write(it) }
        }
        payload.write(data)

        // Rebase to the first frame: a long phone uptime would otherwise push
        // the 33-bit PTS through its wrap (26.5 h) in the middle of a cast.
        if (basePtsUs == Long.MIN_VALUE) basePtsUs = presentationTimeUs
        val pts = (presentationTimeUs - basePtsUs) * 90 / 1000

        val out = ByteArrayOutputStream(data.size + 256)

        // PAT/PMT at the start, on request, and every few seconds so a player
        // that joins mid-stream can still pick up the program.
        val now = System.currentTimeMillis()
        if (psiRequested || lastPsiAt == 0L || now - lastPsiAt >= PSI_INTERVAL_MS) {
            writePsi(out)
            lastPsiAt = now
            psiRequested = false
        }
        writePes(out, payload.toByteArray(), pts)

        val chunk = out.toByteArray()
        byteCount += chunk.size
        sink(chunk, presentationTimeUs)
    }

    private fun writePsi(out: ByteArrayOutputStream) {
        val pat = buildPat()
        val pmt = buildPmt()
        // The PAT belongs on PID 0. On anything else a player never finds the
        // program, and the picture never starts.
        writeSection(out, PID_PAT, pat)
        writeSection(out, PID_PMT, pmt)
    }

    private fun buildPat(): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(0x00) // table_id: program association
        body.write(0xB0)
        body.write(0x0D) // section_length = 13
        body.write(0x00); body.write(0x01) // transport_stream_id
        body.write(0xC1) // version 0, current_next 1
        body.write(0x00) // section_number
        body.write(0x00) // last_section_number
        body.write(0x00); body.write(0x01) // program_number
        body.write(0xE0 or (PID_PMT shr 8)); body.write(PID_PMT and 0xFF)
        return finishSection(body.toByteArray())
    }

    private fun buildPmt(): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(0x02) // table_id: program map
        body.write(0xB0)
        body.write(18) // section_length
        body.write(0x00); body.write(0x01) // program_number
        body.write(0xC1)
        body.write(0x00)
        body.write(0x00)
        body.write(0xE0 or (PID_VIDEO shr 8)); body.write(PID_VIDEO and 0xFF) // PCR_PID
        body.write(0xF0); body.write(0x00) // program_info_length = 0
        body.write(0x1B) // stream_type H.264
        body.write(0xE0 or (PID_VIDEO shr 8)); body.write(PID_VIDEO and 0xFF)
        body.write(0xF0); body.write(0x00) // ES_info_length = 0
        return finishSection(body.toByteArray())
    }

    /** Appends the MPEG-2 CRC32 to a section whose length bytes are already set. */
    private fun finishSection(section: ByteArray): ByteArray {
        val crc = crc32(section)
        val out = ByteArray(section.size + 4)
        System.arraycopy(section, 0, out, 0, section.size)
        out[out.size - 4] = ((crc shr 24) and 0xFF).toByte()
        out[out.size - 3] = ((crc shr 16) and 0xFF).toByte()
        out[out.size - 2] = ((crc shr 8) and 0xFF).toByte()
        out[out.size - 1] = (crc and 0xFF).toByte()
        return out
    }

    private fun writeSection(out: ByteArrayOutputStream, pid: Int, section: ByteArray) {
        val pointerField = byteArrayOf(0x00)
        val payload = ByteArray(pointerField.size + section.size)
        System.arraycopy(pointerField, 0, payload, 0, 1)
        System.arraycopy(section, 0, payload, 1, section.size)
        emit(out, pid, payloadUnitStart = true, payload = payload, pcr = null)
    }

    private fun writePes(out: ByteArrayOutputStream, accessUnit: ByteArray, pts: Long) {
        val header = ByteArrayOutputStream()
        header.write(0x00); header.write(0x00); header.write(0x01); header.write(0xE0)
        header.write(0x00); header.write(0x00) // PES_packet_length: 0 = unbounded (video)
        header.write(0x84) // marker bits, no scrambling, data_alignment_indicator
        header.write(0xC0) // PTS and DTS present
        header.write(0x0A) // PES_header_data_length
        writeTimestamp(header, PTS_PREFIX, pts)
        writeTimestamp(header, DTS_PREFIX, pts)
        header.write(accessUnit)
        // PCR on every access unit (30 per second): the TV can lock its clock
        // to the stream immediately instead of waiting for the next keyframe.
        emit(
            out,
            PID_VIDEO,
            payloadUnitStart = true,
            payload = header.toByteArray(),
            pcr = pts
        )
    }

    private fun writeTimestamp(out: ByteArrayOutputStream, prefix: Int, timestamp: Long) {
        val ts = timestamp and 0x1FFFFFFFFL
        out.write(((prefix shl 4) or (((ts shr 30) and 0x07) shl 1).toInt() or 0x01))
        out.write(((ts shr 22) and 0xFF).toInt())
        out.write(((((ts shr 15) and 0x7F) shl 1).toInt() or 0x01))
        out.write(((ts shr 7) and 0xFF).toInt())
        out.write((((ts and 0x7F) shl 1).toInt() or 0x01))
    }

    private fun emit(
        out: ByteArrayOutputStream,
        pid: Int,
        payloadUnitStart: Boolean,
        payload: ByteArray,
        pcr: Long?
    ) {
        var offset = 0
        var first = true
        while (offset < payload.size) {
            val remaining = payload.size - offset
            val cc = nextCounter(pid)
            val packet = ByteArray(188) { 0xFF.toByte() }
            packet[0] = 0x47
            packet[1] = (((if (payloadUnitStart && first) 0x40 else 0x00) or ((pid shr 8) and 0x1F))).toByte()
            packet[2] = (pid and 0xFF).toByte()

            val wantPcr = first && pcr != null
            val capacity = if (wantPcr) 176 else 184
            val payloadLen = minOf(remaining, capacity)
            val stuffing = capacity - payloadLen

            var headerEnd: Int
            if (wantPcr) {
                val afContentLen = 7 + stuffing
                packet[3] = (0x30 or (cc and 0x0F)).toByte() // adaptation + payload
                packet[4] = afContentLen.toByte() // adaptation_field_length
                packet[5] = 0x10 // PCR flag
                writePcr(packet, 6, pcr!!)
                for (i in 0 until stuffing) packet[12 + i] = 0xFF.toByte()
                headerEnd = 12 + stuffing
            } else if (payloadLen < 184) {
                val afContentLen = 183 - payloadLen
                packet[3] = (0x30 or (cc and 0x0F)).toByte()
                packet[4] = afContentLen.toByte()
                if (afContentLen > 0) {
                    packet[5] = 0x00 // flags: nothing set
                    for (i in 1 until afContentLen) packet[5 + i] = 0xFF.toByte()
                }
                headerEnd = 5 + afContentLen
            } else {
                packet[3] = (0x10 or (cc and 0x0F)).toByte() // payload only
                headerEnd = 4
            }

            System.arraycopy(payload, offset, packet, headerEnd, payloadLen)
            out.write(packet)
            offset += payloadLen
            first = false
        }
    }

    private fun writePcr(packet: ByteArray, at: Int, pcr90k: Long) {
        val base = pcr90k and 0x1FFFFFFFFL
        val ext = 0L
        packet[at] = (base shr 25).toByte()
        packet[at + 1] = (base shr 17).toByte()
        packet[at + 2] = (base shr 9).toByte()
        packet[at + 3] = (base shr 1).toByte()
        packet[at + 4] = ((((base and 0x01) shl 7) or 0x7E or ((ext shr 8) and 0x01))).toByte()
        packet[at + 5] = (ext and 0xFF).toByte()
    }

    private fun nextCounter(pid: Int): Int = when (pid) {
        PID_PAT -> (ccPat++).let { it and 0x0F }
        PID_PMT -> (ccPmt++).let { it and 0x0F }
        else -> (ccVideo++).let { it and 0x0F }
    }

    val bytesWritten: Long get() = byteCount

    companion object {
        const val PID_PAT = 0x0000
        const val PID_PMT = 0x1000
        const val PID_VIDEO = 0x0100

        private const val PTS_PREFIX = 0x03
        private const val DTS_PREFIX = 0x01

        /** PAT/PMT repeat interval; a new client also forces one at once. */
        private const val PSI_INTERVAL_MS = 5_000L

        private val CRC_TABLE = IntArray(256).also { table ->
            for (i in 0 until 256) {
                var crc = i shl 24
                for (j in 0 until 8) {
                    crc = if (crc and 0x80000000.toInt() != 0) {
                        (crc shl 1) xor 0x04C11DB7
                    } else {
                        crc shl 1
                    }
                }
                table[i] = crc
            }
        }

        fun crc32(data: ByteArray): Int {
            var crc = -1 // 0xFFFFFFFF
            for (b in data) {
                crc = (crc shl 8) xor CRC_TABLE[((crc shr 24) xor (b.toInt() and 0xFF)) and 0xFF]
            }
            return crc
        }
    }
}
