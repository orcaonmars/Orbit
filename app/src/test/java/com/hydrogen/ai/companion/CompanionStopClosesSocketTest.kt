package com.hydrogen.ai.companion

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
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
import org.junit.Assert.fail
import org.junit.Test

/** Cancelling a PC Companion request must close the socket before the read timeout. */
class CompanionStopClosesSocketTest {

    @Test
    fun cancellingUsbPairingClosesTheConnection() = checkUsbCancellation(partialReply = false)

    @Test
    fun cancellingUsbPairingWhileReadingTheBodyClosesTheConnection() = checkUsbCancellation(partialReply = true)

    @Test
    fun usbAcceptsChunkedRepliesButRejectsConflictingLengths() {
        fun reply(extra: String) = ByteArrayInputStream(
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n$extra\r\n2\r\n{}\r\n0\r\n\r\n".toByteArray()
        )
        assertEquals("{}", LanHttpTransport.readResponse(reply(""), 2, allowChunked = true).body)
        try {
            LanHttpTransport.readResponse(reply("Content-Length: 2\r\n"), 2, allowChunked = true)
            fail("Ambiguous USB reply accepted")
        } catch (_: IOException) {
        }
    }

    private fun checkUsbCancellation(partialReply: Boolean) = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 10_000
            val client = HttpCompanionClient(readTimeoutMs = 60_000)
            var outcome: Throwable? = null
            val job = launch(Dispatchers.IO) {
                try {
                    client.pairDevice("http://127.0.0.1:${server.localPort}", "Phone", "test-id", "123456")
                } catch (e: CancellationException) {
                    outcome = e
                    throw e
                }
            }
            server.accept().use { peer ->
                peer.soTimeout = 5_000
                val input = peer.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                assertEquals("POST /pair/complete HTTP/1.1", input.readLine())
                val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                val length = headers.single { it.startsWith("Content-Length:", ignoreCase = true) }
                    .substringAfter(':').trim().toInt()
                assertTrue(length > 0)
                repeat(length) { assertTrue(input.read() != -1) }
                if (partialReply) {
                    peer.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 20\r\n\r\n{".toByteArray())
                }
                job.cancel()
                try {
                    assertEquals("Expected the phone to hang up", -1, input.read())
                } catch (_: SocketTimeoutException) {
                    fail("The USB pairing connection stayed open after cancellation")
                } catch (_: SocketException) {
                    // Reset instead of EOF is also a disconnect.
                }
                withTimeout(5_000) { job.join() }
                assertTrue("Pairing returned a result instead of cancellation", outcome is CancellationException)
            }
        }
    }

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
