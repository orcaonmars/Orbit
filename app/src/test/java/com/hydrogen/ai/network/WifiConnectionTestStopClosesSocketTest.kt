package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leaving the settings screen during a connection test or a model-list fetch against a model server on the home
 * Wi-Fi must close the socket, not hold it open until the read timeout.
 */
class WifiConnectionTestStopClosesSocketTest {

    private class SilentServer {
        val received = CountDownLatch(1)
        val clientGone = CountDownLatch(1)
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))

        init {
            Thread {
                try {
                    server.accept().use { socket ->
                        received.countDown()
                        // Say nothing, like a busy server, until the phone hangs up.
                        val input = socket.getInputStream()
                        while (input.read() != -1) Unit
                        clientGone.countDown()
                    }
                } catch (_: IOException) {
                    clientGone.countDown()
                }
            }.apply { isDaemon = true; start() }
        }
    }

    private fun backend() = HttpGeminiHydrogenRelayBackend(
        connectTimeoutMs = 3_000,
        readTimeoutMs = 60_000,
        lanDialAddress = { byteArrayOf(127, 0, 0, 1) }
    )

    private fun config(port: Int) = RelayConfig(
        ProviderRoute.GEMINI_HYDROGEN_RELAY,
        "http://192.168.77.10:$port",
        "qwen3-8b",
        streamingEnabled = false
    )

    private suspend fun CoroutineScope.stopMidRequest(call: suspend (RelayConfig) -> Unit) {
        val fake = SilentServer()
        fake.server.use {
            var outcome: Throwable? = null
            val job = launch(Dispatchers.Default) {
                try {
                    call(config(fake.server.localPort))
                } catch (t: Throwable) {
                    outcome = t
                    throw t
                }
            }
            assertTrue(fake.received.await(10, TimeUnit.SECONDS))
            // Give the request time to be written and the read to block.
            Thread.sleep(200)
            withTimeout(15_000) {
                job.cancel()
                job.join()
            }
            assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
            assertTrue("the socket was left open", fake.clientGone.await(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun leavingAConnectionTestClosesTheWifiSocket() = runBlocking {
        val backend = backend()
        stopMidRequest { backend.checkHealth(it, null) }
    }

    @Test
    fun leavingAModelListFetchClosesTheWifiSocket() = runBlocking {
        val backend = backend()
        stopMidRequest { backend.listModels(it, null) }
    }
}
