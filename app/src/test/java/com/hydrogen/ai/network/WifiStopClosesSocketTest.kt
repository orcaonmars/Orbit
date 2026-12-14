package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stop on a chat with a model server on the home Wi-Fi must close the socket, not wait out the read timeout. */
class WifiStopClosesSocketTest {

    private class BlockingResource : Closeable {
        val reading = CountDownLatch(1)
        private val released = CountDownLatch(1)
        val closed = AtomicBoolean(false)

        fun read(): Int {
            reading.countDown()
            if (!released.await(30, TimeUnit.SECONDS)) throw IllegalStateException("never closed")
            throw IOException("Socket closed")
        }

        override fun close() {
            closed.set(true)
            released.countDown()
        }
    }

    @Test
    fun cancellingClosesTheRegisteredResourceAndReportsCancellation() = runBlocking {
        val resource = BlockingResource()
        var outcome: Throwable? = null
        val job = launch(Dispatchers.IO) {
            try {
                withCancellableCloseables { register ->
                    register(resource)
                    resource.read()
                }
            } catch (t: Throwable) {
                outcome = t
                throw t
            }
        }
        assertTrue(resource.reading.await(5, TimeUnit.SECONDS))
        withTimeout(5_000) {
            job.cancel()
            job.join()
        }
        assertTrue(resource.closed.get())
        assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
    }

    @Test
    fun resourceRegisteredAfterCancellationIsClosed() = runBlocking {
        val resource = BlockingResource()
        val job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            withCancellableCloseables { register ->
                coroutineContext[Job]!!.cancel()
                register(resource)
                resource.read()
            }
        }
        withTimeout(5_000) { job.join() }
        assertTrue(resource.closed.get())
    }

    @Test
    fun anIOExceptionWithoutCancellationStaysAnIOException() = runBlocking {
        val original = IOException("refused")
        var outcome: Throwable? = null
        try {
            withCancellableCloseables<Unit> { throw original }
        } catch (t: Throwable) {
            outcome = t
        }
        assertSame(original, outcome)
    }

    @Test
    fun stoppingAWifiReplyThatHasNotStartedClosesTheConnection() = runBlocking {
        val received = CountDownLatch(1)
        val clientGone = CountDownLatch(1)
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        Thread {
            try {
                server.accept().use { socket ->
                    received.countDown()
                    // Say nothing, like a model still thinking, until the phone hangs up.
                    val input = socket.getInputStream()
                    while (input.read() != -1) Unit
                    clientGone.countDown()
                }
            } catch (_: IOException) {
                clientGone.countDown()
            }
        }.apply { isDaemon = true; start() }
        server.use {
            val backend = HttpGeminiHydrogenRelayBackend(
                connectTimeoutMs = 3_000,
                readTimeoutMs = 60_000,
                lanDialAddress = { byteArrayOf(127, 0, 0, 1) }
            )
            val config = RelayConfig(
                ProviderRoute.GEMINI_HYDROGEN_RELAY,
                "http://192.168.77.10:${server.localPort}",
                "qwen3-8b",
                streamingEnabled = false
            )
            val request = ChatDispatchRequest(
                correlationId = "corr-wifi-stop",
                modelId = "qwen3-8b",
                messages = listOf(
                    ChatMessage(
                        id = "u1",
                        correlationId = "corr-wifi-stop",
                        role = MessageRole.USER,
                        content = "Think for a long time",
                        createdAtEpochMs = 1L,
                        attachments = emptyList()
                    )
                ),
                attachments = emptyList(),
                stream = false
            )
            var outcome: Throwable? = null
            val job = launch(Dispatchers.Default) {
                try {
                    backend.sendChat(request, config, null) { }
                } catch (t: Throwable) {
                    outcome = t
                    throw t
                }
            }
            assertTrue(received.await(5, TimeUnit.SECONDS))
            // Give the request time to be written and the read to block.
            Thread.sleep(200)
            withTimeout(5_000) {
                job.cancel()
                job.join()
            }
            assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
            assertTrue("the socket was left open", clientGone.await(5, TimeUnit.SECONDS))
            assertFalse(job.isActive)
            assertEquals(true, job.isCancelled)
        }
    }
}
