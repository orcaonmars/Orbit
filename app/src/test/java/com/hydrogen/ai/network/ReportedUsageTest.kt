package com.hydrogen.ai.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ReportedUsageTest {
    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject

    private fun result(raw: String, stream: Boolean = false) = runBlocking {
        SseStreamReader.handleSuccessBody(
            200, if (stream) "text/event-stream" else "application/json", { raw.byteInputStream() },
            stream, "demo", false, "test", {}
        ) as ChatDispatchResult.Success
    }

    private fun stream(vararg data: String) = data.joinToString("") { "data: $it\n\n" }

    @Test fun usageOptInIsOnlyForDirectStreamingChat() {
        val backend = HttpGeminiHydrogenRelayBackend()
        val original = obj("""{"stream":true}""")
        assertEquals(obj("""{"include_usage":true}"""),
            backend.withStreamUsage(original, "https://api.openai.com/v1", true)["stream_options"])
        assertSame(original, backend.withStreamUsage(original, "https://api.openai.com", false))
        for (url in listOf("http://localhost:8080", "https://api.openai.com.example", "https://api.openai.com/other",
            "https://openrouter.ai/api", "http://api.openai.com")) {
            assertSame(original, backend.withStreamUsage(original, url, true))
        }
    }

    @Test fun cumulativeStreamKeepsOnlyFinalSnapshotEvenAfterFinish() {
        val reply = result(stream(
            """{"choices":[{"delta":{"content":"A"}}],"usage":{"prompt_tokens":5,"completion_tokens":1}}""",
            """{"choices":[{"delta":{"content":"B"},"finish_reason":"stop"}]}""",
            """{"choices":[],"usage":{"prompt_tokens":5,"completion_tokens":2,"total_tokens":7,"prompt_tokens_details":{"cached_tokens":3},"cost":0.000023}}""",
            "[DONE]"
        ), true)
        assertEquals("AB", reply.assistantText)
        assertEquals(TokenUsage(5, 2, cachedInputTokens = 3, reportedNanoCredits = 23000), reply.usage)
    }

    @Test fun incompleteStreamAndMissingLastUsageAreNotPricedFromEarlyCounts() {
        val early = """{"choices":[{"delta":{"content":"A"}}],"usage":{"prompt_tokens":5,"completion_tokens":1}}"""
        assertNull(result(stream(early), true).usage)
        assertNull(result(stream(early, """{"choices":[{"delta":{"content":"B"},"finish_reason":"stop"}]}""", "[DONE]"), true).usage)
    }

    @Test fun generateIncludesReasoningOnceAndCacheIsPartOfInput() {
        val reply = result("""{"candidates":[{"content":{"parts":[{"text":"OK"}]}}],"usageMetadata":{
            "promptTokenCount":40,"cachedContentTokenCount":20,"candidatesTokenCount":10,
            "thoughtsTokenCount":5,"toolUsePromptTokenCount":3,"totalTokenCount":58}}""")
        assertEquals(TokenUsage(43, 15, 5, 20), reply.usage)
    }

    @Test fun responsesKeepsWriteLifetimesAndDoesNotAddReasoningTwice() {
        val raw = """{"usage":{"input_tokens":18,"output_tokens":10,"total_tokens":28,
            "input_tokens_details":{"cached_tokens":5,"cache_write_tokens":6,
            "cache_write_tokens_details":{"ttl_30m_tokens":4,"ttl_12h_tokens":2}},
            "output_tokens_details":{"reasoning_tokens":2}}}"""
        assertEquals(TokenUsage(18, 10, 2, 5, 6, 2), OpenAiResponsesProtocol.usageOf(obj(raw)))
        assertNull(OpenAiResponsesProtocol.usageOf(obj(raw.replace(":4,", ":3,"))))
    }

    @Test fun nativeMessageInputAddsReadAndWrittenTokensButNotStartingOutput() {
        val counts = """{"input_tokens":15,"cache_creation_input_tokens":20,
            "cache_creation":{"ephemeral_5m_input_tokens":20,"ephemeral_1h_input_tokens":0},
            "cache_read_input_tokens":10,"output_tokens":1}""".replace("\n", "")
        val expected = TokenUsage(45, 8, cachedInputTokens = 10, cacheWriteTokens = 20, extendedWriteTokens = 0)
        val body = """{"content":[{"type":"text","text":"A"}],"usage":${counts.replace("tokens\":1}", "tokens\":8}")}}"""
        assertEquals(expected, HttpAnthropicMessagesBackend.parseCompleteReply(body, null).usage)
        val start = """{"type":"message_start","message":{"usage":$counts}}"""
        val block = """{"type":"content_block_delta","delta":{"type":"text_delta","text":"A"}}"""
        val last = """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":8}}"""
        val stop = """{"type":"message_stop"}"""
        fun read(vararg frames: String) = runBlocking {
            HttpAnthropicMessagesBackend.readEventStream(stream(*frames).byteInputStream(), null) {}.usage
        }
        assertEquals(expected, read(start, block, last, last, stop))
        assertNull(read(start, block, stop))
        val provisional = """{"type":"message_delta","delta":{},"usage":{"output_tokens":1}}"""
        assertNull(read(start, block, provisional, block, stop))
        assertEquals(expected, read(start, block, provisional, block, last, stop))
    }

    @Test fun malformedMetadataIsNotABillAndCannotLoseTheAnswer() {
        for (bad in listOf(
            """"prompt_tokens":-1""", """"prompt_tokens":"2"""", """"prompt_tokens":1.5""",
            """"prompt_tokens":1000000001""", """"prompt_tokens":1,"total_tokens":99""",
            """"prompt_tokens":5,"prompt_tokens_details":{"cached_tokens":6}""",
            """"prompt_tokens":4,"prompt_tokens_details":{"cached_tokens":2,"cache_write_tokens":3}""",
            """"prompt_tokens":4,"prompt_tokens_details":false"""
        )) {
            val answer = result("""{"choices":[{"message":{"content":"kept"}}],"usage":{"completion_tokens":2,$bad}}""")
            assertEquals("kept", answer.assistantText)
            assertNull(answer.usage)
        }
    }

    @Test fun creditZeroAndMissingAreDistinctAndUnsafeDecimalsIgnored() {
        fun credits(value: String) = ReportedUsage.completions(obj("""{"usage":{"cost":$value}}"""))?.reportedNanoCredits
        assertEquals(0L, credits("0"))
        assertEquals(2L, credits("2e-9"))
        for (bad in listOf("null", "-2", "true", "1e-80000000", "1e-10", "1000001", "\"7\"", "{}")) {
            assertNull(credits(bad))
        }
    }
}
