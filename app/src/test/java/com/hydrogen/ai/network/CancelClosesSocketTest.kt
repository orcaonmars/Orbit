package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Stop must close the socket. The server accepts, reads the request and then stays silent, like a reasoning model that
 * has not produced a first byte. Read timeouts here are 60s; the tests demand the cancel lands within a few seconds.
 */
class CancelClosesSocketTest {

    private lateinit var server: ServerSocket
    private val accepted = CountDownLatch(1)
    private val clientClosed = CountDownLatch(1)
    private val stop = AtomicBoolean(false)
    private lateinit var serverThread: Thread

    @Before
    fun start() {
        server = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        serverThread = thread(isDaemon = true) {
            try {
                val s: Socket = server.accept()
                accepted.countDown()
                val input = s.getInputStream()
                val buf = ByteArray(8192)
                // Drain the request, then wait for EOF/reset, which is how a closed client socket shows up.
                while (!stop.get()) {
                    val n = try { input.read(buf) } catch (e: Exception) { -1 }
                    if (n < 0) { clientClosed.countDown(); break }
                }
                s.close()
            } catch (_: Exception) {
            }
        }
    }

    @After
    fun stop() {
        stop.set(true)
        runCatching { server.close() }
    }

    private fun relayConfig(protocol: OpenAiProtocol) = RelayConfig(
        route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        baseUrl = "http://127.0.0.1:${server.localPort}",
        modelId = "test-model",
        streamingEnabled = true,
        openAiProtocol = protocol
    )

    private fun request() = ChatDispatchRequest(
        correlationId = "corr-cancel",
        modelId = "test-model",
        messages = listOf(
            ChatMessage(id = "u1", correlationId = "corr-cancel", role = MessageRole.USER, content = "hi", createdAtEpochMs = 0)
        ),
        attachments = emptyList(),
        stream = true
    )

    private fun cancelAfterAccept(call: suspend () -> Any?) = runBlocking {
        val deferred = async(Dispatchers.IO, start = CoroutineStart.DEFAULT) { call() }
        assertTrue("server never accepted", accepted.await(5, TimeUnit.SECONDS))
        // Give the client a moment to be blocked reading the response.
        Thread.sleep(200)
        val startedAt = System.nanoTime()
        deferred.cancel()
        var outcome: Throwable? = null
        withTimeout(3_000) {
            try { deferred.await() } catch (t: Throwable) { outcome = t }
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        assertTrue("cancel took ${elapsedMs}ms", elapsedMs < 2_000)
        assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
        assertTrue("server never saw the client close", clientClosed.await(2, TimeUnit.SECONDS))
        assertFalse(deferred.isCompleted && !deferred.isCancelled)
    }

    @Test
    fun stopClosesChatCompletionsSocket() {
        val backend = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 5_000, readTimeoutMs = 60_000)
        cancelAfterAccept { backend.sendChat(request(), relayConfig(OpenAiProtocol.CHAT_COMPLETIONS), "sk-test-FAKE") }
    }

    @Test
    fun stopClosesResponsesSocket() {
        val backend = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 5_000, readTimeoutMs = 60_000)
        cancelAfterAccept { backend.sendChat(request(), relayConfig(OpenAiProtocol.RESPONSES), "sk-test-FAKE") }
    }

    @Test
    fun stopIsNotReportedAsANetworkError() {
        // cancelAfterAccept asserts the outcome is a CancellationException rather than a returned Failure card.
        val backend = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 5_000, readTimeoutMs = 60_000)
        cancelAfterAccept {
            val r = backend.sendChat(request(), relayConfig(OpenAiProtocol.CHAT_COMPLETIONS), "sk-test-FAKE")
            r
        }
    }

    @Test
    fun stopClosesAnthropicSocket() {
        val backend = HttpAnthropicMessagesBackend(connectTimeoutMs = 5_000, readTimeoutMs = 60_000)
        val config = RelayConfig(
            route = ProviderRoute.ANTHROPIC_MESSAGES,
            baseUrl = "http://127.0.0.1:${server.localPort}",
            modelId = "claude-test",
            streamingEnabled = true
        )
        cancelAfterAccept { backend.sendChat(request(), config, "sk-test-FAKE") }
    }
}
