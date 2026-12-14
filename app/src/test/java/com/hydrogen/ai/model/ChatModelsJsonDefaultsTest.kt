package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chats saved by older versions only hold the fields that existed then; everything newer must fall back safely. */
class ChatModelsJsonDefaultsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun aMessageWithOnlyItsOriginalFieldsGetsTheDocumentedDefaults() {
        val decoded = json.decodeFromString(
            ChatMessage.serializer(),
            """{"id":"m1","correlationId":"c1","role":"ASSISTANT","content":"hi","createdAtEpochMs":5}"""
        )

        assertEquals(
            ChatMessage(id = "m1", correlationId = "c1", role = MessageRole.ASSISTANT, content = "hi", createdAtEpochMs = 5),
            decoded
        )
        assertEquals(HydrogenDefaults.PRIMARY_MODEL_ID, decoded.modelId)
        assertEquals(MessageStatus.COMPLETED, decoded.status)
        assertTrue(decoded.attachments.isEmpty())
        assertTrue(decoded.otherVersions.isEmpty())
        assertEquals(0, decoded.versionIndex)
        assertFalse(decoded.comparison)
        assertNull(decoded.thinkingMs)
        assertNull(decoded.error)
        assertNull(decoded.turnMetadata)
        assertNull(decoded.requestProfile)
    }

    @Test
    fun aConversationWithOnlyItsOriginalFieldsIsAPlainUnpinnedChat() {
        val decoded = json.decodeFromString(
            Conversation.serializer(),
            """{"id":"c","title":"Trip","createdAtEpochMs":1,"updatedAtEpochMs":2}"""
        )

        assertEquals(Conversation(id = "c", title = "Trip", createdAtEpochMs = 1, updatedAtEpochMs = 2), decoded)
        assertEquals(ProviderRoute.GEMINI_HYDROGEN_RELAY, decoded.route)
        assertEquals("", decoded.systemPrompt)
        assertFalse(decoded.pinned)
        assertFalse(decoded.archived)
        assertFalse(decoded.temporary)
        assertNull(decoded.projectId)
        assertNull(decoded.preferredConnection)
    }

    @Test
    fun anEmptyRelayConfigIsTheDefaultOne() {
        val decoded = json.decodeFromString(RelayConfig.serializer(), "{}")

        assertEquals(RelayConfig(), decoded)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, decoded.openAiProtocol)
        assertEquals(ReasoningMode.AUTO, decoded.reasoningMode)
        assertEquals(ImageLimits.AUTOMATIC, decoded.maxImagesPerRequest)
        assertFalse(decoded.webSearchEnabled)
        assertFalse(decoded.rememberTokenInKeystore)
    }

    @Test
    fun aRelayConfigRoundTripsEveryField() {
        val config = RelayConfig(
            route = ProviderRoute.ANTHROPIC_MESSAGES,
            baseUrl = "https://example.invalid/v1",
            modelId = "model-a",
            maxContextTokensBudget = 64_000,
            maxImagesPerRequest = 3,
            maxImageBytes = 1_024L,
            streamingEnabled = false,
            webSearchEnabled = true,
            reasoningMode = ReasoningMode.LOW,
            openRouterReasoningModels = setOf("model-a"),
            openAiProtocol = OpenAiProtocol.RESPONSES
        )

        assertEquals(config, json.decodeFromString(RelayConfig.serializer(), json.encodeToString(RelayConfig.serializer(), config)))
    }

    @Test
    fun turnMetadataNeverWritesAnEmptyWebSearchEvenWhenDefaultsAreWritten() {
        val encoded = json.encodeToString(GeminiTurnMetadata.serializer(), GeminiTurnMetadata(finishReason = "STOP"))

        assertFalse(encoded.contains("\"webSearch\""))
        assertTrue(encoded.contains("\"isTruncated\":false"))
        assertTrue(encoded.contains("\"finishReason\":\"STOP\""))
        assertEquals(GeminiTurnMetadata(finishReason = "STOP"), json.decodeFromString(GeminiTurnMetadata.serializer(), encoded))
    }

    @Test
    fun errorCategoriesAreSavedByNameNotByTheirTitle() {
        val error = ProviderError(
            category = ProviderErrorCategory.QUOTA_DAILY_429,
            httpStatus = 429,
            userMessage = "Try again tomorrow.",
            retryAfterSeconds = 60
        )
        val encoded = json.encodeToString(ProviderError.serializer(), error)

        assertTrue(encoded.contains("\"category\":\"QUOTA_DAILY_429\""))
        assertFalse(encoded.contains(ProviderErrorCategory.QUOTA_DAILY_429.title))
        assertEquals(error, json.decodeFromString(ProviderError.serializer(), encoded))
    }

    @Test
    fun aMinimalErrorDefaultsToTheClientLayer() {
        val decoded = json.decodeFromString(
            ProviderError.serializer(),
            """{"category":"NETWORK_TIMEOUT","userMessage":"No connection."}"""
        )

        assertEquals(ProviderErrorCategory.NETWORK_TIMEOUT, decoded.category)
        assertNull(decoded.httpStatus)
        assertEquals("", decoded.technicalDetail)
        assertNull(decoded.retryAfterSeconds)
        assertEquals("client", decoded.sourceLayer)
    }

    @Test
    fun emptyCapabilitiesAndReadinessUseTheirSafeDefaults() {
        val capabilities = json.decodeFromString(ProviderCapabilities.serializer(), "{}")
        assertTrue(capabilities.supportsText)
        assertFalse(capabilities.supportsToolUse)
        assertFalse(capabilities.supportsThinking)
        assertEquals(HydrogenDefaults.DEFAULT_CONTEXT_BUDGET_TOKENS, capabilities.maxContextTokens)
        assertEquals(HydrogenDefaults.DEFAULT_MAX_IMAGES_PER_REQUEST, capabilities.maxImagesPerRequest)

        val readiness = json.decodeFromString(ProviderReadiness.serializer(), "{}")
        assertFalse(readiness.configured)
        assertEquals(VerificationState.UNKNOWN, readiness.relayReachable)
        assertEquals(VerificationState.UNKNOWN, readiness.authenticated)
        assertEquals(VerificationState.UNAVAILABLE, readiness.workMode)
        assertNull(readiness.lastVerifiedAtEpochMs)
    }

    @Test
    fun anAttachmentWithoutOmissionFieldsIsSentNormally() {
        val decoded = json.decodeFromString(
            AttachmentManifestItem.serializer(),
            """{"id":"a1","displayName":"cat.jpg","mimeType":"image/jpeg","sizeBytes":2048,"localUri":"content://x/1"}"""
        )

        assertFalse(decoded.isFromToolResult)
        assertFalse(decoded.omittedFromRemote)
        assertNull(decoded.omissionReason)
    }
}
