package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderErrorCategory
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** Synthetic byte streams: reproduce cancellation while readLine is blocked, not just before a read. */
class SseStreamRecoveryTest {
    private fun event(content: String) = "data: {\"choices\":[{\"delta\":{\"content\":\"$content\"}}]}\n\n"

    private class ThenRead(private val first: ByteArray, private val next: () -> Int) : InputStream() {
        private var position = 0
        override fun read(): Int = if (position < first.size) first[position++].toInt() and 255 else next()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position == first.size) return next()
            val n = minOf(len, first.size - position)
            first.copyInto(b, off, position, position + n)
            position += n
            return n
        }
    }

    private fun cancelDuringRead(throws: Boolean, prefix: String) = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val late = CopyOnWriteArrayList<StreamDelta>()
        var result: AccumulatedStreamResult? = null
        var cause: Throwable? = null
        val input = ThenRead(prefix.toByteArray()) {
            entered.countDown()
            check(release.await(3, TimeUnit.SECONDS)) { "Reader not released" }
            if (throws) throw IOException("Synthetic socket closed")
            -1
        }
        val job = launch(Dispatchers.IO) {
            try {
                result = SseStreamReader.readSseStream(input, { if (cancelled.get()) late += it })
            } catch (t: Throwable) { cause = t; throw t }
        }
        try {
            assertTrue("Reader did not block", entered.await(3, TimeUnit.SECONDS))
            cancelled.set(true)
            job.cancel()
        } finally { release.countDown() }
        job.join()
        assertTrue(job.isCancelled)
        assertNull("Cancelled reader returned success", result)
        assertTrue("Cancellation must win over EOF/socket error: $cause", cause is CancellationException)
        assertTrue("Stale text/tool delta emitted: $late", late.isEmpty())
    }

    @Test fun cancellationDuringReadDoesNotFlushToolCallsOnEof() = cancelDuringRead(false,
        "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_a\",\"function\":{\"name\":\"lookup\",\"arguments\":\"{}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n")

    @Test fun cancellationDuringReadDoesNotFlushHeldTextOnEof() = cancelDuringRead(false, event("<"))

    @Test fun cancellationDuringReadWinsOverIOException() = cancelDuringRead(true, event("Partial"))
    @Test fun cancellationBeforeFirstOutputWinsOverIOException() = cancelDuringRead(true, "")

    @Test fun thinkingOnlyResetRemainsATransportError() = runTest {
        val bytes = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Thinking\"}}]}\n\n".toByteArray()
        try {
            SseStreamReader.readSseStream(ThenRead(bytes) { throw IOException("thinking reset") }, {})
            fail("Thinking alone must not turn a reset into an empty reply")
        } catch (error: IOException) { assertEquals("thinking reset", error.message) }
    }

    private val toolEvent = "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"a\",\"function\":{\"name\":\"lookup\",\"arguments\":\"{}\"}}]}}]}\n\n"
    @Test fun unfinishedToolResetRemainsATransportError() = runTest {
        val emitted = mutableListOf<StreamDelta>()
        try {
            SseStreamReader.readSseStream(ThenRead(toolEvent.toByteArray()) { throw IOException("tool reset") }, { emitted += it })
            fail("Incomplete tool alone must not turn a reset into an empty reply")
        } catch (error: IOException) { assertEquals("tool reset", error.message) }
        assertTrue(emitted.flatMap { it.toolCalls }.isEmpty())
    }

    @Test fun completedToolBeforeResetIsAssembledExactlyOnce() = runTest {
        val emitted = mutableListOf<StreamDelta>()
        val bytes = (toolEvent + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\n").toByteArray()
        val result = SseStreamReader.readSseStream(ThenRead(bytes) { throw IOException("after terminal reason") }, { emitted += it })
        assertEquals(1, result.metadata!!.toolCalls.size)
        assertEquals(result.metadata.toolCalls, emitted.flatMap { it.toolCalls })
        assertFalse(result.metadata.isTruncated)
    }

    @Test fun midStreamErrorReleasesAcceptedSplitterTail() = runTest {
        val emitted = mutableListOf<StreamDelta>()
        val bytes = (event("<") + "data: {\"error\":{\"code\":429,\"message\":\"rate limit exceeded\"}}\n\n").toByteArray()
        val result = SseStreamReader.readSseStream(ByteArrayInputStream(bytes), { emitted += it })
        assertEquals("<", result.text)
        assertEquals("<", emitted.joinToString("") { it.textDelta })
        assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, result.streamError?.category)
    }

    @Test fun closeFailureDoesNotDiscardACompletedReply() = runTest {
        val input = object : ByteArrayInputStream((event("Complete") + "data: [DONE]\n\n").toByteArray()) {
            override fun close() { throw IOException("close failed after completion") }
        }
        val result = SseStreamReader.readSseStream(input, {})
        assertEquals("Complete", result.text)
        assertFalse(result.metadata?.isTruncated ?: false)
    }

    @Test fun thinkingOnlyEofExplainsInterruptionInsteadOfEmptyReply() = runTest {
        val result = body("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Thinking\"}}]}\n\n") as ChatDispatchResult.Failure
        assertTrue(result.error.userMessage, result.error.userMessage.contains("ended"))
        assertTrue(result.error.technicalDetail.orEmpty(), result.error.technicalDetail.orEmpty().contains("stream_interrupted"))
    }

    @Test fun unfinishedToolEofExplainsInterruptionInsteadOfEmptyReply() = runTest {
        val result = body(toolEvent) as ChatDispatchResult.Failure
        assertTrue(result.error.userMessage, result.error.userMessage.contains("ended"))
        assertTrue(result.error.technicalDetail.orEmpty(), result.error.technicalDetail.orEmpty().contains("tool_call_incomplete"))
    }

    @Test fun timeoutAfterAcceptedTextPreservesPartialAndMarksInterruption() = runTest {
        val input = ThenRead(event("Partial").toByteArray()) { throw SocketTimeoutException("Synthetic read timeout") }
        val result = SseStreamReader.readSseStream(input, {})
        assertEquals("Partial", result.text)
        assertEquals("stream_interrupted", result.metadata?.finishReason)
        assertEquals(true, result.metadata?.isTruncated)
        assertNull(result.streamError)
    }

    @Test fun resetAfterAcceptedHeldTextReleasesTailAndMarksInterruption() = runTest {
        val result = SseStreamReader.readSseStream(ThenRead(event("<").toByteArray()) {
            throw IOException("Synthetic connection reset")
        }, {})
        assertEquals("<", result.text)
        assertEquals("stream_interrupted", result.metadata?.finishReason)
        assertEquals(true, result.metadata?.isTruncated)
    }

    @Test fun timeoutBeforeAnyChunkStillThrowsForNetworkErrorClassification() = runTest {
        try {
            SseStreamReader.readSseStream(ThenRead(byteArrayOf()) { throw SocketTimeoutException("before first event") }, {})
            fail("Expected timeout")
        } catch (_: SocketTimeoutException) { }
    }

    @Test fun transportErrorDoesNotDispatchUnterminatedTrailingEvent() = runTest {
        val first = event("Partial") + "data: {\"choices\":[{\"delta\":{\"content\":\"STALE\"}}]}\n"
        val raw = mutableListOf<String>()
        val result = SseStreamReader.readSseStream(ThenRead(first.toByteArray()) { throw IOException("reset") }, {}, onRawEvent = { raw += it })
        assertEquals("Partial", result.text)
        assertEquals(1, raw.size)
        assertEquals(true, result.metadata?.isTruncated)
    }

    @Test fun utf8BomDoesNotDropFirstEvent() = runTest {
        val result = SseStreamReader.readSseStream(ByteArrayInputStream(("\uFEFF" + event("A") + "data: [DONE]\n\n").toByteArray()), {})
        assertEquals("A", result.text)
        assertFalse(result.metadata?.isTruncated ?: false)
    }

    @Test fun oneByteReadsDecodeUtf8AndCrLf() = runTest {
        val bytes = (event("héllo 🙂").replace("\n", "\r\n") + "data: [DONE]\r\n\r\n").toByteArray()
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(len, 1))
        }
        val deltas = mutableListOf<StreamDelta>()
        val result = SseStreamReader.readSseStream(input, { deltas += it })
        assertEquals("héllo 🙂", result.text)
        assertEquals(listOf("héllo 🙂"), deltas.map { it.textDelta })
        assertFalse(result.metadata?.isTruncated ?: false)
    }

    private suspend fun body(payload: String) = SseStreamReader.handleSuccessBody(
        200, "text/event-stream; charset=utf-8", { ByteArrayInputStream(payload.toByteArray()) },
        true, "synthetic", false, "test", {})

    @Test fun streamingBodyPreservesInterruptionMetadata() = runTest {
        val result = body(event("Partial")) as ChatDispatchResult.Success
        assertEquals("Partial", result.assistantText)
        assertTrue(result.wasStreamed)
        assertEquals("stream_interrupted", result.turnMetadata?.finishReason)
        assertEquals(true, result.turnMetadata?.isTruncated)
    }

    @Test fun streamingBodyReturns429AfterPartialDeltas() = runTest {
        val result = body(event("Partial") + "data: {\"error\":{\"code\":429,\"message\":\"rate limit exceeded\"}}\n\n")
        assertEquals(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, (result as ChatDispatchResult.Failure).error.category)
    }

    @Test fun jsonErrorEnvelopeOnStreamRequestRemains401() = runTest {
        val result = SseStreamReader.handleSuccessBody(200, "application/json", {
            ByteArrayInputStream("{\"error\":{\"code\":401,\"message\":\"Invalid API key\"}}".toByteArray())
        }, true, "synthetic", false, "test", {}, route = com.hydrogen.ai.model.ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)
        assertEquals(ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401, (result as ChatDispatchResult.Failure).error.category)
    }

    @Test fun contentFilterBeforeBlankResetKeepsTheProviderPolicyOutcome() = runTest {
        val bytes = "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"content_filter\"}]}\n\n".toByteArray()
        val result = SseStreamReader.handleSuccessBody(200, "text/event-stream", {
            ThenRead(bytes) { throw IOException("synthetic reset after filter") }
        }, true, "synthetic", false, "test", {}) as ChatDispatchResult.Failure
        assertEquals(ProviderErrorCategory.CONTENT_FILTERED, result.error.category)
    }
    @Test fun reasoningOnlyLengthLimitExplainsThatNoAnswerWasReady() = runTest {
        for (reason in listOf("length", "MAX_TOKENS")) {
            val bytes = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Thinking\"},\"finish_reason\":\"$reason\"}]}\n\n"
            val actualProtocol = if (reason == "MAX_TOKENS") "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Thinking\",\"thought\":true}]},\"finishReason\":\"MAX_TOKENS\"}]}\n\n" else bytes
            val result = body(actualProtocol) as ChatDispatchResult.Failure
            assertFalse(result.error.userMessage, result.error.userMessage.contains("empty reply"))
            assertTrue(result.error.technicalDetail.orEmpty().contains(reason))
        }
    }
}
