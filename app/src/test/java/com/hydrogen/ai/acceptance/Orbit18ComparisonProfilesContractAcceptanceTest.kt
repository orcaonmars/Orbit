package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ReplyRequestProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit18ComparisonProfilesContractAcceptanceTest {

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

    private val listed = listOf("gemma", "llama3", "qwen2.5", "mistral", "phi3")

    private val baseProfile = ReplyRequestProfile(
        route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        endpointFingerprint = "fp-a",
        requestedModel = "gemma",
        providerLabel = "Custom provider",
        reasoningMode = ReasoningMode.AUTO
    )

    @Test
    fun comparisonRoundFillsEverySlotThenStops() {
        var chat = listOf(msg("q", MessageRole.USER), msg("a", MessageRole.ASSISTANT, model = "gemma"))
        val picks = mutableListOf<String>()
        repeat(CompareModelsPolicy.MAX_ANSWERS - 1) { round ->
            assertTrue("round $round", CompareModelsPolicy.canCompare(chat))
            val answered = CompareModelsPolicy.answeredModels(chat)
            val shown = CompareModelsPolicy.choices(listed, answered)
            val pick = CompareModelsPolicy.resolvePick(shown.first(), "", shown, answered)
            assertNotNull(pick)
            picks += pick!!
            chat = chat + msg("c$round", MessageRole.ASSISTANT, model = pick, comparison = true)
        }
        assertEquals(listOf("llama3", "qwen2.5", "mistral"), picks)
        assertFalse(CompareModelsPolicy.canCompare(chat))
        val answered = CompareModelsPolicy.answeredModels(chat)
        assertEquals(setOf("gemma", "llama3", "qwen2.5", "mistral"), answered)
        assertEquals(listOf("phi3"), CompareModelsPolicy.choices(listed, answered))
        assertNull(CompareModelsPolicy.resolvePick("", "gemma", emptyList(), answered))
    }

    @Test
    fun newQuestionResetsAnsweredModelsAndOffersEarlierModelsAgain() {
        val chat = listOf(
            msg("q1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT, model = "gemma"),
            msg("c1", MessageRole.ASSISTANT, model = "llama3", comparison = true),
            msg("c2", MessageRole.ASSISTANT, model = "qwen2.5", comparison = true),
            msg("q2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT, model = "llama3")
        )
        assertEquals(4, CompareModelsPolicy.questionIndex(chat))
        assertTrue(CompareModelsPolicy.canCompare(chat))
        val answered = CompareModelsPolicy.answeredModels(chat)
        assertEquals(setOf("llama3"), answered)
        assertEquals(listOf("gemma", "qwen2.5", "mistral", "phi3"), CompareModelsPolicy.choices(listed, answered))
        assertEquals(listOf("q1", "a1", "q2"), CompareModelsPolicy.promptHistory(chat).map { it.id })
    }

    @Test
    fun promptHistoryKeepsAlternatingTurnsAcrossTwoComparedRounds() {
        val chat = listOf(
            msg("q1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT),
            msg("c1", MessageRole.ASSISTANT, model = "qwen2.5", comparison = true),
            msg("q2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT),
            msg("c2", MessageRole.ASSISTANT, model = "llama3", comparison = true)
        )
        val prompt = CompareModelsPolicy.promptHistory(chat)
        assertEquals(listOf("q1", "a1", "q2"), prompt.map { it.id })
        assertEquals(MessageRole.USER, prompt.last().role)
        prompt.zipWithNext().forEach { (first, second) -> assertTrue(first.role != second.role) }
        assertEquals(listOf("q1", "a1", "q2", "a2"), CompareModelsPolicy.context(chat).map { it.id })
        assertTrue(CompareModelsPolicy.context(chat).none { it.comparison })
    }

    @Test
    fun streamingComparisonBlocksAnotherUntilItCompletes() {
        val question = listOf(msg("q", MessageRole.USER))
        assertFalse(CompareModelsPolicy.canCompare(question))
        assertTrue(CompareModelsPolicy.answeredModels(question).isEmpty())
        assertEquals(listOf("q"), CompareModelsPolicy.promptHistory(question).map { it.id })

        val answered = question + msg("a", MessageRole.ASSISTANT, model = "gemma")
        val streaming = answered + msg("c", MessageRole.ASSISTANT, model = "llama3",
            status = MessageStatus.STREAMING, comparison = true)
        assertFalse(CompareModelsPolicy.canCompare(streaming))
        assertEquals(setOf("gemma", "llama3"), CompareModelsPolicy.answeredModels(streaming))
        assertEquals(
            listOf("qwen2.5", "mistral", "phi3"),
            CompareModelsPolicy.choices(listed, CompareModelsPolicy.answeredModels(streaming))
        )

        val completed = streaming.dropLast(1) + streaming.last().copy(status = MessageStatus.COMPLETED)
        assertTrue(CompareModelsPolicy.canCompare(completed))
    }

    @Test
    fun paddedAnsweredModelIdsHideEverySpellingFromChoices() {
        val chat = listOf(
            msg("q", MessageRole.USER),
            msg("a", MessageRole.ASSISTANT, model = " Llama3 "),
            msg("c", MessageRole.ASSISTANT, model = "Mistral:latest ", comparison = true)
        )
        val answered = CompareModelsPolicy.answeredModels(chat)
        assertEquals(setOf("Llama3", "Mistral:latest"), answered)
        assertEquals(
            listOf("phi3"),
            CompareModelsPolicy.choices(listOf("llama3:latest", "LLAMA3", "mistral", " phi3 ", "MISTRAL:LATEST"), answered)
        )
    }

    @Test
    fun clearingTypedNameReturnsToTheRadioSelection() {
        val answered = setOf("gemma")
        val shown = CompareModelsPolicy.choices(listOf("gemma", "llama3", "mistral"), answered)
        assertEquals("phi3", CompareModelsPolicy.resolvePick("mistral", "phi3", shown, answered))
        assertEquals("mistral", CompareModelsPolicy.resolvePick("mistral", "   ", shown, answered))
        assertEquals("mistral", CompareModelsPolicy.resolvePick(" mistral ", "\t", shown, answered))
        assertNull(CompareModelsPolicy.resolvePick("", " ", shown, answered))
    }

    @Test
    fun typedModelWinsOnceThenIsBlockedAfterItAnswers() {
        val listedHere = listOf("gemma", "mistral", "phi3")
        var chat = listOf(msg("q", MessageRole.USER), msg("a", MessageRole.ASSISTANT, model = "gemma"))
        val answered = CompareModelsPolicy.answeredModels(chat)
        val shown = CompareModelsPolicy.choices(listedHere, answered)
        assertEquals(listOf("mistral", "phi3"), shown)
        val pick = CompareModelsPolicy.resolvePick("mistral", "Phi3", shown, answered)
        assertEquals("Phi3", pick)

        chat = chat + msg("c", MessageRole.ASSISTANT, model = pick!!, comparison = true)
        val answeredAfter = CompareModelsPolicy.answeredModels(chat)
        val shownAfter = CompareModelsPolicy.choices(listedHere, answeredAfter)
        assertEquals(listOf("mistral"), shownAfter)
        assertNull(CompareModelsPolicy.resolvePick("mistral", "phi3:latest", shownAfter, answeredAfter))
        assertNull(CompareModelsPolicy.resolvePick("phi3", "", shownAfter, answeredAfter))
        assertEquals("mistral", CompareModelsPolicy.resolvePick("mistral", "", shownAfter, answeredAfter))
    }

    @Test
    fun switchingServersRequiresReselectingTheListedSpelling() {
        val answered = setOf("gemma")
        val serverA = CompareModelsPolicy.choices(listOf("llama3", "mistral"), answered)
        assertEquals("llama3", CompareModelsPolicy.resolvePick("llama3", "", serverA, answered))

        val serverB = CompareModelsPolicy.choices(listOf("qwen2.5", "LLAMA3:latest", "nomic-embed-text"), answered)
        assertEquals(listOf("qwen2.5", "LLAMA3:latest"), serverB)
        assertNull(CompareModelsPolicy.resolvePick("llama3", "", serverB, answered))
        assertNull(CompareModelsPolicy.resolvePick("nomic-embed-text", "", serverB, answered))
        assertEquals("LLAMA3:latest", CompareModelsPolicy.resolvePick(" LLAMA3:latest ", "", serverB, answered))
    }

    @Test
    fun modelLabelsAppearWhenTheFirstComparisonArrives() {
        var chat = listOf(msg("q1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, 1))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, -1))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, 5))

        chat = chat + msg("c1", MessageRole.ASSISTANT, model = "llama3", comparison = true)
        assertTrue(CompareModelsPolicy.showsModelLabel(chat, 1))
        assertTrue(CompareModelsPolicy.showsModelLabel(chat, 2))

        chat = chat + msg("q2", MessageRole.USER) + msg("a2", MessageRole.ASSISTANT)
        assertTrue(CompareModelsPolicy.showsModelLabel(chat, 1))
        assertTrue(CompareModelsPolicy.showsModelLabel(chat, 2))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, 3))
        assertFalse(CompareModelsPolicy.showsModelLabel(chat, 4))
    }

    @Test
    fun comparedModelsAndRequestOptionsAreSeparateRetryTargets() {
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, baseProfile.openAiProtocol)
        assertNull(baseProfile.completionBudget)
        val compared = listOf("gemma", "llama3", "qwen2.5").map { baseProfile.copy(requestedModel = it) }
        compared.forEachIndexed { i, a ->
            compared.forEachIndexed { j, b -> assertEquals("$i vs $j", i == j, a.sameRequestTarget(b)) }
        }
        assertTrue(baseProfile.sameRequestTarget(baseProfile.copy(providerLabel = "Offline")))
        assertFalse(baseProfile.sameRequestTarget(baseProfile.copy(openAiProtocol = OpenAiProtocol.RESPONSES)))
        assertFalse(baseProfile.sameRequestTarget(baseProfile.copy(completionBudget = 8000)))
        assertFalse(baseProfile.sameRequestTarget(baseProfile.copy(reasoningMode = ReasoningMode.HIGH)))
        assertFalse(baseProfile.sameRequestTarget(baseProfile.copy(endpointFingerprint = "fp-b")))
        assertFalse(baseProfile.sameRequestTarget(baseProfile.copy(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)))
    }

    @Test
    fun requestNoteFollowsOptionChangesWithBudgetTakingPriority() {
        assertNull(baseProfile.requestNote())
        val high = baseProfile.copy(reasoningMode = ReasoningMode.HIGH)
        assertEquals("Asked for high effort", high.requestNote())
        val budgeted = high.copy(completionBudget = 32000)
        assertEquals("Asked for a reply limit of 32000 tokens", budgeted.requestNote())
        val budgetOnly = budgeted.copy(reasoningMode = ReasoningMode.AUTO)
        assertEquals("Asked for a reply limit of 32000 tokens", budgetOnly.requestNote())
        assertNull(budgetOnly.copy(completionBudget = null).requestNote())
        assertEquals("Asked for extra high effort",
            baseProfile.copy(reasoningMode = ReasoningMode.EXTRA_HIGH).requestNote())
        assertNull(baseProfile.copy(openAiProtocol = OpenAiProtocol.RESPONSES).requestNote())
    }

    @Test
    fun capturedPreferenceKeepsRequestOptionsWhenSwitchingModel() {
        val config = RelayConfig(
            baseUrl = "https://compare.example", modelId = " llama3 ",
            reasoningMode = ReasoningMode.HIGH, webSearchEnabled = true,
            openAiProtocol = OpenAiProtocol.RESPONSES
        )
        val preference = ChatConnectionPreference.capture(config)!!
        assertEquals(ProviderRoute.GEMINI_HYDROGEN_RELAY, preference.route)
        assertEquals("llama3", preference.modelId)
        assertEquals(ReasoningMode.HIGH, preference.reasoningMode)
        assertEquals(OpenAiProtocol.RESPONSES, preference.openAiProtocol)
        assertFalse(preference.webSearchEnabled)

        val global = RelayConfig(baseUrl = "https://other.example", modelId = "gemma")
        val applied = preference.applyTo(global)!!
        assertEquals("llama3", applied.modelId)
        assertEquals(ReasoningMode.HIGH, applied.reasoningMode)
        assertEquals(OpenAiProtocol.RESPONSES, applied.openAiProtocol)
        assertFalse(applied.webSearchEnabled)

        val switched = preference.copy(modelId = "mistral").applyTo(global)!!
        assertEquals("mistral", switched.modelId)
        assertEquals(ReasoningMode.HIGH, switched.reasoningMode)
        assertEquals(OpenAiProtocol.RESPONSES, switched.openAiProtocol)
    }
}
