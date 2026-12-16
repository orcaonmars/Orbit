package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    private fun fakeConnection() = object : HttpURLConnection(URL("http://127.0.0.1/")) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    @Test
    fun cancelledConnectionTranslatesIOException() = runBlocking {
        val original = IOException("socket closed")
        var outcome: Throwable? = null
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            val requestJob = coroutineContext[Job]!!
            try {
                withCancellableConnection(fakeConnection()) {
                    requestJob.cancel()
                    throw original
                }
            } catch (t: Throwable) {
                // Observe the helper directly, before coroutine completion can impose cancellation.
                outcome = t
            }
        }
        job.join()
        assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
        assertSame(original, outcome?.cause)
    }

    @Test
    fun disconnectDuringResponseParsingStillReportsStop() = runBlocking {
        val original = IllegalStateException("connection closed")
        var outcome: Throwable? = null
        launch(start = CoroutineStart.UNDISPATCHED) {
            val request = coroutineContext[Job]!!
            outcome = runCatching {
                withCancellableConnection<Unit>(fakeConnection()) {
                    request.cancel()
                    throw original
                }
            }.exceptionOrNull()
        }.join()
        assertTrue(outcome is CancellationException)
        assertSame(original, outcome?.cause)
    }

    @Test
    fun alreadyCancelledConnectionNeverRunsRequest() = runBlocking {
        var requestRan = false
        var outcome: Throwable? = null
        val disconnected = CountDownLatch(1)
        val conn = object : HttpURLConnection(URL("http://127.0.0.1/")) {
            override fun connect() {}
            override fun disconnect() { disconnected.countDown() }
            override fun usingProxy() = false
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            coroutineContext[Job]!!.cancel()
            try {
                withCancellableConnection(conn) { requestRan = true }
            } catch (t: Throwable) {
                outcome = t
            }
        }
        job.join()
        assertFalse("request started after Stop", requestRan)
        assertTrue("disconnect callback did not run", disconnected.await(1, TimeUnit.SECONDS))
        assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
    }

    @Test
    fun cancelledConnectionDoesNotReturnSuccessfulResult() = runBlocking {
        var outcome: Throwable? = null
        var returned = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            val requestJob = coroutineContext[Job]!!
            try {
                withCancellableConnection(fakeConnection()) {
                    requestJob.cancel()
                    "late result"
                }
                returned = true
            } catch (t: Throwable) {
                outcome = t
            }
        }
        job.join()
        assertFalse("cancelled request returned a late result", returned)
        assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
    }

    @Test
    fun activeConnectionPreservesIOExceptionIdentity() = runBlocking {
        val original = IOException("network failure")
        var outcome: Throwable? = null
        try {
            withCancellableConnection(fakeConnection()) {
                throw original
            }
        } catch (t: Throwable) {
            outcome = t
        }
        assertTrue(coroutineContext[Job]!!.isActive)
        assertSame(original, outcome)
    }

    @Test
    fun activeConnectionDisconnectsOnIOException() = runBlocking {
        val original = IOException("network failure")
        val disconnectCount = AtomicInteger(0)
        val conn = object : HttpURLConnection(URL("http://127.0.0.1/")) {
            override fun connect() {}
            override fun disconnect() { disconnectCount.incrementAndGet() }
            override fun usingProxy() = false
        }
        var outcome: Throwable? = null
        try {
            withCancellableConnection(conn) {
                throw original
            }
        } catch (t: Throwable) {
            outcome = t
        }
        assertTrue(coroutineContext[Job]!!.isActive)
        assertSame(original, outcome)
        assertEquals(1, disconnectCount.get())
    }

    @Test
    fun activeConnectionDisconnectsOnNonIOException() = runBlocking {
        val original = IllegalStateException("parse failure")
        val disconnectCount = AtomicInteger(0)
        val conn = object : HttpURLConnection(URL("http://127.0.0.1/")) {
            override fun connect() {}
            override fun disconnect() { disconnectCount.incrementAndGet() }
            override fun usingProxy() = false
        }
        var outcome: Throwable? = null
        try {
            withCancellableConnection(conn) {
                throw original
            }
        } catch (t: Throwable) {
            outcome = t
        }
        assertTrue(coroutineContext[Job]!!.isActive)
        assertSame(original, outcome)
        assertEquals(1, disconnectCount.get())
    }

    @Test
    fun alreadyCancelledConnectionDisconnectsOnce() = runBlocking {
        val disconnectCount = AtomicInteger(0)
        val disconnected = CountDownLatch(1)
        val conn = object : HttpURLConnection(URL("http://127.0.0.1/")) {
            override fun connect() {}
            override fun disconnect() { disconnectCount.incrementAndGet(); disconnected.countDown() }
            override fun usingProxy() = false
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            coroutineContext[Job]!!.cancel()
            runCatching { withCancellableConnection(conn) { } }
        }
        job.join()
        assertTrue(disconnected.await(1, TimeUnit.SECONDS))
        assertEquals(1, disconnectCount.get())
    }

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
    fun stopIsNotReportedAsANetworkError() = runBlocking {
        // Record what the backend itself did. Cancelling a Deferred makes await() throw whatever the body returned,
        // so only the body's own outcome shows whether Stop turned into a returned error card.
        // Note: sendChat is a withContext(IO) call, which itself turns a returned value into CancellationException once
        // the job is cancelled, so this guards that contract rather than the inner catch blocks.
        val backend = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 5_000, readTimeoutMs = 60_000)
        val returned = AtomicReference<ChatDispatchResult?>(null)
        val threw = AtomicReference<Throwable?>(null)
        val job = launch(Dispatchers.IO) {
            try {
                returned.set(
                    backend.sendChat(request(), relayConfig(OpenAiProtocol.CHAT_COMPLETIONS), "sk-test-FAKE")
                )
            } catch (t: Throwable) {
                threw.set(t)
                throw t
            }
        }
        assertTrue("server never accepted", accepted.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        job.cancel()
        withTimeout(3_000) { job.join() }
        assertNull("backend returned a result instead of cancelling: ${returned.get()}", returned.get())
        assertTrue("expected CancellationException, got ${threw.get()}", threw.get() is CancellationException)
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
