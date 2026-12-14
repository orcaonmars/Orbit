package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Actual keyless loopback HTTP, stalled before headers; no provider or personal connection. */
class AnthropicMetadataCancellationTest {
    private fun cancelledMetadata(health: Boolean) = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val entered = CountDownLatch(1); val closed = CountDownLatch(1)
        val peer = AtomicReference<Socket?>(); val failure = AtomicReference<Throwable?>()
        val outcome = AtomicReference<Throwable?>()
        val worker = thread(isDaemon = true) {
            try {
                server.accept().use { socket ->
                    peer.set(socket); socket.soTimeout = 20000
                    val input = socket.getInputStream(); val header = StringBuilder()
                    while (!header.endsWith("\r\n\r\n")) {
                        val next = input.read(); check(next >= 0 && header.length < 16384); header.append(next.toChar())
                    }
                    check(header.startsWith("GET /v1/models?limit=1000 HTTP/1.1"))
                    check(!header.contains("x-api-key:", ignoreCase = true))
                    entered.countDown()
                    try { if (input.read() == -1) closed.countDown() }
                    catch (_: IOException) { closed.countDown() }
                }
            } catch (error: Throwable) { failure.set(error); entered.countDown() }
        }
        val config = RelayConfig(ProviderRoute.ANTHROPIC_MESSAGES, "http://127.0.0.1:${server.localPort}", "synthetic")
        val backend = HttpAnthropicMessagesBackend(connectTimeoutMs = 1000, readTimeoutMs = 15000)
        val job = launch(Dispatchers.IO) {
            try {
                if (health) backend.checkHealth(config, null) else backend.listModels(config, null)
                fail("Cancelled metadata operation returned normally")
            } catch (error: Throwable) { outcome.set(error) }
        }
        try {
            assertTrue("Request did not reach loopback receiver", entered.await(10, TimeUnit.SECONDS))
            assertNull(failure.get()); job.cancel()
            assertTrue("Leaving metadata operation did not close socket before read timeout", closed.await(5, TimeUnit.SECONDS))
            withTimeout(5000) { job.join() }
            assertTrue(outcome.get().toString(), outcome.get() is CancellationException)
        } finally {
            peer.get()?.close(); server.close(); withTimeout(16000) { job.cancelAndJoin() }; worker.join(5000)
            assertFalse("Metadata receiver leaked", worker.isAlive)
        }
    }
    @Test fun leavingModelDiscoveryClosesTheRequest() = cancelledMetadata(false)
    @Test fun leavingConnectionTestClosesTheRequest() = cancelledMetadata(true)
}
