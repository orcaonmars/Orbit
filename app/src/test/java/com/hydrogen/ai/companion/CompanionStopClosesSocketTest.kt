package com.hydrogen.ai.companion

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cancelling a PC Companion request over Wi-Fi must close the socket, not wait out the read timeout. */
class CompanionStopClosesSocketTest {

    @Test
    fun cancellingAWifiCompanionRequestClosesTheConnection() = runBlocking {
        val requestRead = CountDownLatch(1)
        val clientGone = CountDownLatch(1)
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        Thread {
            try {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    // Read the request head, then say nothing, like a PC that is busy, until the phone hangs up.
                    var matched = 0
                    while (matched < 4) {
                        val b = input.read()
                        if (b == -1) break
                        matched = when {
                            (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                            (matched == 1 || matched == 3) && b == '\n'.code -> matched + 1
                            b == '\r'.code -> 1
                            else -> 0
                        }
                    }
                    requestRead.countDown()
                    while (input.read() != -1) Unit
                    clientGone.countDown()
                }
            } catch (_: IOException) {
                clientGone.countDown()
            }
        }.apply { isDaemon = true; start() }
        server.use {
            val client = HttpCompanionClient(
                clockSeconds = { 1700000000L },
                connectTimeoutMs = 3_000,
                readTimeoutMs = 60_000,
                lanDialAddress = { byteArrayOf(127, 0, 0, 1) }
            )
            var outcome: Throwable? = null
            var result: CompanionResult<CompanionHealthSnapshot>? = null
            val job = launch(Dispatchers.Default) {
                try {
                    result = client.checkHealth("http://192.168.77.10:${server.localPort}")
                } catch (t: Throwable) {
                    outcome = t
                    throw t
                }
            }
            assertTrue("the request never arrived", requestRead.await(10, TimeUnit.SECONDS))
            withTimeout(15_000) {
                job.cancel()
                job.join()
            }
            assertTrue("expected CancellationException, got $outcome (result $result)", outcome is CancellationException)
            assertTrue("the socket was left open", clientGone.await(10, TimeUnit.SECONDS))
            assertFalse(job.isActive)
            assertEquals(true, job.isCancelled)
        }
    }
}
