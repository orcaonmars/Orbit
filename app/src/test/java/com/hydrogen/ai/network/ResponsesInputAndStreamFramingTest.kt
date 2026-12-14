package com.hydrogen.ai.network

import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.ProviderErrorCategory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Responses API: malformed chat input, the full request shape, SSE framing and how a finished reply is labelled. */
class ResponsesInputAndStreamFramingTest {

    private fun array(text: String) = Json.parseToJsonElement(text) as JsonArray

    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun inputItemsDropUnknownPartsPartsWithoutUrlsAndMessagesWithoutRole() {
        val chat = array(
            """[
                {"role":"user","content":[
                    {"type":"text","text":"Look"},
                    {"type":"input_audio","input_audio":{"data":"AAAA"}},
                    {"type":"image_url","image_url":{}},
                    {"type":"image_url","image_url":{"url":"https://img.example/a.png"}},
                    {"type":"text"},
                    "stray"
                ]},
                {"content":"no role"},
                "not an object",
                {"role":"assistant"}
            ]"""
        )
        val input = OpenAiResponsesProtocol.inputItems(chat)
        assertEquals(2, input.size)

        val parts = input[0].jsonObject["content"]!!.jsonArray
        assertEquals(3, parts.size)
        assertEquals("input_text", parts[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("Look", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("input_image", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("https://img.example/a.png", parts[1].jsonObject["image_url"]!!.jsonPrimitive.content)
        // A text part with no text still goes as an empty input_text rather than a malformed part.
        assertEquals("input_text", parts[2].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("", parts[2].jsonObject["text"]!!.jsonPrimitive.content)

        // A message with a role but no content is sent with empty string content, never without a content key.
        val reply = input[1].jsonObject
        assertEquals("assistant", reply["role"]!!.jsonPrimitive.content)
        assertEquals("", reply["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun fullRequestBodyWithEveryOptionIsExactlyTheDocumentedShape() {
        val body = OpenAiResponsesProtocol.requestBody(
            model = "gpt-5", stream = false, input = JsonArray(emptyList()),
            maxOutputTokens = 512, reasoningEffort = "high", webSearch = true
        )
        val expected = obj(
            """{"model":"gpt-5","input":[],"stream":false,"store":false,
                "tools":[{"type":"web_search"}],"tool_choice":"auto",
                "max_output_tokens":512,"reasoning":{"effort":"high"}}"""
        )
        assertEquals(expected, body)
        assertEquals(expected.keys.toList(), body.keys.toList())
    }

    @Test
    fun refusalAndRawReasoningDeltasAreReadAndTheJsonTypeWinsOverTheEventLine() {
        val refusal = OpenAiResponsesProtocol.parseEvent(
            """{"type":"response.refusal.delta","delta":"I can't"}""", null, null
        )
        assertEquals(OpenAiResponsesProtocol.ResponsesEvent.Text("I can't"), refusal)

        val raw = OpenAiResponsesProtocol.parseEvent(
            """{"type":"response.reasoning_text.delta","delta":"step 1"}""", null, null
        )
        assertEquals(OpenAiResponsesProtocol.ResponsesEvent.Thinking("step 1"), raw)

        val named = OpenAiResponsesProtocol.parseEvent("""{"delta":"Hi"}""", "response.output_text.delta", null)
        assertEquals(OpenAiResponsesProtocol.ResponsesEvent.Text("Hi"), named)

        val typed = OpenAiResponsesProtocol.parseEvent(
            """{"type":"response.output_text.delta","delta":"x"}""", "error", null
        )
        assertEquals(OpenAiResponsesProtocol.ResponsesEvent.Text("x"), typed)

        // A non-string delta is not text.
        assertEquals(
            OpenAiResponsesProtocol.ResponsesEvent.Ignored,
            OpenAiResponsesProtocol.parseEvent("""{"type":"response.output_text.delta","delta":5}""", null, null)
        )

        val bare = OpenAiResponsesProtocol.parseEvent("""{"type":"response.completed"}""", null, null)
            as OpenAiResponsesProtocol.ResponsesEvent.Finished
        assertNull(bare.response)
        assertEquals(false, bare.incomplete)
    }

    @Test
    fun streamJoinsMultiLineDataSkipsCommentsAndStopsAtTheTerminalEvent() = runTest {
        val body = ": keep-alive\n" +
            "event: response.output_text.delta\n" +
            "data: {\"delta\":\"Hel\"}\n" +
            "\n" +
            "data: {\"type\":\"response.output_text.delta\",\n" +
            "data: \"delta\":\"lo\"}\n" +
            "\n" +
            "id: 7\n" +
            "retry: 1000\n" +
            "data: {\"type\":\"response.reasoning_text.delta\",\"delta\":\"think\"}\n" +
            "\n" +
            "data: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n" +
            "\n" +
            "data: {\"type\":\"response.output_text.delta\",\"delta\":\" after the end\"}\n" +
            "\n"
        val deltas = mutableListOf<StreamDelta>()
        val acc = OpenAiResponsesProtocol.Accumulator()
        OpenAiResponsesProtocol.readEventStream(body.byteInputStream(), null, acc) { deltas += it }

        assertEquals(
            listOf(StreamDelta(textDelta = "Hel"), StreamDelta(textDelta = "lo"), StreamDelta(thinkingDelta = "think")),
            deltas
        )
        val result = OpenAiResponsesProtocol.finish(acc, "gpt-5", usedVision = false, streamed = true, serviceName = null)
        assertEquals(
            ChatDispatchResult.Success(
                assistantText = "Hello",
                modelId = "gpt-5",
                turnMetadata = GeminiTurnMetadata(thinkingSummary = "think", finishReason = "stop", isTruncated = false),
                usedVision = false,
                wasStreamed = true,
                usage = null
            ),
            result
        )
    }

    @Test
    fun anEventNameDoesNotLeakIntoTheNextEventAfterAnEmptyFrame() = runTest {
        val body = "event: response.output_text.delta\n" +
            "\n" +
            "data: {\"delta\":\"leak\"}\n" +
            "\n" +
            "data: {\"type\":\"response.completed\"}\n" +
            "\n"
        val deltas = mutableListOf<StreamDelta>()
        val acc = OpenAiResponsesProtocol.Accumulator()
        OpenAiResponsesProtocol.readEventStream(body.byteInputStream(), "Example", acc) { deltas += it }
        assertTrue(deltas.isEmpty())
        val failure = OpenAiResponsesProtocol.finish(acc, "m", false, true, "Example") as ChatDispatchResult.Failure
        assertEquals(ProviderErrorCategory.UNKNOWN_PROTOCOL, failure.error.category)
    }

    @Test
    fun aFinalEventWithoutTheClosingBlankLineIsStillReadAndMarkedInterrupted() = runTest {
        val body = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"tail\"}"
        val acc = OpenAiResponsesProtocol.Accumulator()
        val seen = StringBuilder()
        OpenAiResponsesProtocol.readEventStream(body.byteInputStream(), null, acc) { seen.append(it.textDelta) }
        assertEquals("tail", seen.toString())
        val success = OpenAiResponsesProtocol.finish(acc, "m", false, true, null) as ChatDispatchResult.Success
        assertEquals("tail", success.assistantText)
        assertEquals("stream_interrupted", success.turnMetadata!!.finishReason)
        assertTrue(success.turnMetadata!!.isTruncated)
    }

    private fun finishJson(body: String) = OpenAiResponsesProtocol.finishJsonBody(body, "m", false, "Example")

    private fun message(vararg parts: String) =
        """{"type":"message","role":"assistant","content":[${parts.joinToString(",")}]}"""

    @Test
    fun incompleteRepliesAreLabelledByTheirReason() {
        val partText = """{"type":"output_text","text":"Part"}"""

        val filtered = finishJson(
            """{"status":"incomplete","incomplete_details":{"reason":"content_filter"},"output":[${message(partText)}]}"""
        ) as ChatDispatchResult.Success
        assertEquals("Part", filtered.assistantText)
        assertEquals("content_filter", filtered.turnMetadata!!.finishReason)
        assertTrue(filtered.turnMetadata!!.isTruncated)

        val noReason = finishJson("""{"status":"incomplete","output":[${message(partText)}]}""")
            as ChatDispatchResult.Success
        assertEquals("length", noReason.turnMetadata!!.finishReason)

        val blocked = finishJson(
            """{"status":"incomplete","incomplete_details":{"reason":"content_filter"},"output":[]}"""
        ) as ChatDispatchResult.Failure
        assertEquals(ProviderErrorCategory.CONTENT_FILTERED, blocked.error.category)
        assertEquals("status=incomplete; reason=content_filter", blocked.error.technicalDetail)
    }

    @Test
    fun errorEnvelopeWinsOverOutputButAJsonNullErrorDoesNot() {
        val output = message("""{"type":"output_text","text":"Looks fine"}""")
        assertTrue(
            finishJson("""{"status":"completed","error":{"code":"server_error","message":"boom"},"output":[$output]}""")
                is ChatDispatchResult.Failure
        )
        val ok = finishJson("""{"status":"completed","error":null,"output":[$output]}""") as ChatDispatchResult.Success
        assertEquals("Looks fine", ok.assistantText)
        assertEquals("stop", ok.turnMetadata!!.finishReason)
        assertTrue(finishJson("""{"status":"failed","output":[$output]}""") is ChatDispatchResult.Failure)
    }

    @Test
    fun refusalPartIsShownAsTheReplyAndBlankReasoningIsDropped() {
        val refusal = message("""{"type":"refusal","refusal":"I can't help with that."}""")
        val body = """{"status":"completed","output":[
            {"type":"reasoning","summary":[{"type":"summary_text","text":"   "}]},
            $refusal
        ]}"""
        val success = finishJson(body) as ChatDispatchResult.Success
        assertEquals("I can't help with that.", success.assistantText)
        assertNull(success.turnMetadata!!.thinkingSummary)
        assertEquals(false, success.wasStreamed)
    }
}
