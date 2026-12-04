package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.GoogleModelCatalog
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.ModelCatalogSearch
import com.hydrogen.ai.model.PresetGroup
import com.hydrogen.ai.model.ProviderCatalog
import com.hydrogen.ai.model.ProviderPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit11ProviderMetadataContractAcceptanceTest {

    private fun chatModelsBody(vararg names: String): String =
        names.joinToString(prefix = """{"models": [""", postfix = "]}", separator = ",") { name ->
            """{"name": "$name", "supportedGenerationMethods": ["generateContent"]}"""
        }

    @Test
    fun parsedGoogleListThenSearchPromotesExactModelOverCatalogOrder() {
        val body = chatModelsBody(
            "models/gemini-2.5-flash-001",
            "models/gemma-3-12b-it",
            "models/gemini-2.5-flash",
            "models/${HydrogenDefaults.PRIMARY_MODEL_ID}",
            "models/gemini-2.5-pro",
            "models/gemini-2.5-flash-lite"
        )
        val catalog = GoogleModelCatalog.parse(body)
        assertEquals(
            listOf(
                HydrogenDefaults.PRIMARY_MODEL_ID,
                "gemini-2.5-pro",
                "gemini-2.5-flash-lite",
                "gemini-2.5-flash",
                "gemini-2.5-flash-001",
                "gemma-3-12b-it"
            ),
            catalog
        )

        // Loose query: every match sits in the boundary tier, so parsed catalog order is kept.
        assertEquals(
            listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-2.5-flash-001"),
            ModelCatalogSearch.filter(catalog, "2.5 flash")
        )
        // Exact id: the exact model moves ahead of the longer variants that preceded it.
        assertEquals(
            listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-flash-001"),
            ModelCatalogSearch.filter(catalog, "gemini-2.5-flash")
        )
    }

    @Test
    fun searchControlVisibilityFollowsCatalogRefreshAndQueryEdits() {
        val limit = 5
        val fullCatalog = GoogleModelCatalog.parse(
            chatModelsBody(
                "models/gemini-2.5-pro",
                "models/gemini-2.5-flash",
                "models/gemini-2.5-flash-lite",
                "models/gemini-2.0-flash",
                "models/gemma-3-27b-it",
                "models/gemma-3-12b-it"
            )
        )
        assertEquals(6, fullCatalog.size)
        assertTrue(ModelCatalogSearch.shouldShowSearch(fullCatalog.size, limit, ""))

        val refreshed = GoogleModelCatalog.parse(chatModelsBody("models/gemini-2.5-flash", "models/gemma-3-27b-it"))
        assertEquals(2, refreshed.size)
        assertTrue(ModelCatalogSearch.shouldShowSearch(refreshed.size, limit, "flash"))
        assertFalse(ModelCatalogSearch.shouldShowSearch(refreshed.size, limit, "  \t"))
        assertEquals(refreshed, ModelCatalogSearch.filter(refreshed, "  \t"))

        assertFalse(ModelCatalogSearch.shouldShowSearch(limit, limit, ""))
        assertTrue(ModelCatalogSearch.shouldShowSearch(limit + 1, limit, ""))
    }

    @Test
    fun googleParseIsIndependentOfResponseOrderPrefixAndDuplicates() {
        val forward = chatModelsBody(
            "gemini-2.5-flash",
            "models/gemini-2.5-pro",
            "models/gemma-3-12b-it",
            "models/${HydrogenDefaults.PRIMARY_MODEL_ID}",
            "models/gemini-2.5-flash-preview-05-20"
        )
        val shuffled = chatModelsBody(
            "models/gemini-2.5-flash-preview-05-20",
            HydrogenDefaults.PRIMARY_MODEL_ID,
            "  models/gemini-2.5-pro ",
            "models/gemma-3-12b-it",
            "models/gemini-2.5-flash",
            "models/gemini-2.5-pro",
            "gemma-3-12b-it"
        )
        val expected = listOf(
            HydrogenDefaults.PRIMARY_MODEL_ID,
            "gemini-2.5-pro",
            "gemini-2.5-flash",
            "gemini-2.5-flash-preview-05-20",
            "gemma-3-12b-it"
        )
        assertEquals(expected, GoogleModelCatalog.parse(forward))
        assertEquals(expected, GoogleModelCatalog.parse(shuffled))
        assertEquals(GoogleModelCatalog.parse(forward), GoogleModelCatalog.parse(forward))
    }

    @Test
    fun familyRankOutranksPreviewFlagAndUnversionedAliasesGetNoPriority() {
        val body = chatModelsBody(
            "models/gemma-3-27b-it-001",
            "models/gemini-3-pro-preview",
            "models/learnlm-2.0-flash",
            "models/gemini-exp-1206",
            "models/gemma-3-27b-it",
            "models/gemini-expert-chat",
            "models/gemini-2.5-flash"
        )
        val ids = GoogleModelCatalog.parse(body)
        assertEquals(
            listOf(
                "gemini-2.5-flash",
                "gemini-expert-chat",
                "gemini-3-pro-preview",
                "gemini-exp-1206",
                "learnlm-2.0-flash",
                "gemma-3-27b-it",
                "gemma-3-27b-it-001"
            ),
            ids
        )
        // Numeric ordering follows the alias tier: "expert" is not "exp", but has no priority.
        assertEquals("gemini-2.5-flash", ids.first())
        assertEquals(7, ids.size)
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun modelCardMatchingTracksQueryRefinementAndBackspace() {
        val fields = listOf("Google Gemini", "", "  --  ", "gemini-2.5-flash", "Gemini 2.5 Flash")
        assertTrue(ModelCatalogSearch.matches(fields, ""))
        assertTrue(ModelCatalogSearch.matches(fields, "gem"))
        assertTrue(ModelCatalogSearch.matches(fields, "gem flash"))
        assertTrue(ModelCatalogSearch.matches(fields, "gem flash 25"))
        assertFalse(ModelCatalogSearch.matches(fields, "gem flash pro"))
        assertTrue(ModelCatalogSearch.matches(fields, "gem flash"))
        assertFalse(ModelCatalogSearch.matches(listOf("", " -_ "), "gem"))
        assertTrue(ModelCatalogSearch.matches(listOf("", " -_ "), " "))
    }

    private val deepseekCatalog = listOf(
        "x/mydeepseekr1",
        "nousresearch/hermes-deepseek-r1",
        "acme/deepseek-r1:free",
        "deepseek/deepseek-r1-distill-qwen-32b",
        "deepseek/deepseek-r1",
        "openai/gpt-4o"
    )

    @Test
    fun rankingSpansAllFourTiersFromReversedCatalogOrder() {
        assertEquals(
            listOf(
                "deepseek/deepseek-r1",
                "acme/deepseek-r1:free",
                "deepseek/deepseek-r1-distill-qwen-32b",
                "nousresearch/hermes-deepseek-r1",
                "x/mydeepseekr1"
            ),
            ModelCatalogSearch.filter(deepseekCatalog, "deepseek r1")
        )
    }

    @Test
    fun reapplyingSameQueryToRankedResultIsFixedPointAndLeavesInputUntouched() {
        val snapshot = deepseekCatalog.toList()
        val once = ModelCatalogSearch.filter(deepseekCatalog, "deepseek r1")
        val twice = ModelCatalogSearch.filter(once, "deepseek r1")
        assertEquals(once, twice)
        assertEquals(snapshot, deepseekCatalog)
        assertEquals(once.toSet(), deepseekCatalog.filter { it != "openai/gpt-4o" }.toSet())
    }

    @Test
    fun pastedUrlWithCredentialsResolvesToSameCardAsBareHost() {
        val bare = ProviderCatalog.search("api.anthropic.com")
        assertEquals(listOf(ProviderPreset.ANTHROPIC), bare)

        val pasted = "https://user:SECRET@api.anthropic.com/v1/messages?beta=true#frag"
        assertEquals(bare, ProviderCatalog.search(pasted))
        assertEquals(bare, ProviderCatalog.search("HTTPS://USER:SECRET@API.ANTHROPIC.COM/V1"))
        assertEquals(
            mapOf(PresetGroup.HOSTED to listOf(ProviderPreset.ANTHROPIC)),
            ProviderCatalog.grouped(pasted)
        )
        assertEquals(emptyList<ProviderPreset>(), ProviderCatalog.search("SECRET"))
    }

    @Test
    fun suppliedPresetOrderIsKeptButSectionsFollowGroupOrder() {
        val supplied = listOf(ProviderPreset.HYDROGEN_RELAY, ProviderPreset.ANTHROPIC)
        assertEquals(supplied, ProviderCatalog.search("", supplied))

        val grouped = ProviderCatalog.grouped("", supplied)
        assertEquals(listOf(PresetGroup.HOSTED, PresetGroup.PC), grouped.keys.toList())
        assertEquals(listOf(ProviderPreset.ANTHROPIC), grouped[PresetGroup.HOSTED])
        assertEquals(listOf(ProviderPreset.HYDROGEN_RELAY), grouped[PresetGroup.PC])

        val reversedCustom = listOf(ProviderPreset.CUSTOM_ANTHROPIC, ProviderPreset.CUSTOM)
        assertEquals(reversedCustom, ProviderCatalog.search("another-service", reversedCustom))
    }

    @Test
    fun providerQueryNarrowsMonotonicallyThenResetsOnClear() {
        val step1 = ProviderCatalog.search("lm")
        assertTrue(ProviderPreset.LM_STUDIO in step1)

        val step2 = ProviderCatalog.search("lm studio")
        assertEquals(listOf(ProviderPreset.LM_STUDIO), step2)
        assertTrue(step2.all { it in step1 })
        assertEquals(step2, ProviderCatalog.search("\n lm studio \t"))

        val step3 = ProviderCatalog.search("lm studio groq")
        assertEquals(emptyList<ProviderPreset>(), step3)
        assertTrue(ProviderCatalog.grouped("lm studio groq").isEmpty())

        assertEquals(ProviderPreset.entries, ProviderCatalog.search(""))
    }
}
