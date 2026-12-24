package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.SpendReceipt
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the line under the newest reply says, and what it leaves out rather than guess. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class ReplyTelemetryTest {
    private val request = SpendReceipt("Google Gemini", input = 6_000, output = 1_200, estimatedNanoUsd = 4_000_000)
    private val reply = ChatMessage("a", "t", MessageRole.ASSISTANT, "Hi", 1, modelId = "gemini-2.5-flash",
        spend = listOf(request), replyMs = 3_100)

    private fun line(message: ChatMessage) = ReplyTelemetry.line(message, RuntimeEnvironment.getApplication().resources)

    @Test fun modelTokensCostAndTime() =
        assertEquals("Gemini 2.5 Flash · 7,200 tokens · $0.004 · 3.1 s", line(reply))

    @Test @Config(qualifiers = "zh-rCN") fun theSameInChinese() =
        assertEquals("Gemini 2.5 Flash · 7,200 个 token · $0.004 · 3.1 秒", line(reply))

    @Test fun photoReadsCountToo() =
        assertEquals("Gemini 2.5 Flash · 14,400 tokens · $0.008 · 3.1 s", line(reply.copy(spend = listOf(request, request.copy(photoRead = true)))))

    @Test fun aPartIsNeverShownAsTheWhole() {
        val unknown = SpendReceipt("Google Gemini", unfinished = true)
        assertEquals("Gemini 2.5 Flash · 3.1 s", line(reply.copy(spend = listOf(request, unknown))))
        assertEquals("Gemini 2.5 Flash · 7,200 tokens · 3.1 s", line(reply.copy(spend = listOf(request.copy(estimatedNanoUsd = null)))))
        val credits = request.copy(estimatedNanoUsd = null, reportedNanoCredits = 1_250_000)
        assertEquals("Gemini 2.5 Flash · 14,400 tokens · 3.1 s", line(reply.copy(spend = listOf(request, credits))))
        assertEquals("Gemini 2.5 Flash · 7,200 tokens · 0.0013 credits · 3.1 s", line(reply.copy(spend = listOf(credits))))
    }

    @Test fun nothingWithoutAMeasurement() {
        assertNull(line(reply.copy(spend = emptyList(), replyMs = null)))
        for (status in MessageStatus.entries - MessageStatus.COMPLETED) assertNull(line(reply.copy(status = status)))
        assertNull(line(reply.copy(role = MessageRole.USER)))
    }

    @Test fun shortNumbers() {
        fun time(ms: Long) = line(reply.copy(spend = emptyList(), replyMs = ms))!!.substringAfter(" · ")
        assertEquals(listOf("0.0 s", "59.9 s", "1 min 0 s", "2 min 5 s"), listOf(0L, 59_949, 59_960, 125_000).map(::time))
        fun cost(nanos: Long) = ReplyTelemetry.amount(nanos, Locale.US)
        assertEquals(listOf("0", "0.000012", "0.13", "1.00", "1,234.50"),
            listOf(0L, 12_345, 125_000_000, 1_000_000_000, 1_234_500_000_000).map(::cost))
        assertEquals("0,004", ReplyTelemetry.amount(4_000_000, Locale.GERMANY))
    }
}
