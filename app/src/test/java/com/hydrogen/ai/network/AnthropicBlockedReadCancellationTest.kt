package com.hydrogen.ai.network

import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AnthropicBlockedReadCancellationTest {
    @Test fun cancelledEofDoesNotDispatchAnEventWaitingForItsBlankLine() = runBlocking {
        val prefix = "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"STALE\"}}\n".toByteArray()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val emitted = CopyOnWriteArrayList<StreamDelta>()
        var returned = false
        val input = object : InputStream() {
            var position = 0
            override fun read(): Int {
                if (position < prefix.size) return prefix[position++].toInt() and 255
                entered.countDown()
                check(release.await(3, TimeUnit.SECONDS))
                return -1
            }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (position == prefix.size) return read()
                val count = minOf(length, prefix.size - position)
                prefix.copyInto(bytes, offset, position, position + count)
                position += count
                return count
            }
        }
        val job = launch(Dispatchers.IO) {
            HttpAnthropicMessagesBackend.readEventStream(input, null) { emitted += it }
            returned = true
        }
        try {
            assertTrue("Reader never blocked", entered.await(3, TimeUnit.SECONDS))
            job.cancel()
        } finally { release.countDown() }
        job.join()
        assertFalse("Cancelled reader returned a reply outcome", returned)
        assertTrue("Cancelled buffered event was emitted: $emitted", emitted.isEmpty())
    }
}
