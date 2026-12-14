package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ToolCallRecord
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class GoogleAiStudioToolArgsPayloadTest {

    private fun requestWithCalls(vararg calls: ToolCallRecord) = ChatDispatchRequest(
        correlationId = "c1",
        modelId = "gemini-2.5-flash",
        messages = listOf(
            ChatMessage(id = "u1", correlationId = "c1", role = MessageRole.USER, content = "Look it up", createdAtEpochMs = 1L),
            ChatMessage(
                id = "a1",
                correlationId = "c1",
                role = MessageRole.ASSISTANT,
                content = "",
                createdAtEpochMs = 2L,
                turnMetadata = GeminiTurnMetadata(toolCalls = calls.toList())
            ),
            ChatMessage(id = "u2", correlationId = "c2", role = MessageRole.USER, content = "Thanks", createdAtEpochMs = 3L)
        ),
        attachments = emptyList()
    )

    private fun functionCallArgs(body: JsonObject): List<JsonObject> =
        body["contents"]!!.jsonArray[1].jsonObject["parts"]!!.jsonArray.map {
            it.jsonObject["functionCall"]!!.jsonObject["args"]!!.jsonObject
        }

    @Test
    fun blankOrMalformedArgumentsBecomeAnEmptyObjectInsteadOfThrowing() = runTest {
        val request = requestWithCalls(
            ToolCallRecord(id = "x1", name = "blank", argumentsJson = ""),
            ToolCallRecord(id = "x2", name = "cutOff", argumentsJson = """{"q":"wea"""),
            ToolCallRecord(id = "x3", name = "notAnObject", argumentsJson = "[1,2]")
        )

        val result = HttpGoogleAiStudioBackend().buildPayload(request)

        assertEquals(null, result.error)
        assertEquals(listOf(JsonObject(emptyMap()), JsonObject(emptyMap()), JsonObject(emptyMap())), functionCallArgs(result.body!!))
    }

    @Test
    fun wellFormedArgumentsAreSentUnchanged() = runTest {
        val request = requestWithCalls(ToolCallRecord(id = "x1", name = "search", argumentsJson = """{"q":"weather"}"""))

        val args = functionCallArgs(HttpGoogleAiStudioBackend().buildPayload(request).body!!).single()

        assertEquals("weather", args["q"]!!.jsonPrimitive.content)
    }
}
