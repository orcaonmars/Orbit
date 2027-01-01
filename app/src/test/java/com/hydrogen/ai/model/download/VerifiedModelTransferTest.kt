package com.hydrogen.ai.model.download

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class VerifiedModelTransferTest {
    private lateinit var dir: File
    private lateinit var server: HttpServer
    private val data = ByteArray(2 * 1024 * 1024 + 1) { (it * 71).toByte() }
    private val hex = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val ref = ModelFileRef("test/model", "1".repeat(40), "weights.gguf", data.size.toLong(), hex)
    private var pauses = 0
    private val part get() = File(dir, "$hex.part")
    private val installed get() = File(dir, "$hex.gguf")
    @Before fun setup() {
        dir = Files.createTempDirectory("verified-transfer-").toFile()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    }
    @After fun close() { server.stop(0); dir.deleteRecursively() }
    private fun runServer(handler: (HttpExchange) -> Unit) {
        server.createContext("/") { ex -> try { handler(ex) } finally { ex.close() } }
        server.start()
    }
    private fun transfer(space: (File) -> Long = { Long.MAX_VALUE }): VerifiedModelTransfer =
        VerifiedModelTransfer(dir, space, pause = { pauses++ }) { URL("http://127.0.0.1:${server.address.port}" + it.path).openConnection() as HttpURLConnection }

    @Test fun resumesAndChecksTheWholeFile() {
        part.writeBytes(data.copyOfRange(0, 91))
        val range = java.util.concurrent.atomic.AtomicReference<String>()
        runServer { ex ->
            range.set(ex.requestHeaders.getFirst("Range"))
            ex.responseHeaders.add("Content-Range", "bytes 91-${data.lastIndex}/${data.size}")
            ex.sendResponseHeaders(206, (data.size-91).toLong())
            ex.responseBody.write(data,91,data.size-91)
        }
        assertArrayEquals(data, transfer().download(ref).readBytes())
        assertEquals("bytes=91-", range.get()); assertFalse(part.exists())
    }
    @Test fun ignoredRangeRestartsWithoutAppending() {
        part.writeBytes(byteArrayOf(8,9))
        runServer { ex -> ex.sendResponseHeaders(200, data.size.toLong()); ex.responseBody.write(data) }
        assertArrayEquals(data, transfer().download(ref).readBytes())
    }
    private fun exactFreeSpace(): Long = diskMargin(ref.size) + ref.size - part.length()

    @Test fun downloadWithExactlyEnoughSpaceFinishesAsFreeSpaceFalls() {
        runServer { ex -> ex.sendResponseHeaders(200, data.size.toLong()); runCatching { ex.responseBody.write(data) } }
        val sampledLengths = mutableListOf<Long>()
        val result = transfer { sampledLengths += part.length(); exactFreeSpace() }.download(ref)
        assertArrayEquals(data, result.readBytes())
        assertTrue(sampledLengths.any { it in 1 until ref.size })
    }

    @Test fun resumeOnlyRequiresRoomForTheMissingSuffixAndReserve() {
        val offset = 256 * 1024
        part.writeBytes(data.copyOf(offset))
        val range = java.util.concurrent.atomic.AtomicReference<String>()
        runServer { ex ->
            range.set(ex.requestHeaders.getFirst("Range"))
            ex.responseHeaders.add("Content-Range", "bytes $offset-${data.lastIndex}/${data.size}")
            ex.sendResponseHeaders(206, (data.size - offset).toLong())
            ex.responseBody.write(data, offset, data.size - offset)
        }
        assertArrayEquals(data, transfer { exactFreeSpace() }.download(ref).readBytes())
        assertEquals("bytes=$offset-", range.get())
        assertFalse(part.exists())
    }

    @Test fun fullResponseToResumeRechecksUnwrittenBytesAfterTruncation() {
        val offset = 256 * 1024
        part.writeBytes(data.copyOf(offset))
        val sampledLengths = mutableListOf<Long>()
        runServer { ex -> ex.sendResponseHeaders(200, data.size.toLong()); runCatching { ex.responseBody.write(data) } }
        val result = transfer { sampledLengths += part.length(); exactFreeSpace() }.download(ref)
        assertArrayEquals(data, result.readBytes())
        assertEquals(offset.toLong(), sampledLengths.first())
        assertTrue(0L in sampledLengths)
    }

    @Test fun digestMismatchDeletesPartialAndDoesNotInstall() {
        runServer { ex -> ex.sendResponseHeaders(200, data.size.toLong()); ex.responseBody.write(ByteArray(data.size)) }
        assertThrows(InvalidTransfer::class.java) { transfer().download(ref) }
        assertFalse(part.exists()); assertFalse(installed.exists())
    }
    @Test fun badRangeNeverJoinsBytes() {
        part.writeBytes(byteArrayOf(5))
        runServer { ex -> ex.responseHeaders.add("Content-Range","bytes 5-7/8"); ex.sendResponseHeaders(206,3); ex.responseBody.write(byteArrayOf(0,0,0)) }
        assertThrows(InvalidTransfer::class.java) { transfer().download(ref) }
        assertFalse(installed.exists()); assertFalse(part.exists())
    }
    @Test fun rejectsLowStorageBeforeConnecting() {
        var calls = 0
        assertThrows(NotEnoughDisk::class.java) {
            VerifiedModelTransfer(dir,{diskMargin(ref.size) + ref.size - 1}) { calls++; error("unexpected connection") }.download(ref)
        }
        assertEquals(0, calls); assertFalse(part.exists())
    }
    @Test fun stopsWhenStorageDropsMidStream() {
        val samples = AtomicInteger()
        runServer { ex -> ex.sendResponseHeaders(200, data.size.toLong()); runCatching { ex.responseBody.write(data) } }
        assertThrows(NotEnoughDisk::class.java) {
            transfer { if (samples.incrementAndGet() < 3) Long.MAX_VALUE else exactFreeSpace() - 1 }.download(ref)
        }
        assertTrue(part.length() in 1 until ref.size); assertFalse(installed.exists())
    }
    @Test fun foreignRedirectNeverReceivesARequest() {
        val hits = AtomicInteger()
        runServer { ex -> hits.incrementAndGet(); ex.responseHeaders.add("Location", "https://example.org/file"); ex.sendResponseHeaders(302,-1) }
        assertThrows(InvalidTransfer::class.java) { transfer().download(ref) }
        assertEquals(1,hits.get()); assertFalse(installed.exists())
    }
    @Test fun explicitDiscardNeverDeletesCompletedBytes() {
        part.writeBytes(byteArrayOf(1, 2))
        installed.writeBytes(data)
        assertTrue(transfer().discardPartial(ref))
        assertFalse(part.exists())
        assertArrayEquals(data, installed.readBytes())
    }
    @Test fun verifiesPreviouslyFinishedFileWithoutNetwork() {
        installed.writeBytes(data)
        assertEquals(installed,VerifiedModelTransfer(dir, { 0 }) { error("unexpected connection") }.download(ref))
    }

    /** Sends [bytes] of what was asked for, then hangs up. */
    private fun dropping(requests: MutableList<Int>, bytes: (Int) -> Int) = runServer { ex ->
        val from = ex.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
        requests += from
        if (from > 0) ex.responseHeaders.add("Content-Range", "bytes $from-${data.lastIndex}/${data.size}")
        ex.sendResponseHeaders(if (from > 0) 206 else 200, (data.size - from).toLong())
        ex.responseBody.write(data, from, minOf(bytes(requests.size), data.size - from))
        ex.responseBody.flush()
    }

    @Test fun aConnectionThatKeepsDroppingStillFinishes() {
        val requests = mutableListOf<Int>()
        dropping(requests) { 150_000 }
        assertArrayEquals(data, transfer().download(ref).readBytes())
        assertEquals((0 until data.size step 150_000).toList(), requests)
        assertEquals(requests.size - 1, pauses)
        assertFalse(part.exists())
    }

    @Test fun aTryThatGetsNoFurtherGivesUpAndKeepsThePart() {
        val requests = mutableListOf<Int>()
        dropping(requests) { if (it <= 2) 100_000 else 0 }
        assertThrows(java.io.IOException::class.java) { transfer().download(ref) }
        assertEquals(listOf(0, 100_000, 200_000), requests)
        assertEquals(200_000L, part.length())
        assertFalse(installed.exists())
    }

    @Test fun stoppingDuringDropsEndsTheDownload() {
        val requests = mutableListOf<Int>()
        dropping(requests) { 100_000 }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            transfer().download(ref) { if (part.length() >= 300_000) throw java.util.concurrent.CancellationException() }
        }
        assertTrue(part.length() >= 300_000 && !installed.exists())
    }

    @Test fun theSpaceLeftFreeGrowsWithTheFile() {
        assertEquals(300_000_000L, diskMargin(1))
        assertEquals(300_000_000L, diskMargin(3_000_000_000))
        assertEquals(800_000_000L, diskMargin(8_000_000_000))
    }
}
