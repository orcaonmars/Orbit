package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What long-chat trimming drops first, which connections get a larger budget, and what makes two requests alike. */
class ContextTrimmingAndRequestIdentityTest {

    private fun msg(id: String, role: MessageRole, chars: Int) = ChatMessage(
        id = id, correlationId = id, role = role, content = "x".repeat(chars), createdAtEpochMs = 1L
    )

    @Test
    fun trimmedHistoryNeverStartsWithAReply() {
        // u2 (100) + a1 (100) fit 250, u1 does not; a reply with no question before it is dropped as well.
        val history = listOf(
            msg("u1", MessageRole.USER, 100),
            msg("a1", MessageRole.ASSISTANT, 100),
            msg("u2", MessageRole.USER, 100)
        )
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 250).map { it.id })
    }

    @Test
    fun chatInstructionsAndSystemMessagesUseUpTheBudgetFirst() {
        val history = listOf(msg("u1", MessageRole.USER, 100), msg("u2", MessageRole.USER, 100))
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 300))
        // 150 reserved for the prompt + 100 + 100 = 350 > 300.
        assertEquals(listOf("u2"),
            ContextWindowTrimmer.trim(history, "p".repeat(150), emptySet(), budgetChars = 300).map { it.id })

        val withSystem = listOf(msg("s", MessageRole.SYSTEM, 150)) + history
        assertEquals(listOf("s", "u2"),
            ContextWindowTrimmer.trim(withSystem, "", emptySet(), budgetChars = 300).map { it.id })
    }

    @Test
    fun interleavedSystemMessagesStayInPlaceAndDoNotCountAsDroppedTurns() {
        // Reserved 20; u2 (100) fits, a1 (500) does not, so u1 and a1 go and both system messages stay where they were.
        val history = listOf(
            msg("u1", MessageRole.USER, 500),
            msg("s1", MessageRole.SYSTEM, 10),
            msg("a1", MessageRole.ASSISTANT, 500),
            msg("s2", MessageRole.SYSTEM, 10),
            msg("u2", MessageRole.USER, 100)
        )
        assertEquals(listOf("s1", "s2", "u2"),
            ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 400).map { it.id })
    }

    @Test
    fun aMissingOrNegativeBudgetFallsBackToTheDefaultInsteadOfDroppingEverything() {
        val history = listOf(msg("u1", MessageRole.USER, 10), msg("a1", MessageRole.ASSISTANT, 10), msg("u2", MessageRole.USER, 10))
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 0))
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = -5))
    }

    @Test
    fun budgetFollowsTheRealHostNotTheRouteAlone() {
        fun budget(route: ProviderRoute, url: String) = ContextWindowTrimmer.budgetFor(RelayConfig(route = route, baseUrl = url))
        val relay = ProviderRoute.GEMINI_HYDROGEN_RELAY
        val anthropic = ProviderRoute.ANTHROPIC_MESSAGES

        // Anthropic's own hosts get the large budget; another service speaking the same format does not.
        assertEquals(ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS, budget(anthropic, "https://eu.anthropic.com/v1"))
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, budget(anthropic, "https://openrouter.ai/api"))
        // Anthropic's host reached through the OpenAI-compatible route is hosted, not large.
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, budget(relay, "https://api.anthropic.com/v1"))

        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, budget(relay, "https://API.OpenAI.com/v1"))
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, budget(relay, "https://openai.com"))
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, budget(relay, "https://api.groq.com/openai/v1"))
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, budget(relay, "https://api.mistral.ai/v1"))
        // A look-alike host that only contains a hosted domain is treated as unknown.
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, budget(relay, "https://api.openai.com.evil.example/v1"))
        // The offline route never uses a typed address.
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, budget(ProviderRoute.LOCAL_OFFLINE, "https://api.openai.com"))
    }

    private val base = ReplyRequestProfile(
        route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        endpointFingerprint = "f",
        requestedModel = "m",
        providerLabel = "Example",
        reasoningMode = ReasoningMode.AUTO
    )

    @Test
    fun aReplyLimitIsReportedBeforeTheEffortWhenBothWereAsked() {
        assertEquals("Asked for a reply limit of 1000 tokens",
            base.copy(reasoningMode = ReasoningMode.HIGH, completionBudget = 1000).requestNote())
    }

    @Test
    fun theDisplayLabelDoesNotChangeRequestIdentityButEveryRequestFieldDoes() {
        assertTrue(base.sameRequestTarget(base.copy(providerLabel = "Renamed")))
        listOf(
            base.copy(route = ProviderRoute.ANTHROPIC_MESSAGES),
            base.copy(endpointFingerprint = "g"),
            base.copy(requestedModel = "m2"),
            base.copy(reasoningMode = ReasoningMode.LOW),
            base.copy(completionBudget = 1000),
            base.copy(openAiProtocol = OpenAiProtocol.RESPONSES),
            base.copy(webSearchEnabled = true)
        ).forEach { other ->
            assertFalse(other.toString(), base.sameRequestTarget(other))
            assertFalse(other.toString(), other.sameRequestTarget(base))
        }
    }

    @Test
    fun profileFromConfigKeepsTheChosenProtocolAndModel() {
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://api.example.com/v1",
            modelId = "gpt-5")
        val chat = ReplyRequestProfile.from(config)
        val responses = ReplyRequestProfile.from(config.copy(openAiProtocol = OpenAiProtocol.RESPONSES))
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, chat.openAiProtocol)
        assertEquals(OpenAiProtocol.RESPONSES, responses.openAiProtocol)
        assertEquals("gpt-5", responses.requestedModel)
        assertEquals(ProviderRoute.GEMINI_HYDROGEN_RELAY, responses.route)
        assertEquals(chat.endpointFingerprint, responses.endpointFingerprint)
        assertFalse(chat.sameRequestTarget(responses))
        // Sign-in details in the address are part of the endpoint, so they never collapse into another one.
        assertFalse(chat.endpointFingerprint ==
            ReplyRequestProfile.from(config.copy(baseUrl = "https://team@api.example.com/v1")).endpointFingerprint)
    }
}
