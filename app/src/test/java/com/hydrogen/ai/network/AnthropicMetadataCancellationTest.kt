package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Leaving the screen stops a health check or a model list. Once with a connection that only ever waits, and once over
 * actual keyless loopback HTTP, stalled in the response headers; no provider or personal connection.
 */
class AnthropicMetadataCancellationTest {
    /** Waits for its answer until it is closed, as a silent server makes a real connection do. */
    private class Silent(url: URL) : HttpURLConnection(url) {
        val asked = CountDownLatch(1)
        val closed = CountDownLatch(1)
        override fun getResponseCode(): Int {
            asked.countDown()
            check(closed.await(30, TimeUnit.SECONDS)) { "The connection was never closed" }
            throw SocketException("Socket closed")
        }
        override fun disconnect() = closed.countDown()
        override fun connect() = Unit
        override fun usingProxy() = false
    }

    private fun cancelledWhileWaiting(health: Boolean) = runBlocking {
        val opened = mutableListOf<Silent>()
        val first = CompletableDeferred<Silent>()
        val backend = HttpAnthropicMessagesBackend { url -> Silent(url).also { opened += it; first.complete(it) } }
        val config = RelayConfig(ProviderRoute.ANTHROPIC_MESSAGES, "https://models.example", "synthetic")
        val outcome = AtomicReference<Throwable?>()
        val job = launch(Dispatchers.IO) {
            try {
                if (health) backend.checkHealth(config, "test-key") else backend.listModels(config, "test-key")
                fail("Cancelled metadata operation returned normally")
            } catch (error: Throwable) { outcome.set(error) }
        }
        val connection = withTimeout(30_000) { first.await() }
        assertTrue(withContext(Dispatchers.IO) { connection.asked.await(30, TimeUnit.SECONDS) })
        job.cancel()
        withTimeout(30_000) { job.join() }
        assertEquals(0L, connection.closed.count)
        assertTrue(outcome.get().toString(), outcome.get() is CancellationException)
        assertEquals("https://models.example/v1/models?limit=1000", opened.single().url.toString())
    }

    private fun cancelledMetadata(health: Boolean) = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val entered = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val peer = AtomicReference<Socket?>()
        val outcome = AtomicReference<Throwable?>()
        val worker = thread(isDaemon = true) {
            try {
                server.accept().use { socket ->
                    // Stop listening once the one expected request is in. If the cancel lands before the client
                    // has read the status line, the JDK's HttpURLConnection retries a GET on a fresh connection;
                    // left in the backlog, that retry blocked until the read timeout and the test flaked.
                    // Refused, it fails at once, which is what a closed server does.
                    server.close()
                    peer.set(socket); socket.soTimeout = 30_000
                    val input = socket.getInputStream(); val header = StringBuilder()
                    while (!header.endsWith("\r\n\r\n")) {
                        val next = input.read(); check(next >= 0 && header.length < 16384); header.append(next.toChar())
                    }
                    check(header.startsWith("GET /v1/models?limit=1000 HTTP/1.1"))
                    check(!header.contains("x-api-key:", ignoreCase = true))
                    // Establish the response before stopping. No blank line: the client
                    // still has to block reading headers, without a first-byte retry race.
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\n".toByteArray())
                        flush()
                    }
                    entered.complete(Unit)
                    try {
                        check(input.read() == -1)
                    } catch (_: SocketException) {
                        // A peer reset also proves closure; a read timeout does not.
                    }
                    closed.complete(Unit)
                }
            } catch (error: Throwable) {
                entered.completeExceptionally(error)
                closed.completeExceptionally(error)
            }
        }
        val config = RelayConfig(ProviderRoute.ANTHROPIC_MESSAGES, "http://127.0.0.1:${server.localPort}", "synthetic")
        val backend = HttpAnthropicMessagesBackend(connectTimeoutMs = 30_000, readTimeoutMs = 30_000)
        val job = launch(Dispatchers.IO) {
            try {
                if (health) backend.checkHealth(config, null) else backend.listModels(config, null)
                fail("Cancelled metadata operation returned normally")
            } catch (error: Throwable) { outcome.set(error) }
        }
        try {
            withTimeout(30_000) { entered.await() }
            job.cancel()
            withTimeout(30_000) {
                closed.await()
                job.join()
            }
            assertTrue(outcome.get().toString(), outcome.get() is CancellationException)
        } finally {
            peer.get()?.close(); server.close(); withTimeout(30_000) { job.cancelAndJoin() }; worker.join(30_000)
            assertFalse("Metadata receiver leaked", worker.isAlive)
        }
    }
    @Test fun leavingModelDiscoveryStopsWaiting() = cancelledWhileWaiting(false)
    @Test fun leavingConnectionTestStopsWaiting() = cancelledWhileWaiting(true)
    @Test fun leavingModelDiscoveryClosesTheRequest() = cancelledMetadata(false)
    @Test fun leavingConnectionTestClosesTheRequest() = cancelledMetadata(true)
}
