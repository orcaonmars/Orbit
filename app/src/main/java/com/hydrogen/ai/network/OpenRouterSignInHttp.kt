package com.hydrogen.ai.network

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal interface OpenRouterSignInApi {
    suspend fun exchange(code: String, verifier: String): String?
    /** Whether the key can spend at most $1 before its limit resets, or in total when it never resets. */
    suspend fun confirmLimit(key: String): Boolean
}

/** Fixed provider origin; no redirects, model requests or raw response diagnostics. */
internal class OpenRouterSignInHttp(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) : OpenRouterSignInApi {
    override suspend fun exchange(code: String, verifier: String): String? {
        val payload = buildJsonObject {
            put("code", code)
            put("code_verifier", verifier)
            put("code_challenge_method", "S256")
        }
        val result = request("auth/keys", payload = payload) ?: return null
        return (result["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

    override suspend fun confirmLimit(key: String): Boolean {
        val result = request("key", key = key) ?: throw IOException()
        val data = result["data"] as? JsonObject ?: throw IOException()
        val amount = (data["limit"] as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toBigDecimalOrNull()
        val reset = when (val value = data["limit_reset"]) {
            null, JsonNull -> true
            else -> (value as? JsonPrimitive)?.takeIf { it.isString }?.content in RESETS
        }
        return amount != null && amount.signum() >= 0 && amount <= java.math.BigDecimal.ONE && reset
    }

    private companion object { val RESETS = setOf("daily", "weekly", "monthly") }

    private suspend fun request(path: String, payload: JsonObject? = null, key: String? = null): JsonObject? =
        withContext(Dispatchers.IO) {
            val conn = open(URL("https://openrouter.ai/api/v1/$path"))
            try {
                withCancellableConnection(conn) {
                    conn.instanceFollowRedirects = false
                    conn.useCaches = false
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.requestMethod = if (payload == null) "GET" else "POST"
                    conn.setRequestProperty("Accept", "application/json")
                    if (key != null) conn.setRequestProperty("Authorization", "Bearer $key")
                    if (payload != null) {
                        conn.doOutput = true
                        conn.setRequestProperty("Content-Type", "application/json")
                        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
                        conn.setFixedLengthStreamingMode(bytes.size)
                        conn.outputStream.use { it.write(bytes) }
                    }
                    val status = conn.responseCode
                    if (status !in 200..299) {
                        if (status == 400 || status == 401 || status == 403) return@withCancellableConnection null
                        throw IOException()
                    }
                    val body = conn.inputStream.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            if (n > 64 * 1024 - out.size()) throw IOException()
                            out.write(buffer, 0, n)
                        }
                        out.toString("UTF-8")
                    }
                    // Parse failures can include input excerpts. Never propagate those.
                    try {
                        Json.parseToJsonElement(body) as? JsonObject ?: throw IOException()
                    } catch (_: IllegalArgumentException) {
                        throw IOException()
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
}
