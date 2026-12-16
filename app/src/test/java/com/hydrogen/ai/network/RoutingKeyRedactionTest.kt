package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A key with no known shape, echoed back by a server, must not be kept with the chat or offered for copying. */
class RoutingKeyRedactionTest {

    private val key = "mykey-7Q2w9Zx41"   // no recognised prefix, so only the sent key can hide it

    private class Echoing(private val message: String, private val detail: String, private val layer: String = "client") : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
            RelayHealthResult.Failure(error())
        override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult =
            ModelListResult.Failure("$message $detail")
        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult = ChatDispatchResult.Failure(error())
        private fun error() = ProviderError(
            category = ProviderErrorCategory.values().first(),
            httpStatus = 401,
            userMessage = message,
            technicalDetail = detail,
            sourceLayer = layer
        )
    }

    private fun router(backend: ChatBackend) = RoutingChatBackend(backend, backend, backend)
    private val request = ChatDispatchRequest(correlationId = "c1", messages = emptyList(), attachments = emptyList())

    @Test
    fun theSentKeyIsHiddenOnEveryRoute() = runTest {
        val backend = Echoing(
            message = "The server refused key $key.",
            detail = "401 {\"error\":\"invalid key '$key'\", \"escaped\":\"${java.net.URLEncoder.encode("$key/", "UTF-8")}\"}"
        )
        for (route in listOf(ProviderRoute.GEMINI_HYDROGEN_RELAY, ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, ProviderRoute.ANTHROPIC_MESSAGES)) {
            val config = RelayConfig(route = route)
            val sent = router(backend).sendChat(request, config, key) { } as ChatDispatchResult.Failure
            assertFalse(route.name, sent.error.userMessage.contains(key))
            assertFalse(route.name, sent.error.technicalDetail.contains(key))
            assertTrue(sent.error.technicalDetail.contains(SecretRedactor.HIDDEN))
            assertEquals(401, sent.error.httpStatus)

            val health = router(backend).checkHealth(config, key) as RelayHealthResult.Failure
            assertFalse(health.error.technicalDetail.contains(key))
            val models = router(backend).listModels(config, key) as ModelListResult.Failure
            assertFalse(models.message.contains(key))
        }
    }

    @Test
    fun diagnosticTextStaysScrubbedWhenLabelAndKnownValueMatch() = runTest {
        val marker = "z".repeat(12)
        val backend = Echoing("Token: $marker", "status", "source $marker")
        val route = router(backend)
        val sent = route.sendChat(request, RelayConfig(), marker) { } as ChatDispatchResult.Failure
        assertEquals("Token: [hidden]", sent.error.userMessage)
        assertEquals("source [hidden]", sent.error.sourceLayer)
        val models = route.listModels(RelayConfig(), marker) as ModelListResult.Failure
        assertEquals("Token: [hidden] status", models.message)
    }

    @Test
    fun shortAndEncodedValuesStayOutOfReports() = runTest {
        val marker = listOf("q", "z").joinToString(" ")
        val backend = Echoing("Invalid $marker", "input q%20z or q+z")
        val error = (router(backend).checkHealth(RelayConfig(), marker) as RelayHealthResult.Failure).error
        assertEquals("Invalid [hidden]", error.userMessage)
        assertEquals("input [hidden] or [hidden]", error.technicalDetail)
    }

    @Test
    fun plainWordsWithoutTheKeyAreLeftAsWritten() = runTest {
        val words = "Token: your plan ran out. Check the API key page."
        val backend = Echoing(message = words, detail = "HTTP 429")
        val sent = router(backend).sendChat(request, RelayConfig(), key) { } as ChatDispatchResult.Failure
        assertEquals(words, sent.error.userMessage)
        val noKey = router(backend).sendChat(request, RelayConfig(), null) { } as ChatDispatchResult.Failure
        assertEquals(words, noKey.error.userMessage)
    }
}
