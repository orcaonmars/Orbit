package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A model can load, or think, for minutes before its first word. Nothing arrives until then. */
class SlowFirstWordTest {
    private class Quiet(url: URL, private val quietMs: Int, private val body: String) : HttpURLConnection(url) {
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun getContentType() = "application/json"
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int =
            if (readTimeout in 1..quietMs) throw SocketTimeoutException("Read timed out") else 200
        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray())
    }

    private val chat = ChatDispatchRequest(
        "turn", "slow", listOf(ChatMessage("u", "turn", MessageRole.USER, "Hello", 1L)), emptyList(), stream = false
    )

    private fun answer(result: ChatDispatchResult) = (result as? ChatDispatchResult.Success)?.assistantText ?: result.toString()

    @Test fun aHostedModelMayThinkForFourMinutes() = runTest {
        val replies = mapOf(
            OpenAiProtocol.CHAT_COMPLETIONS to """{"choices":[{"message":{"content":"Done"},"finish_reason":"stop"}]}""",
            OpenAiProtocol.RESPONSES to
                """{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"Done"}]}]}"""
        )
        for ((protocol, body) in replies) {
            val backend = HttpGeminiHydrogenRelayBackend(openChatConnection = { Quiet(it, 240_000, body) })
            val config = RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://api.example.com", "slow",
                streamingEnabled = false, openAiProtocol = protocol)
            assertEquals("$protocol", "Done", answer(backend.sendChat(chat, config, "test-key") {}))
        }
    }

    @Test fun geminiMayThinkForFourMinutes() = runTest {
        val body = """{"candidates":[{"content":{"parts":[{"text":"Done"}]},"finishReason":"STOP"}]}"""
        val backend = HttpGoogleAiStudioBackend(openChatConnection = { Quiet(it, 240_000, body) })
        val config = RelayConfig(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "slow", streamingEnabled = false)
        assertEquals("Done", answer(backend.sendChat(chat, config, "AIza" + "x".repeat(35)) {}))
    }

    @Test fun aSilentServerStillEndsTheWait() = runTest {
        val backend = HttpGeminiHydrogenRelayBackend(openChatConnection = { Quiet(it, Int.MAX_VALUE, "") })
        val config = RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://api.example.com", "slow", streamingEnabled = false)
        assertTrue(backend.sendChat(chat, config, "test-key") {} is ChatDispatchResult.Failure)
    }
}
