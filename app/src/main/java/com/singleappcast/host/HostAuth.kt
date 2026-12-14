package com.singleappcast.host

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Mirror of `server/src/auth.js`.
 *
 * Tokens are `sid.signature` where
 *   sid       = 16 random bytes, hex  (looks up the session record)
 *   signature = HMAC-SHA256(serverSecret, "sid|roomId|role|expiresAt")
 *
 * The PIN is only the *entry* secret: knowing it once buys a session token.
 * The session token is what every WebSocket message is checked against, so a
 * PIN handed over on screen cannot be replayed after it rotates.
 *
 * The output must stay byte-identical to the Node server, because a TV that
 * pairs against this phone and a phone that pairs against a PC server use the
 * same code path on the TV side.
 */
object HostAuth {

    private val random = SecureRandom()

    /** Crockford-style base32, no vowels, no 0/O/1/I: easy to read off a TV. */
    private const val ROOM_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val HEX = "0123456789abcdef"

    private val SID_PATTERN = Regex("^[0-9a-f]{32}$")
    private val SIG_PATTERN = Regex("^[0-9a-f]{64}$")

    /** 32 random bytes; the HMAC key lives in memory only, never on disk. */
    fun newSecret(): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    /** 6 digits, first digit non-zero so the TV can show it without padding. */
    fun newPin(): String = (100000 + random.nextInt(900000)).toString()

    fun newRoomId(): String {
        val bytes = ByteArray(6).also { random.nextBytes(it) }
        val out = StringBuilder(6)
        for (b in bytes) {
            out.append(ROOM_ALPHABET[(b.toInt() and 0xFF) % ROOM_ALPHABET.length])
        }
        return out.toString()
    }

    fun newSid(): String = ByteArray(16).also { random.nextBytes(it) }.toHex()

    fun sign(secret: ByteArray, sid: String, roomId: String, role: String, expiresAt: Long): String =
        hmacHex(secret, sid + "|" + roomId + "|" + role + "|" + expiresAt.toString())

    fun makeToken(secret: ByteArray, roomId: String, role: String, expiresAt: Long): IssuedToken {
        val sid = newSid()
        return IssuedToken(sid, sid + "." + sign(secret, sid, roomId, role, expiresAt))
    }

    fun splitToken(token: String?): TokenParts? {
        if (token == null) return null
        val dot = token.indexOf('.')
        if (dot <= 0) return null
        val sid = token.substring(0, dot)
        val sig = token.substring(dot + 1)
        if (!SID_PATTERN.matches(sid)) return null
        if (!SIG_PATTERN.matches(sig)) return null
        return TokenParts(sid, sig)
    }

    fun verifySignature(
        secret: ByteArray,
        token: String,
        roomId: String,
        role: String,
        expiresAt: Long
    ): Boolean {
        val parts = splitToken(token) ?: return false
        val expected = sign(secret, parts.sid, roomId, role, expiresAt)
        return constantTimeEquals(parts.sig, expected)
    }

    /** Constant-time compare of two short strings (used for the PIN). */
    fun safeEqual(a: String, b: String): Boolean = constantTimeEquals(a, b)

    /** `Sec-WebSocket-Accept` for the RFC 6455 handshake. */
    fun sha1Base64(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(digest)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val left = a.toByteArray(Charsets.UTF_8)
        val right = b.toByteArray(Charsets.UTF_8)
        if (left.size != right.size) return false
        return MessageDigest.isEqual(left, right)
    }

    private fun hmacHex(key: ByteArray, text: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(text.toByteArray(Charsets.UTF_8)).toHex()
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return out.toString()
    }
}

data class IssuedToken(val sid: String, val token: String)

data class TokenParts(val sid: String, val sig: String)
