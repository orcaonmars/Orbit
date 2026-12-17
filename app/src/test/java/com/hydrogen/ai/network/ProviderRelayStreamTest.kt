package com.hydrogen.ai.network

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ProviderRelayStreamTest {
    private val busy = """{"error":{"type":"overloaded_error"}}"""
    private fun events(vararg payloads: String) = payloads.joinToString("") { "data: $it\n\n" }.byteInputStream()
    private suspend fun chat(first: String, collect: (StreamDelta) -> Unit = {}): ChatDispatchResult.Failure =
        SseStreamReader.handleSuccessBody(
            200, "text/event-stream", { events(first, busy) }, true, "m", false, "fixture",
            onStreamDelta = { collect(it) }
        ) as ChatDispatchResult.Failure

    @Test fun anIncompleteToolOrRefusalCannotBeMisreadAsARejectionBeforeOutput() = runTest {
        val starts = listOf(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"read"}}]}}]}""",
            """{"choices":[{"delta":{"function_call":{"name":"read"}}}]}""",
            """{"choices":[{"delta":{"refusal":"Cannot help"}}]}""",
            """{"choices":[{"delta":{"content":[{"type":"tool_call"}]}}]}""",
            """{"choices":[{"delta":{"reasoning_details":[{"type":"encrypted"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"read"}}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"thoughtSignature":"opaque"}]}}]}""",
            """{"candidates":[{"finishReason":"SAFETY"}]}""",
            """{"choices":[null,{"delta":{"tool_calls":[{}]}}]}""",
            """{"candidates":[null,{"content":{"parts":[{"functionCall":{}}]}}]}""",
            "unreadable frame"
        )
        for (start in starts) {
            val failure = chat(start)
            assertTrue(start, failure.unsafeToRepeat)
            var calls = 0
            val result = sendWithOverloadRetry({}, pause = { fail("waited for an unsafe retry") }) {
                calls++
                failure
            }
            assertSame(failure, result)
            assertEquals(1, calls)
        }
    }

    @Test fun anErrorEnvelopeWithConcurrentOutputNeverPermitsAnotherAttempt() = runTest {
        val mixed = """{"error":{"type":"overloaded_error"},"choices":[{"delta":{"tool_calls":[{}]}}]}"""
        for (stream in listOf(true, false)) {
            val failure = SseStreamReader.handleSuccessBody(
                200, if (stream) "text/event-stream" else "application/json",
                { if (stream) events(mixed) else mixed.byteInputStream() }, stream, "m", false, "fixture", {}
            ) as ChatDispatchResult.Failure
            assertTrue(failure.unsafeToRepeat)
        }
    }

    @Test fun explicitlyRejectedPlainTextStaysAvailableForAReviewedContinuation() = runTest {
        val text = StringBuilder()
        val failure = chat("""{"choices":[{"delta":{"content":"A precise start"}}]}""") { text.append(it.textDelta) }
        assertEquals("A precise start", text.toString())
        assertFalse(failure.unsafeToRepeat)
        assertEquals(RelayReason.OUTAGE, RelayReason.from(failure.error))
    }

    @Test fun hiddenMessagesBlocksAreNotTextEvenIfNoDeltaWasEmitted() = runTest {
        for (type in listOf("tool_use", "server_tool_use", "redacted_thinking", "thinking")) {
            val outcome = HttpAnthropicMessagesBackend.readEventStream(events(
                """{"type":"content_block_start","content_block":{"type":"$type"}}""",
                """{"type":"error","error":{"type":"overloaded_error"}}"""
            ), null) { fail("no UI delta expected") }
            val failure = outcome.toResult(200, "m", false, true, null) as ChatDispatchResult.Failure
            assertTrue(type, failure.unsafeToRepeat)
        }
    }

    @Test fun responsesStreamMarksToolsRefusalsAndHiddenItemsWithoutPlayingThemBack() = runTest {
        val starts = listOf(
            """{"type":"response.output_item.added","item":{"type":"function_call"}}""",
            """{"type":"response.function_call_arguments.delta","delta":"{"}""",
            """{"type":"response.refusal.delta","delta":"No"}""",
            """{"type":"response.output_item.added","item":{"type":"reasoning"}}"""
        )
        for (start in starts) {
            val acc = OpenAiResponsesProtocol.Accumulator()
            OpenAiResponsesProtocol.readEventStream(events(start, """{"type":"error","code":"overloaded_error"}"""),
                null, acc) {}
            val result = OpenAiResponsesProtocol.finish(acc, "m", false, true, null)
            assertTrue(start, (result as ChatDispatchResult.Failure).unsafeToRepeat)
        }
    }

    @Test fun responsesErrorChecksTopLevelAndNestedOutputBeforeRetrying() = runTest {
        val errors = listOf(
            """{"type":"error","code":"overloaded_error","output":[{"type":"function_call"}]}""",
            """{"type":"error","code":"overloaded_error","response":{"output":[null]}}""",
            """{"type":"response.failed","response":{"error":{"code":"overloaded_error"}},"output":"unknown"}""",
            """{"type":"response.failed","response":{"error":{"code":"overloaded_error"},"output":{}}}"""
        )
        for (event in errors) {
            val acc = OpenAiResponsesProtocol.Accumulator()
            OpenAiResponsesProtocol.readEventStream(events(event), null, acc) {}
            val result = OpenAiResponsesProtocol.finish(acc, "m", false, true, null)
            assertTrue(event, (result as ChatDispatchResult.Failure).unsafeToRepeat)
        }
        val json = OpenAiResponsesProtocol.finishJsonBody(
            """{"error":{"code":"overloaded_error"},"output":[null]}""", "m", false, null)
        assertTrue((json as ChatDispatchResult.Failure).unsafeToRepeat)
    }

    @Test fun anUnterminatedLastErrorCanBeDisplayedButDoesNotAuthorizeAnotherRequest() = runTest {
        for (ending in listOf("", "\n", "\n\n")) {
            fun input(data: String) = "data: $data$ending".byteInputStream()
            val chat = SseStreamReader.handleSuccessBody(
                200, "text/event-stream", { input(busy) }, true, "m", false, "fixture", {}
            )
            val responses = OpenAiResponsesProtocol.Accumulator()
            OpenAiResponsesProtocol.readEventStream(
                input("""{"type":"error","code":"overloaded_error"}"""), null, responses
            ) {}
            val messages = HttpAnthropicMessagesBackend.readEventStream(
                input("""{"type":"error","error":{"type":"overloaded_error"}}"""), null
            ) {}
            for (result in listOf(chat, OpenAiResponsesProtocol.finish(responses, "m", false, true, null),
                messages.toResult(200, "m", false, true, null))) {
                val failure = result as ChatDispatchResult.Failure
                assertEquals(RelayReason.OUTAGE, RelayReason.from(failure.error))
                assertEquals(ending != "\n\n", failure.unsafeToRepeat)
            }
        }
    }

    @Test fun aSecondAttemptAndRedactionPreserveTheNoRepeatFlag() = runTest {
        var sends = 0
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("not used")
            override suspend fun sendChat(
                request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit
            ) = ChatDispatchResult.Failure(
                RelayErrorClassifier.classifyHttpError(503, ""), unsafeToRepeat = ++sends == 2
            )
        }
        val router = RoutingChatBackend(backend, backend, backend) {}
        val result = router.sendChat(ChatDispatchRequest("c", messages = emptyList(), attachments = emptyList()),
            RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES), null)
        assertEquals(2, sends)
        assertTrue((result as ChatDispatchResult.Failure).unsafeToRepeat)
    }

    @Test fun batchReaderStopsBeforeRepeatingThePartOrSendingAnotherPart() = runTest {
        val photos = (1..4).map { AttachmentManifestItem("id$it", "photo", "image/jpeg", 10, "private") }
        val user = ChatMessage("id", "turn", MessageRole.USER, "sort", 1L, attachments = photos)
        var sends = 0
        val result = PhotoBatchReader(DispatchImagePacker(null)) { fail("unsafe retry") }.prepare(
            ChatDispatchRequest("c", messages = listOf(user), attachments = photos), 1, "fixture",
            send = {
                sends++
                ChatDispatchResult.Failure(RelayErrorClassifier.classifyHttpError(503, ""), unsafeToRepeat = true)
            }
        )
        assertEquals(1, sends)
        assertTrue((result as PhotoBatchReader.Outcome.Failed).failure.unsafeToRepeat)
    }
}
