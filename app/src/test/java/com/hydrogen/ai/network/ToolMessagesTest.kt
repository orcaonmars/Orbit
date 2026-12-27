package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ToolCallRecord
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One question, one tool, one answer, in each format, through the real backends against a local server. */
class ToolMessagesTest {
    private val replies = ArrayDeque<String>()
    private val bodies = CopyOnWriteArrayList<JsonObject>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            bodies += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
            val reply = replies.removeFirst().toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}"
    @After fun stop() = server.stop(0)

    private val tool = ModelTool("notes_find", "Finds notes", Json.parseToJsonElement("""{"properties":{"q":{"type":"string"}}}""").jsonObject)
    private val question = ChatMessage(id = "q", correlationId = "c", role = MessageRole.USER, content = "Where is my note?", createdAtEpochMs = 1)

    private fun events(vararg data: String) = data.joinToString("") { "data: $it\n\n" }

    private fun ask(backend: ChatBackend, config: RelayConfig, rounds: List<ToolRound> = emptyList(), tools: List<ModelTool> = listOf(tool)) = runBlocking {
        backend.sendChat(ChatDispatchRequest(correlationId = "c", modelId = config.modelId, messages = listOf(question), attachments = emptyList(),
            tools = tools, toolRounds = rounds), config, "key-0123456789abcdef")
    }

    /** Asks, answers the tool request, asks again, and returns the first result with both request bodies. */
    private fun bothSteps(backend: ChatBackend, config: RelayConfig, first: String, second: String): ChatDispatchResult.Success {
        replies += first
        replies += second
        val asked = ask(backend, config) as? ChatDispatchResult.Success ?: throw AssertionError("no tool request")
        val calls = asked.turnMetadata!!.toolCalls
        assertEquals(listOf("notes_find" to """{"q":"keys"}"""), calls.map { it.name to it.argumentsJson })
        val answered = ask(backend, config, listOf(ToolRound(asked.assistantText, calls, asked.toolReply, listOf(ToolAnswer("in the drawer")))))
        assertEquals("In the drawer.", (answered as ChatDispatchResult.Success).assistantText)
        assertTrue(answered.turnMetadata?.toolCalls.isNullOrEmpty())
        return asked
    }

    private fun JsonObject.list(name: String): JsonArray = getValue(name).jsonArray

    @Test fun signedChatCallsSurviveThreeToolRounds() {
        val backend = HttpGeminiHydrogenRelayBackend()
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "gateway-model")
        // The gateway interleaves identical tools, then sends the first signature after the arguments.
        replies += events(
            """{"choices":[{"delta":{"tool_calls":[{"index":1,"id":"b","function":{"name":"notes_find","arguments":"{}"},"thought_signature":"b/+=="},{"index":0,"id":"a","function":{"name":"notes_find","arguments":"{}"}}]}}]}""",
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"extra_content":{"google":{"thought_signature":"a-01/+=","other":"private"}}}]},"finish_reason":"tool_calls"}]}""", "[DONE]"
        )
        replies += events(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c","thoughtSignature":"c-sealed","function":{"name":"notes_find","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}""", "[DONE]"
        )
        replies += events(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"d","function":{"name":"notes_find","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}""", "[DONE]"
        )
        replies += events("""{"choices":[{"delta":{"content":"Found it."},"finish_reason":"stop"}]}""", "[DONE]")
        val rounds = mutableListOf<ToolRound>()
        repeat(3) {
            val result = ask(backend, config, rounds) as ChatDispatchResult.Success
            val calls = result.turnMetadata!!.toolCalls
            rounds += ToolRound(result.assistantText, calls, result.toolReply, calls.map { ToolAnswer("answer " + it.id) })
            assertFalse(Json.encodeToString(result.turnMetadata).contains("a-01/+="))
        }
        assertEquals("Found it.", (ask(backend, config, rounds) as ChatDispatchResult.Success).assistantText)
        for ((index, body) in bodies.drop(1).withIndex()) {
            val messages = body.list("messages").map { it.jsonObject }
            val calls = messages.flatMap { (it["tool_calls"] as? JsonArray).orEmpty() }.map { it.jsonObject }
            val ids = listOf("a", "b", "c", "d").take(index + 2)
            assertEquals(ids, calls.map { it.getValue("id").jsonPrimitive.content })
            assertEquals(ids, messages.mapNotNull { it["tool_call_id"]?.jsonPrimitive?.content })
            assertEquals("""{"google":{"thought_signature":"a-01/+="}}""", calls[0]["extra_content"].toString())
            assertEquals("b/+==", calls[1].getValue("thought_signature").jsonPrimitive.content)
            assertFalse("extra_content" in calls[1])
            if (index >= 1) assertEquals("c-sealed", calls[2].getValue("thoughtSignature").jsonPrimitive.content)
            if (index == 2) assertEquals(setOf("id", "type", "function"), calls[3].keys)
        }
    }

    @Test fun completeChatResponseKeepsOnlyTheSignaturesOnItsOwnCall() {
        val response = """{"choices":[{"message":{"tool_calls":[{"id":"a","function":{"name":"notes_find","arguments":"{}"},"extra_content":{"google":{"thought_signature":"sealed-a"}}},{"id":"b","function":{"name":"notes_find","arguments":"{}"},"provider_specific_fields":{"thought_signature":"sealed-b","other":"omit"}}]}}]}"""
        val calls = RelayResponseParser.parseCompleteResponse(response)!!.toolCalls
        val round = ToolRound("", calls, null, calls.map { ToolAnswer("done") })
        val sent = ToolMessages.chatRound(round).first().list("tool_calls")
        assertEquals("""{"google":{"thought_signature":"sealed-a"}}""", sent[0].jsonObject["extra_content"].toString())
        assertEquals("""{"thought_signature":"sealed-b"}""", sent[1].jsonObject["provider_specific_fields"].toString())
        assertFalse("extra_content" in sent[1].jsonObject)
    }

    @Test fun chatFormat() {
        bothSteps(HttpGeminiHydrogenRelayBackend(), RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "local-model"),
            events("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"notes_find","arguments":"{\"q\":"}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"keys\"}"}}]},"finish_reason":"tool_calls"}]}""", "[DONE]"),
            events("""{"choices":[{"delta":{"content":"In the drawer."},"finish_reason":"stop"}]}""", "[DONE]"))
        val offered = bodies[0].list("tools").single().jsonObject["function"]!!.jsonObject
        assertEquals("notes_find", offered["name"]!!.jsonPrimitive.content)
        assertEquals("object", offered["parameters"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val (said, answer) = bodies[1].list("messages").takeLast(2).map { it.jsonObject }
        assertEquals(JsonNull, said["content"])
        assertEquals("""{"id":"call_1","type":"function","function":{"name":"notes_find","arguments":"{\"q\":\"keys\"}"}}""", said.list("tool_calls").single().toString())
        assertEquals("""{"role":"tool","tool_call_id":"call_1","content":"in the drawer"}""", answer.toString())
    }

    @Test fun responsesFormat() {
        val reasoning = """{"type":"reasoning","id":"rs_1","summary":[],"encrypted_content":"sealed"}"""
        val call = """{"type":"function_call","id":"fc_1","call_id":"call_1","name":"notes_find","arguments":"{\"q\":\"keys\"}","status":"completed"}"""
        bothSteps(HttpGeminiHydrogenRelayBackend(), RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "gpt-5.2",
            openAiProtocol = OpenAiProtocol.RESPONSES),
            // The last event leaves the items out, as some services do.
            events("""{"type":"response.output_item.done","item":$reasoning}""", """{"type":"response.output_item.done","item":$call}""",
                """{"type":"response.completed","response":{"status":"completed","output":[]}}"""),
            events("""{"type":"response.output_text.delta","delta":"In the drawer."}""", """{"type":"response.completed","response":{"status":"completed"}}"""))
        assertEquals("function", bodies[0].list("tools").single().jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("""["reasoning.encrypted_content"]""", bodies[0]["include"].toString())
        val input = bodies[1].list("input")
        assertEquals(4, input.size)
        assertEquals(reasoning, input[1].toString())
        assertEquals("""{"type":"function_call","call_id":"call_1","name":"notes_find","arguments":"{\"q\":\"keys\"}"}""", input[2].toString())
        assertEquals("""{"type":"function_call_output","call_id":"call_1","output":"in the drawer"}""", input[3].toString())
    }

    @Test fun anthropicFormat() {
        bothSteps(HttpAnthropicMessagesBackend(), RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = url, modelId = "claude-sonnet-4-6"),
            events("""{"type":"message_start","message":{"usage":{"input_tokens":5}}}""",
                """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Look it up"}}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig"}}""",
                """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"notes_find","input":{}}}""",
                """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"q\":"}}""",
                """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"\"keys\"}"}}""",
                """{"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":9}}""", """{"type":"message_stop"}"""),
            events("""{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"In the drawer."}}""",
                """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}""", """{"type":"message_stop"}"""))
        assertTrue("input_schema" in bodies[0].list("tools").single().jsonObject)
        val (said, answer) = bodies[1].list("messages").takeLast(2).map { it.jsonObject.list("content") }
        assertEquals("""[{"type":"thinking","thinking":"Look it up","signature":"sig"},{"type":"tool_use","id":"toolu_1","name":"notes_find","input":{"q":"keys"}}]""", said.toString())
        assertEquals("""[{"type":"tool_result","tool_use_id":"toolu_1","content":"in the drawer"}]""", answer.toString())
    }

    @Test fun googleFormat() {
        val call = ToolCallRecord("x", "notes_find", """{"q":"keys"}""", thoughtSignature = "sig")
        val (said, answer) = ToolMessages.googleRound(ToolRound("", listOf(call), null, listOf(ToolAnswer("no", failed = true))))
        assertEquals("""{"role":"model","parts":[{"functionCall":{"name":"notes_find","args":{"q":"keys"}},"thoughtSignature":"sig"}]}""", said.toString())
        assertEquals("""{"role":"user","parts":[{"functionResponse":{"name":"notes_find","response":{"error":"no"}}}]}""", answer.toString())
        val request = ChatDispatchRequest("c", messages = listOf(question), attachments = emptyList(), tools = listOf(tool),
            toolRounds = listOf(ToolRound("", listOf(call), null, listOf(ToolAnswer("yes")))))
        val body = runBlocking { HttpGoogleAiStudioBackend().buildPayload(request) }.body!!
        assertEquals(listOf("user", "model", "user"), body.list("contents").map { it.jsonObject["role"]!!.jsonPrimitive.content })
        assertTrue("parametersJsonSchema" in body.list("tools").single().jsonObject.list("functionDeclarations").single().jsonObject)
        assertFalse("tools" in runBlocking { HttpGoogleAiStudioBackend().buildPayload(request.copy(tools = emptyList())) }.body!!)
    }

    /** Earlier steps still name the tools, so they stay in the request, but the model may only answer. */
    @Test fun aClosedRequestAsksForAnAnswerInEveryFormat() {
        fun body(backend: ChatBackend, config: RelayConfig): JsonObject = runBlocking {
            replies += events("[DONE]")
            backend.sendChat(ChatDispatchRequest("c", config.modelId, listOf(question), emptyList(), tools = listOf(tool), toolsClosed = true), config, "key-0123456789abcdef")
            bodies.last().also { assertTrue("tools" in it) }
        }
        val relay = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "local-model")
        assertEquals("\"none\"", body(HttpGeminiHydrogenRelayBackend(), relay)["tool_choice"].toString())
        assertEquals("\"none\"", body(HttpGeminiHydrogenRelayBackend(), relay.copy(openAiProtocol = OpenAiProtocol.RESPONSES))["tool_choice"].toString())
        assertEquals("""{"type":"none"}""", body(HttpAnthropicMessagesBackend(),
            RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = url, modelId = "claude-sonnet-4-6"))["tool_choice"].toString())
        val google = ChatDispatchRequest("c", messages = listOf(question), attachments = emptyList(), tools = listOf(tool), toolsClosed = true)
        assertEquals("""{"functionCallingConfig":{"mode":"NONE"}}""", runBlocking { HttpGoogleAiStudioBackend().buildPayload(google) }.body!!["toolConfig"].toString())
    }

    @Test fun aRequestThatCouldNotBeReadIsLeftOutOfTheNextStep() {
        fun call(id: String) = Json.parseToJsonElement("""{"type":"function_call","call_id":"$id","name":"x","arguments":"{}"}""")
        val round = ToolRound("", listOf(ToolCallRecord("a", "x", "{}")), JsonArray(listOf(call("a"), call("b"))), listOf(ToolAnswer("ok")))
        assertEquals(listOf("function_call", "function_call_output"), ToolMessages.responsesRound(round).map { it["type"]!!.jsonPrimitive.content })
    }

    @Test fun brokenRequestsAreNeverGuessedAt() {
        val items = listOf("""{"type":"function_call","call_id":"a","name":"x","arguments":"{\"q\":"}""", """{"type":"function_call","name":"x","arguments":"{}"}""",
            """{"type":"function_call","call_id":"b","name":"x","arguments":""}""").map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(listOf(ToolCallRecord("b", "x", "{}")), ToolMessages.responsesCalls(items))
        val blocks = ToolMessages.Blocks()
        listOf("""{"index":0,"content_block":{"type":"tool_use","id":"a","name":"x","input":{}}}""", """{"index":0,"delta":{"partial_json":"{\"q\":"}}""")
            .forEach { blocks.observe(Json.parseToJsonElement(it).jsonObject) }
        assertEquals(null, blocks.finish())
        assertEquals(JsonPrimitive("object"), ToolMessages.chatTools(listOf(tool.copy(parameters = JsonObject(emptyMap()))))
            .single().jsonObject["function"]!!.jsonObject["parameters"]!!.jsonObject["type"])
    }
}
