package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** Actual Android HTTP sockets stalled after a real SSE event; keyless loopback only. */
class ReleaseStreamInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); disposable = arguments?.getString("disposableSynthetic") == "true"; start() }

    private fun exercise(provider: String, chunked: Boolean): JsonObject = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val peer = AtomicReference<Socket?>(); val receiverFailure = AtomicReference<Throwable?>()
        val closed = CountDownLatch(1); val delta = CountDownLatch(1)
        val cancelled = AtomicBoolean(false); val late = AtomicBoolean(false)
        val returned = AtomicBoolean(false); val caught = AtomicReference<Throwable?>()
        val receivedText = StringBuilder()
        val payload = when (provider) {
            "anthropic" -> "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"NATIVE_PARTIAL\"}}\n\n"
            "relay" -> "data: {\"choices\":[{\"delta\":{\"content\":\"NATIVE_PARTIAL\"}}]}\n\n"
            else -> "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"NATIVE_PARTIAL\"}]}}]}\n\n"
        }.toByteArray()
        val receiver = thread(isDaemon = true, name = "orbit-native-midbody") {
            try {
                server.accept().use { socket ->
                    peer.set(socket); socket.soTimeout = 10000
                    val input = socket.getInputStream().buffered()
                    fun line(): String {
                        val bytes = ByteArrayOutputStream()
                        while (true) { val next = input.read(); check(next >= 0 && bytes.size() < 8192); if (next == 10) break; if (next != 13) bytes.write(next) }
                        return bytes.toString("US-ASCII")
                    }
                    check(line().startsWith("POST /")); val headers = mutableMapOf<String, String>()
                    while (true) { val value = line(); if (value.isEmpty()) break; check(headers.size < 64); headers[value.substringBefore(':').lowercase()] = value.substringAfter(':').trim() }
                    check(headers["authorization"] == null && headers["x-api-key"] == null && headers["x-goog-api-key"] == null)
                    val length = checkNotNull(headers["content-length"]?.toIntOrNull()); check(length in 1..1048576)
                    var remaining = length
                    while (remaining > 0) { check(input.read() >= 0); remaining-- }
                    val output = socket.getOutputStream()
                    val framing = if (chunked) "Transfer-Encoding: chunked\r\n" else ""
                    output.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n" + framing + "\r\n").toByteArray())
                    if (chunked) output.write((payload.size.toString(16) + "\r\n").toByteArray())
                    output.write(payload); if (chunked) output.write("\r\n".toByteArray()); output.flush()
                    // No terminal chunk, next byte, timeout or manual release can count as a passing Stop.
                    try { check(input.read() == -1) { "Unexpected client data after request" }; closed.countDown() }
                    catch (timeout: SocketTimeoutException) { throw timeout }
                    catch (_: IOException) { closed.countDown() }
                }
            } catch (error: Throwable) { receiverFailure.set(error) }
        }
        val base = "http://127.0.0.1:${server.localPort}"
        val request = ChatDispatchRequest(correlationId = "native-stop", modelId = "synthetic",
            messages = listOf(ChatMessage("q", "q", MessageRole.USER, "SYNTHETIC_STOP", 1L)), attachments = emptyList(), stream = true)
        val callback: suspend (StreamDelta) -> Unit = { value ->
            if (cancelled.get()) late.set(true)
            receivedText.append(value.textDelta)
            if (value.textDelta.contains("NATIVE_PARTIAL")) delta.countDown()
        }
        val job = launch(Dispatchers.IO) {
            try {
                when (provider) {
                    "anthropic" -> HttpAnthropicMessagesBackend(connectTimeoutMs = 1000, readTimeoutMs = 10000).sendChat(request,
                        RelayConfig(ProviderRoute.ANTHROPIC_MESSAGES, base, "synthetic"), null, callback)
                    "relay" -> HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 1000, readTimeoutMs = 10000).sendChat(request,
                        RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, base + "/v1", "synthetic"), null, callback)
                    else -> {
                        // The same Google generation response/connection stage, without relaxing its official-origin policy.
                        val connection = URL(base + "/synthetic-google-stage").openConnection() as HttpURLConnection
                        try {
                            connection.requestMethod = "POST"; connection.doOutput = true; connection.readTimeout = 10000; connection.connectTimeout = 1000
                            withCancellableConnection(connection) {
                                connection.outputStream.use { it.write("{}".toByteArray()) }
                                check(connection.responseCode == 200)
                                SseStreamReader.handleSuccessResponse(connection, true, "synthetic", false, "synthetic-google-stage", callback,
                                    route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, serviceName = "Google")
                            }
                        } finally { connection.disconnect() }
                    }
                }
                returned.set(true)
            } catch (error: Throwable) { caught.set(error) }
        }
        try {
            check(delta.await(5, TimeUnit.SECONDS)) { "No actual SSE delta: ${receiverFailure.get()} / ${caught.get()}" }
            Thread.sleep(150) // The next read must be pending while the server remains silent.
            cancelled.set(true); val started = SystemClock.elapsedRealtime(); job.cancel()
            check(closed.await(2, TimeUnit.SECONDS)) { "Stop did not close the mid-body socket before release/timeout: ${receiverFailure.get()}" }
            val closeMs = SystemClock.elapsedRealtime() - started
            withTimeout(2000) { job.join() }
            check(caught.get() is CancellationException && !returned.get() && !late.get()) { "Wrong cancellation terminal state: ${caught.get()}" }
            check(receivedText.toString() == "NATIVE_PARTIAL")
            check(receiverFailure.get() == null) { "Receiver failure: ${receiverFailure.get()}" }
            buildJsonObject {
                put("providerStage", provider); put("framing", if (chunked) "chunked" else "close-delimited")
                put("socketClosedMs", closeMs); put("partialAccepted", true); put("cancelled", true); put("noLateDelta", true)
                put("closedBeforeManualReleaseOrReadTimeout", true); put("passed", true)
                if (provider.startsWith("google")) put("limitation", "Shared actual Android connection/SSE response stage; official Google backend origin/request and real service not contacted")
            }
        } finally {
            peer.get()?.close(); server.close()
            withContext(NonCancellable) { withTimeout(12000) { job.cancelAndJoin() } }
            receiver.join(2000); check(!receiver.isAlive) { "Native socket receiver leaked" }
        }
    }

    override fun onStart() {
        super.onStart(); val report = Bundle(); val results = mutableListOf<JsonObject>()
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") && targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
            for (provider in listOf("anthropic", "relay", "google-connection-parser")) for (chunked in listOf(true, false)) {
                results += exercise(provider, chunked)
                File(targetContext.filesDir, "release-streams.json").writeText(JsonArray(results).toString())
            }
            report.putString("stream", "ORBIT_RELEASE_STREAMS_PASS: ${results.size} Android mid-body socket cancellations")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_RELEASE_STREAMS_FAIL: ${failure.stackTraceToString()}"); finish(Activity.RESULT_CANCELED, report)
        }
    }
}
