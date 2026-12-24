package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.RelayConfig
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTestTest {
    private val config = RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://service.example", "demo-model",
        webSearchEnabled = true, reasoningMode = ReasoningMode.HIGH)

    private class Fake(val answer: suspend (ChatDispatchRequest) -> ChatDispatchResult) : ChatBackend {
        val requests = mutableListOf<ChatDispatchRequest>()
        val configs = mutableListOf<RelayConfig>()
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("A test is not a ping")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            requests += request
            configs += config
            return answer(request)
        }
    }

    private fun refused(status: Int, detail: String) = ChatDispatchResult.Failure(
        ProviderError(ProviderErrorCategory.BAD_REQUEST_400, status, "Not accepted.", detail, sourceLayer = "relay"))

    @Test fun asksTheChosenModelForOneTokenAndNothingElse() = runTest {
        val backend = Fake { ChatDispatchResult.Success("H", it.modelId) }
        assertNull(ModelTest.run(backend, config, "made-up", 1))
        val request = backend.requests.single()
        assertEquals("demo-model", request.modelId)
        assertEquals(1, request.completionTokenBudget)
        assertEquals(listOf(ModelTest.PROMPT), request.messages.map { it.content })
        assertFalse(request.stream)
        assertFalse("A test isn't sent again by itself", request.resendWhenBusy)
        assertFalse(backend.configs.single().webSearchEnabled)
        assertEquals(ReasoningMode.AUTO, backend.configs.single().reasoningMode)
    }

    @Test fun aReplyThatRanOutOfRoomIsAReply() = runTest {
        val backend = Fake { ChatDispatchResult.Failure(refused(200, "finish_reason=length").error, unsafeToRepeat = false, cutShort = true) }
        assertNull(ModelTest.run(backend, config, "made-up", 1))
    }

    @Test fun oneTokenTooFewIsAskedOnceMoreWithSixteen() = runTest {
        val backend = Fake {
            if (it.completionTokenBudget == 1) refused(400, "Invalid 'max_output_tokens': integer below minimum value. Expected >= 16")
            else ChatDispatchResult.Success("Hello", it.modelId)
        }
        assertNull(ModelTest.run(backend, config, "made-up", 1))
        assertEquals(listOf(1, 16), backend.requests.map { it.completionTokenBudget })
    }

    @Test fun otherRefusalsAreReportedAfterOneTry() = runTest {
        for (status in listOf(400, 401, 404)) {
            val backend = Fake { refused(status, "No such model") }
            assertEquals(status, ModelTest.run(backend, config, "made-up", 1)?.httpStatus)
            assertEquals(1, backend.requests.size)
        }
    }

    @Test fun aSilentModelIsReportedAfterAMinute() = runTest {
        val problem = ModelTest.run(Fake { delay(10 * 60_000); error("too late") }, config, "made-up", 1)
        assertEquals(ModelTest.SLOW, problem?.userMessage)
        assertEquals(ProviderErrorCategory.NETWORK_TIMEOUT, problem?.category)
    }

    /** The real OpenAI-format code against a server on this machine. */
    @Test fun aModelThatOnlyHadRoomToThinkPassesOverHttp() = runBlocking {
        val bodies = mutableListOf<JsonObject>()
        var reply = """{"choices":[{"index":0,"message":{"role":"assistant","content":""},"finish_reason":"length"}]}"""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            bodies += Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, reply.length.toLong())
            exchange.responseBody.use { it.write(reply.encodeToByteArray()) }
        }
        server.start()
        try {
            val local = config.copy(baseUrl = "http://127.0.0.1:${server.address.port}")
            assertNull(ModelTest.run(HttpGeminiHydrogenRelayBackend(), local, "made-up", 1))
            assertEquals(1, bodies.single()["max_tokens"]?.jsonPrimitive?.int)
            assertEquals(1, bodies.single()["messages"]?.jsonArray?.size)
            reply = "<html>Sign in to the network</html>"
            assertTrue("A web page is not a model", ModelTest.run(HttpGeminiHydrogenRelayBackend(), local, "made-up", 1) != null)
        } finally {
            server.stop(0)
        }
    }

    @Test fun eachFormatCarriesTheLimitUnderItsOwnName() = runTest {
        val google = Fake { ChatDispatchResult.Success("H", it.modelId) }
        ModelTest.run(google, config, "made-up", 1)
        val request = google.requests.single()
        val body = HttpGoogleAiStudioBackend().buildPayload(request).body!!
        assertEquals(1, body["generationConfig"]!!.jsonObject["maxOutputTokens"]!!.jsonPrimitive.int)
        val limited = buildJsonObject { put("max_tokens", 1) }
        assertEquals(setOf("max_completion_tokens"), HttpGeminiHydrogenRelayBackend().withReplyLimit(limited, "https://api.openai.com").keys)
        assertEquals(limited, HttpGeminiHydrogenRelayBackend().withReplyLimit(limited, "https://service.example"))
    }
}
