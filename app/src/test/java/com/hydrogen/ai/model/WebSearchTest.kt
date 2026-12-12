package com.hydrogen.ai.model

import com.hydrogen.ai.network.ChatDispatchRequest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class WebSearchTest {
    private val openAi = RelayConfig(
        baseUrl = "https://api.openai.com", modelId = "gpt-5.4", openAiProtocol = OpenAiProtocol.RESPONSES
    )
    private val gemini = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")
    private val turn = ChatMessage("q", "q", MessageRole.USER, "Who won?", 1L)
    private val text = ChatDispatchRequest("1", modelId = openAi.modelId, messages = listOf(turn), attachments = emptyList())
    private val photo = AttachmentManifestItem("img", "photo.png", "image/png", 40, "file:/synthetic/photo.png")

    @Test fun disabledByDefaultAndOnlyOfficialModelRoutesAreEligible() {
        assertNull(text.searchFor(openAi))
        assertFalse(WebSearch.enabled(gemini))
        val on = openAi.copy(webSearchEnabled = true)
        for (url in listOf("https://api.openai.com", "https://api.openai.com:443/v1", "HTTPS://API.OPENAI.COM/v1/responses/")) {
            assertEquals(WebSearch.OPENAI, text.searchFor(on.copy(baseUrl = url)))
        }
        for (url in listOf("http://api.openai.com", "https://api.openai.com.attacker.invalid",
            "https://api.openai.com@invalid.example", "https://example.com/api.openai.com",
            "https://api.openai.com:8443", "https://api.openai.com/proxy/v1/responses",
            "https://api.openai.com?param=value", "http://127.0.0.1:1234", "https://openrouter.ai/api")) {
            assertNull(url, text.searchFor(on.copy(baseUrl = url)))
        }
        assertNull(text.searchFor(on.copy(openAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS)))
        assertNull(text.searchFor(on.copy(route = ProviderRoute.ANTHROPIC_MESSAGES)))
        assertNull(text.searchFor(on.copy(route = ProviderRoute.LOCAL_OFFLINE)))
        for (model in listOf("gpt-4.1-nano", "gpt-4o-realtime-preview", "gpt-5-search-api", "o3-mini", "whisper-1", "other")) {
            assertNull(model, WebSearch.supportedBy(on.copy(modelId = model)))
        }
        assertEquals(WebSearch.GOOGLE, WebSearch.supportedBy(gemini))
        for (model in listOf("gemma-3", "models/gemma-3-27b-it", "gemini-1.5-pro", "gemini-2.5-flash-tts")) {
            assertNull(model, WebSearch.supportedBy(gemini.copy(modelId = model)))
        }
    }

    @Test fun consentSurvivesTheRightConnectionAndAffectsRetryIdentity() {
        for (off in listOf(openAi, gemini)) {
            val on = off.copy(webSearchEnabled = true)
            val saved = SavedConnections.from(on, true, 42)!!
            assertEquals(saved, SavedConnections.decode(SavedConnections.encode(listOf(saved))).single())
            assertTrue(SavedConnections.serverLabel(saved).contains("web search"))
            val preference = ChatConnectionPreference.capture(on)!!
            val restored = Json.decodeFromString(ChatConnectionPreference.serializer(),
                Json.encodeToString(ChatConnectionPreference.serializer(), preference)).applyTo(RelayConfig())!!
            assertTrue(WebSearch.enabled(restored))
            assertFalse(ReplyRequestProfile.from(on).sameRequestTarget(ReplyRequestProfile.from(off)))
        }
        val unsupported = openAi.copy(baseUrl = "https://other.example", webSearchEnabled = true)
        assertFalse(SavedConnections.from(unsupported, true, 42)!!.webSearchEnabled)
        assertFalse(ChatConnectionPreference.capture(unsupported)!!.webSearchEnabled)
        assertFalse(ReplyRequestProfile.from(unsupported).webSearchEnabled)
        val forged = ChatConnectionPreference.capture(openAi.copy(webSearchEnabled = true))!!.copy(baseUrl = "https://other.example")
        assertNull(forged.applyTo(openAi))
        val legacy = ChatConnectionPreference.capture(gemini)!!.copy(modelId = "gemma-3", webSearchEnabled = true)
        val restored = legacy.applyTo(openAi)!!
        assertEquals("gemma-3", restored.modelId)
        assertFalse(restored.webSearchEnabled)
    }

    @Test fun photoRoundsMixedHistoryAndComparisonsDoNotInheritTextSearch() {
        for (config in listOf(openAi, gemini).map { it.copy(webSearchEnabled = true) }) {
            val request = text.copy(modelId = config.modelId)
            val mixed = listOf(turn.copy(attachments = listOf(photo)), turn.copy(id = "later"))
            assertNotNull(request.searchFor(config))
            assertNull(request.copy(attachments = listOf(photo)).searchFor(config))
            assertNull(request.copy(messages = mixed).searchFor(config))
            assertNull(request.copy(modelId = "different").searchFor(config))
            assertFalse(WebSearch.forTurn(config, mixed).webSearchEnabled)
            assertTrue(WebSearch.forTurn(config, listOf(turn)).webSearchEnabled)
        }
    }

    @Test fun searchRepliesCannotOfferPcActionsAndUntrustedStoredDomainsAreRechecked() {
        val reply = turn.copy(role = MessageRole.ASSISTANT)
        assertTrue(reply.allowsPcProposal)
        assertFalse(reply.copy(requestProfile = ReplyRequestProfile.from(openAi.copy(webSearchEnabled = true))).allowsPcProposal)
        val evidence = WebSearchResult(listOf(
            WebSource("Bad", "javascript:bad", "trusted.example"),
            WebSource("Bad", "https://x@y.example", "trusted.example"),
            WebSource("Unsafe ](file:///path)", "https://actual.example/path", "trusted.example", listOf(3))
        ))
        val sourced = reply.copy(turnMetadata = GeminiTurnMetadata(webSearch = evidence))
        assertFalse(sourced.allowsPcProposal)
        assertEquals("actual.example", evidence.safeSources().single().domain)
        val export = ConversationMarkdownExporter.messageText(sourced)
        assertTrue(export.contains("[actual.example](https://actual.example/path)"))
        assertFalse(export.contains("file:"))
        assertFalse(export.contains("trusted.example"))
        val spans = (MarkdownParser.parse(evidence.inlineMarkdown(reply.content)).single() as MdBlock.Paragraph).spans
        assertEquals("[1]", spans.single { it.url == "https://actual.example/path" }.text)
        assertEquals(sourced, Json.decodeFromString(ChatMessage.serializer(), Json.encodeToString(ChatMessage.serializer(), sourced)))
    }

    @Test fun unsafeOffsetsMustNotChangeCodeOrDocuments() {
        val sources = WebSearchResult(listOf(WebSource("A","https://a.example", "a.example",listOf(-2, 3, 500))))
        for (body in listOf("```kt\nval n = 4\n```", "a `code` sample", "    example", "[abc](https://b.example)",
            "<pdf title=\"Example\">this is a PDF</pdf>")) {
            assertEquals(body, body, sources.inlineMarkdown(body))
        }
    }
}
