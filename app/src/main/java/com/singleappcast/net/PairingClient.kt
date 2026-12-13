package com.singleappcast.net

import com.google.gson.Gson
import com.singleappcast.core.InfoResponse
import com.singleappcast.core.PairErrorResponse
import com.singleappcast.core.PairResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * HTTP side of pairing: who is on this address, and trade the PIN for a
 * session token. Everything is plain JSON over the LAN.
 */
class PairingClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    private val gson = Gson()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun info(host: String, port: Int, tls: Boolean = false): InfoResponse? =
        withContext(Dispatchers.IO) {
            val url = "${scheme(tls)}://$host:$port/api/info"
            val request = Request.Builder().url(url).get().build()
            try {
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string() ?: return@use null
                    if (!response.isSuccessful) return@use null
                    gson.fromJson(body, InfoResponse::class.java)
                }
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            }
        }

    suspend fun pair(
        host: String,
        port: Int,
        roomId: String,
        pin: String,
        deviceName: String,
        tls: Boolean = false
    ): PairOutcome = withContext(Dispatchers.IO) {
        val url = "${scheme(tls)}://$host:$port/api/pair"
        val payload = gson.toJson(
            mapOf("roomId" to roomId, "pin" to pin, "deviceName" to deviceName)
        )
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonType))
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = gson.fromJson(body, PairResponse::class.java)
                    if (parsed?.token.isNullOrBlank()) {
                        PairOutcome.Failure("bad_response", null, null, response.code)
                    } else {
                        PairOutcome.Success(parsed!!)
                    }
                } else {
                    val err = try {
                        gson.fromJson(body, PairErrorResponse::class.java)
                    } catch (e: RuntimeException) {
                        null
                    }
                    PairOutcome.Failure(
                        code = err?.error ?: "http_${response.code}",
                        attemptsLeft = err?.attemptsLeft,
                        retryAfterMs = err?.retryAfterMs,
                        httpCode = response.code
                    )
                }
            }
        } catch (e: IOException) {
            PairOutcome.Failure("network", null, null, 0)
        }
    }

    private fun scheme(tls: Boolean) = if (tls) "https" else "http"
}

sealed class PairOutcome {
    data class Success(val response: PairResponse) : PairOutcome()
    data class Failure(
        val code: String,
        val attemptsLeft: Int?,
        val retryAfterMs: Long?,
        val httpCode: Int,
        val message: String? = null
    ) : PairOutcome()
}
