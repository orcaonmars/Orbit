package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.ReasoningPolicy
import com.hydrogen.ai.model.SettingsSearch
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release acceptance flows where the settings search over reasoning modes and chat instructions
 * feeds the selection that is stored and dispatched to provider policies.
 */
class Orbit26SettingsSearchWorkflowAcceptanceTest {

    private fun searchModes(query: String): List<ReasoningMode> =
        ReasoningMode.entries.filter { SettingsSearch.matches(query, it.label, it.description) }

    @Test
    fun fullwidthExtraQuerySelectsOnlyExtraHighAndResolvesOpenAiEffort() {
        val results = searchModes("\uFF25\uFF38\uFF34\uFF32\uFF21")
        assertEquals(listOf(ReasoningMode.EXTRA_HIGH), results)

        val restored = ReasoningMode.fromStored(results.single().name)
        assertEquals(ReasoningMode.EXTRA_HIGH, restored)
        assertTrue(restored.isExtended)
        assertEquals("xhigh", ReasoningPolicy.openAiEffort("https://api.openai.com/v1", "gpt-5.4", restored))
    }

    @Test
    fun lowQuerySurfacesUltraThroughSlowestSubstringInEnumOrder() {
        assertEquals(listOf(ReasoningMode.LOW, ReasoningMode.ULTRA), searchModes("\uFF2C\uFF2F\uFF37"))
        assertEquals(listOf(ReasoningMode.LOW), searchModes("low tasks"))
        assertEquals(listOf(ReasoningMode.ULTRA), searchModes("low effort"))
    }

    @Test
    fun highQueryListsHighBeforeExtraHighAndGoogleAcceptsOnlyNonExtended() {
        val results = searchModes("High")
        assertEquals(listOf(ReasoningMode.HIGH, ReasoningMode.EXTRA_HIGH), results)

        assertEquals("HIGH", ReasoningPolicy.googleLevel("gemini-4-hydrogen", results[0]))
        assertNull(ReasoningPolicy.googleLevel("gemini-4-hydrogen", results[1]))
    }

    @Test
    fun compactExtraHighQueryMatchesWholeLabelButReversedWordsDoNot() {
        assertEquals(listOf(ReasoningMode.EXTRA_HIGH), searchModes("extrahigh"))
        assertEquals(listOf(ReasoningMode.EXTRA_HIGH), searchModes("Extra-High"))
        assertEquals(emptyList<ReasoningMode>(), searchModes("highextra"))
    }

    @Test
    fun curlyAndStraightApostropheQueriesBothFindAutoWhichSendsNoEffort() {
        val curly = searchModes("model\u2019s")
        val straight = searchModes("model's")
        assertEquals(listOf(ReasoningMode.AUTO), curly)
        assertEquals(curly, straight)

        val selected = ReasoningMode.fromStored(curly.single().name)
        assertNull(ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-sonnet-5-5", selected))
        assertNull(ReasoningPolicy.openAiEffort("https://api.openai.com", "gpt-5", selected))
    }

    @Test
    fun fullwidthMaxSearchFindsUltraWhoseEffortDependsOnProvider() {
        val results = searchModes("\uFF2D\uFF21\uFF38")
        assertEquals(listOf(ReasoningMode.ULTRA), results)

        val ultra = results.single()
        assertEquals("max", ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-opus-4.6", ultra))
        assertNull(ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openai/gpt-5.4", ultra))
        assertEquals(64000, ReasoningPolicy.cleanApisBudget("https://cleanapis.com", ultra))
    }

    @Test
    fun unmatchedCrossModeQueryFallsBackToAutoThroughStoredSelection() {
        val results = searchModes("ultra fast")
        assertEquals(emptyList<ReasoningMode>(), results)

        val restored = ReasoningMode.fromStored(results.firstOrNull()?.name)
        assertEquals(ReasoningMode.AUTO, restored)
        assertNull(ReasoningPolicy.cleanApisBudget("https://cleanapis.com", restored))
    }

    @Test
    fun everyModeLabelQueryGivesStableResultsAndRoundTripsThroughStorage() {
        val expected = mapOf(
            ReasoningMode.AUTO to listOf(ReasoningMode.AUTO),
            ReasoningMode.LOW to listOf(ReasoningMode.LOW, ReasoningMode.ULTRA),
            ReasoningMode.MEDIUM to listOf(ReasoningMode.MEDIUM),
            ReasoningMode.HIGH to listOf(ReasoningMode.HIGH, ReasoningMode.EXTRA_HIGH),
            ReasoningMode.EXTRA_HIGH to listOf(ReasoningMode.EXTRA_HIGH),
            ReasoningMode.ULTRA to listOf(ReasoningMode.ULTRA)
        )
        for (mode in ReasoningMode.entries) {
            val first = searchModes(mode.label)
            assertEquals(expected.getValue(mode), first)
            assertEquals(first, searchModes(mode.label))
            assertEquals(mode, ReasoningMode.fromStored(mode.name))
        }
    }

    @Test
    fun decomposedAccentQueryFindsMediumAndCleanApisBudgetFollowsSelection() {
        val results = searchModes("Me\u0301dium")
        assertEquals(listOf(ReasoningMode.MEDIUM), results)
        assertEquals(results, searchModes("M\u00C9DIUM"))
        assertEquals(8192, ReasoningPolicy.cleanApisBudget("https://cleanapis.com", results.single()))
    }

    @Test
    fun chatInstructionsKeepOriginalUnicodeWhileSearchUsesFoldedForm() {
        val raw = "  R\u00E9ponds en fran\u00E7ais \u2014 \uFF21\uFF30\uFF29  "
        val user = ChatMessage(
            id = "user-1",
            correlationId = "user-1",
            role = MessageRole.USER,
            content = "Bonjour",
            createdAtEpochMs = 1_000L
        )

        val dispatch = SystemPromptPolicy.applyTo(listOf(user), raw, 2_000L)
        assertEquals(2, dispatch.size)
        val prompt = dispatch[0].content
        assertEquals("R\u00E9ponds en fran\u00E7ais \u2014 \uFF21\uFF30\uFF29", prompt)
        assertEquals(SystemPromptPolicy.normalize(raw), prompt)
        assertEquals(user, dispatch[1])

        assertTrue(SettingsSearch.matches("api reponds", prompt))
        assertTrue(SettingsSearch.matches("FRANCAIS", prompt))
        assertFalse(SettingsSearch.matches("anglais", prompt))
    }
}
