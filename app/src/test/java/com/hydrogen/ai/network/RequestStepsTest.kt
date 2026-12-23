package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.RequestStep
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** One chat request is one POST, and a failure says how far it got. Every server here is a socket on 127.0.0.1. */
class RequestStepsTest {

    private class Received(val connection: Int, val method: String, val headers: Map<String, String>, val body: ByteArray)

    /** Keeps connections open. [answer] writes a reply and returns true, or returns false to drop the connection. */
    private class Server(private val answer: (Received, OutputStream) -> Boolean) : Closeable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"
        val received = CopyOnWriteArrayList<Received>()
        val posts get() = received.filter { it.method == "POST" }

        init {
            Thread {
                var connections = 0
                while (true) {
                    val client = try { socket.accept() } catch (e: IOException) { break }
                    val number = ++connections
                    Thread {
                        client.use {
                            runCatching {
                                val input = BufferedInputStream(client.getInputStream())
                                while (true) {
                                    val request = read(number, input) ?: break
                                    received += request
                                    if (!answer(request, client.getOutputStream())) break
                                }
                            }
                        }
                    }.apply { isDaemon = true; start() }
                }
            }.apply { isDaemon = true; start() }
        }

        private fun read(connection: Int, input: InputStream): Received? {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.read().also { if (it == -1) return null }.toChar())
            val lines = head.trim().lines()
            val headers = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
            var at = 0
            while (at < body.size) at += input.read(body, at, body.size - at).also { if (it == -1) return null }
            return Received(connection, lines.first().substringBefore(' '), headers, body)
        }

        override fun close() = socket.close()
    }

    private fun OutputStream.reply(status: String, body: String, vararg headers: String, length: Int = body.length): Boolean {
        val extra = headers.joinToString("") { "$it\r\n" }
        write("HTTP/1.1 $status\r\nContent-Type: application/json\r\n${extra}Content-Length: $length\r\n\r\n$body".toByteArray())
        flush()
        return true
    }

    private val paths = listOf("chat completions", "responses", "anthropic", "google")

    private suspend fun send(path: String, base: String, text: String = "hi", readTimeoutMs: Int = 5_000): ChatDispatchResult {
        val request = ChatDispatchRequest(
            correlationId = "c", modelId = "test-model", attachments = emptyList(), stream = false,
            messages = listOf(ChatMessage(id = "u", correlationId = "c", role = MessageRole.USER, content = text, createdAtEpochMs = 0))
        )
        val route = when (path) {
            "anthropic" -> ProviderRoute.ANTHROPIC_MESSAGES
            "google" -> ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
            else -> ProviderRoute.GEMINI_HYDROGEN_RELAY
        }
        val config = RelayConfig(route = route, baseUrl = base, modelId = "test-model", streamingEnabled = false,
            openAiProtocol = if (path == "responses") OpenAiProtocol.RESPONSES else OpenAiProtocol.CHAT_COMPLETIONS)
        val backend = when (path) {
            "anthropic" -> HttpAnthropicMessagesBackend(connectTimeoutMs = 5_000, readTimeoutMs = readTimeoutMs)
            "google" -> HttpGoogleAiStudioBackend(connectTimeoutMs = 5_000, readTimeoutMs = readTimeoutMs,
                openChatConnection = { official ->
                    assertEquals("generativelanguage.googleapis.com", official.host)
                    URL(base + official.path).openConnection() as HttpURLConnection
                })
            else -> HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 5_000, readTimeoutMs = readTimeoutMs)
        }
        return backend.sendChat(request, config, "test-token")
    }

    private fun failed(path: String, result: ChatDispatchResult) =
        (result as? ChatDispatchResult.Failure ?: throw AssertionError("$path: $result")).error

    /** Leaves one open connection to [base] for the next request to reuse. */
    private fun openConnection(path: String, base: String) {
        val url = URL("$base/warm")
        // The relay goes straight to local servers, and only a connection opened the same way is reused.
        val relay = path == "chat completions" || path == "responses"
        val connection = if (relay) url.openConnection(Proxy.NO_PROXY) else url.openConnection()
        connection.getInputStream().use { it.readBytes() }
    }

    @Test
    fun aDroppedReusedConnectionNeverSendsThePostAgain() = runBlocking {
        for (path in paths) {
            Server { request, out -> request.method == "GET" && out.reply("200 OK", "{}") }.use { server ->
                openConnection(path, server.url)
                val error = failed(path, send(path, server.url))
                assertEquals("$path must reuse the open connection", listOf(1, 1), server.received.map { it.connection })
                assertEquals(path, 1, server.posts.size)
                assertEquals(path, ProviderErrorCategory.NETWORK_TIMEOUT, error.category)
                assertEquals(path, RequestStep.SENT, error.lastStep)
                assertTrue(path, error.userMessage.startsWith("Your message was sent, but the connection ended before a reply arrived."))
            }
        }
    }

    @Test
    fun aSignInDemandIsStillARejectedKey() = runBlocking {
        for (path in paths) for (challenge in listOf("Basic realm=\"x\"", "Bearer", null)) {
            val headers = listOfNotNull(challenge?.let { "WWW-Authenticate: $it" }).toTypedArray()
            Server { _, out -> out.reply("401 Unauthorized", """{"error":{"message":"Bad key"}}""", *headers) }.use { server ->
                val error = failed(path, send(path, server.url))
                assertEquals("$path $challenge", 401, error.httpStatus)
                assertTrue("$path ${error.category}", error.category.name.startsWith("UNAUTHORIZED"))
                assertEquals(path, RequestStep.REPLY_STARTED, error.lastStep)
                assertEquals(path, 1, server.posts.size)
            }
        }
    }

    @Test
    fun aRedirectIsReportedAndNotFollowed() = runBlocking {
        for (path in paths) for (status in listOf("302 Found", "307 Temporary Redirect")) {
            Server { _, out -> out.reply(status, "", "Location: /elsewhere") }.use { server ->
                val error = failed(path, send(path, server.url))
                assertEquals(path, status.take(3).toInt(), error.httpStatus)
                assertEquals(path, 1, server.received.size)
            }
        }
    }

    @Test
    fun aLargeRequestArrivesWholeWithItsLength() = runBlocking {
        val text = "0123456789abcdef".repeat(512 * 1024)
        for (path in paths) {
            Server { _, out -> out.reply("503 Service Unavailable", "{}") }.use { server ->
                assertEquals(path, 503, failed(path, send(path, server.url, text)).httpStatus)
                val post = server.posts.single()
                assertNull(path, post.headers["transfer-encoding"])
                assertEquals(path, post.body.size, post.headers.getValue("content-length").toInt())
                assertTrue(path, String(post.body).contains(text))
            }
        }
    }

    @Test
    fun eachFailureSaysHowFarItGot() = runBlocking {
        for (path in paths) {
            val closedPort = ServerSocket(0).use { it.localPort }
            assertEquals(path, RequestStep.CONNECTING, failed(path, send(path, "http://127.0.0.1:$closedPort")).lastStep)

            Server { _, _ -> Thread.sleep(3_000); false }.use { server ->
                val silent = failed(path, send(path, server.url, readTimeoutMs = 400))
                assertEquals(path, NetworkErrorClassifier.TIMEOUT, silent.sourceLayer)
                assertEquals(path, RequestStep.SENT, silent.lastStep)
            }
            Server { _, out -> out.reply("200 OK", "{\"par", length = 500); false }.use { server ->
                assertEquals(path, RequestStep.REPLY_STARTED, failed(path, send(path, server.url)).lastStep)
            }
        }
    }

    private class Fake(val onConnect: () -> Unit = {}, val out: OutputStream? = null) : HttpURLConnection(URL("http://127.0.0.1/")) {
        override fun connect() = onConnect()
        override fun getOutputStream() = out ?: throw AssertionError("must not write")
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    @Test
    fun aConnectTimeoutAndALostUploadAreToldApart() {
        val steps = RequestSteps()
        try {
            Fake(onConnect = { throw SocketTimeoutException("connect timed out") }).postOnce(ByteArray(10), steps)
            fail()
        } catch (expected: SocketTimeoutException) {
            assertEquals(RequestStep.CONNECTING, steps.last)
        }
        val broken = object : OutputStream() {
            override fun write(b: Int) = throw IOException("Broken pipe")
        }
        try {
            Fake(out = broken).postOnce(ByteArray(10), steps)
            fail()
        } catch (expected: IOException) {
            assertEquals(RequestStep.CONNECTED, steps.last)
        }
    }

    private fun slowBackend(work: suspend () -> Unit) = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = throw AssertionError()
        override suspend fun listModels(config: RelayConfig, bearerToken: String?) = throw AssertionError()
        override suspend fun sendChat(
            request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult {
            work()
            awaitCancellation()
        }
    }

    @Test
    fun orbitsOwnTimeLimitKeepsTheRecordedStepAndInventsNone() = runTest {
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY)
        val request = ChatDispatchRequest(correlationId = "c", messages = emptyList(), attachments = emptyList())
        val recorded = slowBackend { RequestSteps.start().record(RequestStep.SENT) }
        val hosted = slowBackend { RequestSteps.start().also { it.hosted = true }.record(RequestStep.SENT) }
        val silent = slowBackend { }
        for ((backend, step) in listOf(recorded to RequestStep.SENT, hosted to RequestStep.SENT, silent to null)) {
            val result = RoutingChatBackend(backend, backend).sendChat(request, config, null)
            assertEquals(step, failed("limit", result).lastStep)
            assertEquals(backend === hosted, (result as ChatDispatchResult.Failure).mayBeCharged)
        }
    }

    @Test
    fun aRequestThatWasNeverTriedClaimsNoStep() = runBlocking {
        assertNull(failed("no address", send("chat completions", "")).lastStep)
    }
}
