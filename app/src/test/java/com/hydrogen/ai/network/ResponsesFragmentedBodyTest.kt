package com.hydrogen.ai.network

import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsesFragmentedBodyTest {
    private class OneByteStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var closed = false
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, minOf(1, length))

        override fun close() {
            closed = true
            super.close()
        }
    }

    @Test
    fun oneByteCrLfReadsPreserveUtf8DeltasAndAbsentUsage() = runTest {
        val body = listOf(
            """{"type":"response.output_text.delta","delta":"旅途🚲"}""",
            """{"type":"response.output_text.delta","delta":"结束。"}""",
            """{"type":"response.completed","response":{"status":"completed"}}""",
            """{"type":"response.output_text.delta","delta":"不应显示"}"""
        ).joinToString("") { "data: $it\r\n\r\n" }
        val input = OneByteStream(body.toByteArray(Charsets.UTF_8))
        val deltas = mutableListOf<String>()

        val result = OpenAiResponsesProtocol.readSuccess(
            contentType = "text/event-stream",
            useStream = true,
            openBody = { input },
            model = "fixture-model",
            usedVision = false,
            serviceName = null
        ) { delta ->
            if (delta.textDelta.isNotEmpty()) deltas += delta.textDelta
        }

        val success = result as ChatDispatchResult.Success
        assertEquals(listOf("旅途🚲", "结束。"), deltas)
        assertEquals("旅途🚲结束。", success.assistantText)
        assertTrue(success.wasStreamed)
        assertEquals("stop", success.turnMetadata?.finishReason)
        assertNull(success.usage)
        assertTrue(input.closed)
    }
}
