package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.EmulatorHostRule
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ReplyRequestProfile
import com.hydrogen.ai.model.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparisonProfilesRegressionTest {
    @get:org.junit.Rule val emulatorHost = EmulatorHostRule()
    private fun msg(
        id: String,
        role: MessageRole,
        model: String = "gemma",
        status: MessageStatus = MessageStatus.COMPLETED,
        comparison: Boolean = false
    ) = ChatMessage(
        id = id, correlationId = id, role = role, content = id, createdAtEpochMs = 0,
        modelId = model, status = status, comparison = comparison
    )

    private val toolMetadata =
        GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord(id = "t", name = "list_directory")))

    @Test
    fun earlierToolCallTurnDoesNotBlockComparingALaterQuestion() {
        val messages = listOf(
            msg("q1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT).copy(turnMetadata = toolMetadata),
            msg("q2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT).copy(turnMetadata = GeminiTurnMetadata(toolCalls = emptyList()))
        )
        assertTrue(CompareModelsPolicy.canCompare(messages))
        assertEquals(listOf("q1", "a1", "q2"), CompareModelsPolicy.promptHistory(messages).map { it.id })

        val toolComparison = msg("c2", MessageRole.ASSISTANT, model = "qwen", comparison = true)
            .copy(turnMetadata = toolMetadata)
        assertFalse(CompareModelsPolicy.canCompare(messages + toolComparison))
    }

    @Test
    fun systemNoticeAfterTheLatestQuestionBlocksComparing() {
        val answered = listOf(
            msg("q", MessageRole.USER),
            msg("a", MessageRole.ASSISTANT),
            msg("notice", MessageRole.SYSTEM)
        )
        assertFalse(CompareModelsPolicy.canCompare(answered))
        assertFalse(CompareModelsPolicy.canCompare(listOf(msg("q", MessageRole.USER), msg("notice", MessageRole.SYSTEM))))
        assertEquals(listOf("q"), CompareModelsPolicy.promptHistory(answered).map { it.id })
    }

    @Test
    fun historyWithoutAnAnsweredQuestionCannotCompareButStillOffersListedModels() {
        val noQuestion = listOf(msg("greeting", MessageRole.ASSISTANT))
        assertNull(CompareModelsPolicy.questionIndex(noQuestion))
        assertTrue(CompareModelsPolicy.promptHistory(noQuestion).isEmpty())
        assertTrue(CompareModelsPolicy.answeredModels(noQuestion).isEmpty())
        assertFalse(CompareModelsPolicy.canCompare(noQuestion))
        assertEquals(
            listOf("gemma", "llama3"),
            CompareModelsPolicy.choices(listOf("gemma", "llama3"), CompareModelsPolicy.answeredModels(noQuestion))
        )

        val pending = listOf(
            msg("q1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT),
            msg("c1", MessageRole.ASSISTANT, model = "qwen", comparison = true),
            msg("q2", MessageRole.USER)
        )
        assertEquals(3, CompareModelsPolicy.questionIndex(pending))
        assertFalse(CompareModelsPolicy.canCompare(pending))
        assertTrue(CompareModelsPolicy.answeredModels(pending).isEmpty())
        assertEquals(listOf("q1", "a1", "q2"), CompareModelsPolicy.promptHistory(pending).map { it.id })
    }

    @Test
    fun droppedDuplicateSpellingCannotBeAskedFromTheRadioSelection() {
        val choices = CompareModelsPolicy.choices(listOf("Qwen2.5-7B", "qwen2.5-7b:latest"), emptySet())
        assertEquals(listOf("Qwen2.5-7B"), choices)
        assertNull(CompareModelsPolicy.resolvePick("qwen2.5-7b:latest", "", choices, emptySet()))
        assertEquals("Qwen2.5-7B", CompareModelsPolicy.resolvePick(" Qwen2.5-7B ", "", choices, emptySet()))
        assertEquals(
            "qwen2.5-7b:latest",
            CompareModelsPolicy.resolvePick("Qwen2.5-7B", "qwen2.5-7b:latest", choices, emptySet())
        )
    }

    @Test
    fun providerLabelAloneDoesNotSplitTheRetryTarget() {
        val base = ReplyRequestProfile(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            endpointFingerprint = "synthetic-fingerprint",
            requestedModel = "llama3",
            providerLabel = "Custom provider",
            reasoningMode = ReasoningMode.AUTO
        )
        assertTrue(base.sameRequestTarget(base.copy(providerLabel = "Renamed service")))
        assertFalse(base.sameRequestTarget(base.copy(openAiProtocol = OpenAiProtocol.RESPONSES)))
        assertFalse(base.sameRequestTarget(base.copy(completionBudget = 32000)))
        assertFalse(base.sameRequestTarget(base.copy(route = ProviderRoute.LOCAL_OFFLINE)))
    }

    @Test
    fun offlineAnswersGetARetryProfileButAreNeverSavedAsAPreference() {
        val offline = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "gemma")
        assertNull(ChatConnectionPreference.capture(offline))
        val profile = ReplyRequestProfile.from(offline)
        assertEquals(ProviderRoute.LOCAL_OFFLINE, profile.route)
        assertEquals("gemma", profile.requestedModel)
        assertTrue(profile.sameRequestTarget(ReplyRequestProfile.from(offline)))
        assertFalse(profile.sameRequestTarget(ReplyRequestProfile.from(offline.copy(modelId = "qwen"))))
    }

    @Test
    fun aServerOnThisPcOrNetworkIsLabelledLikeTheSpendReceipt() {
        assertEquals("Local server", ReplyRequestProfile.from(RelayConfig(baseUrl = "http://10.0.2.2:1234", modelId = "gemma")).providerLabel)
        assertEquals("Local server", ReplyRequestProfile.from(RelayConfig(baseUrl = "http://192.168.1.20:1234", modelId = "gemma")).providerLabel)
        assertEquals("Custom provider", ReplyRequestProfile.from(RelayConfig(baseUrl = "https://a.example", modelId = "gemma")).providerLabel)
    }

    @Test
    fun paddedSavedModelRestoresToTheTrimmedRetryTarget() {
        val padded = RelayConfig(baseUrl = "https://a.example", modelId = " llama3 ")
        val saved = ChatConnectionPreference.capture(padded)
        assertNotNull(saved)
        assertEquals("llama3", saved!!.modelId)

        val restored = saved.applyTo(RelayConfig(baseUrl = "https://b.example", modelId = "other"))
        assertNotNull(restored)
        assertEquals("llama3", restored!!.modelId)

        val restoredProfile = ReplyRequestProfile.from(restored)
        val trimmedProfile = ReplyRequestProfile.from(RelayConfig(baseUrl = "https://a.example", modelId = "llama3"))
        assertTrue(restoredProfile.sameRequestTarget(trimmedProfile))
        assertFalse(restoredProfile.sameRequestTarget(ReplyRequestProfile.from(padded)))

        assertTrue(
            CompareModelsPolicy.choices(listOf(" LLAMA3:latest ", "llama3"), setOf(restored.modelId)).isEmpty()
        )
    }
}
