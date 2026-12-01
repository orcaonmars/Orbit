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

class Orbit11ProviderMetadataWorkflowAcceptanceTest {

    private fun modelsBody(vararg names: String): String =
        names.joinToString(prefix = """{"models": [""", postfix = "]}", separator = ",") { name ->
            """{"name": "models/$name", "supportedGenerationMethods": ["generateContent"]}"""
        }

    /** Presets whose host label has the same shape the existing catalog tests treat as a pasteable host. */
    private fun hostPresets(): List<ProviderPreset> =
        ProviderPreset.entries.filter { preset ->
            val label = preset.hostLabel.trim()
            val host = label.substringBefore(':')
            val port = if (':' in label) label.substringAfter(':') else null
            val validPort = port == null ||
                (port.isNotEmpty() && port.all { it.isDigit() } && port.toIntOrNull() in 1..65535)
            validPort && !host.any { it.isWhitespace() } &&
                (host.equals("localhost", ignoreCase = true) || '.' in host)
        }

    @Test
    fun googleCardDefaultModelLeadsSuggestionsParsedListAndPickerSearch() {
        val card = ProviderCatalog.search("google gemini").single()
        assertEquals(ProviderPreset.GOOGLE_GEMINI, card)
        val defaultId = card.defaultModelId
        assertEquals("gemini-4-hydrogen", defaultId)
        assertEquals(HydrogenDefaults.PRIMARY_MODEL_ID, defaultId)
        assertEquals(defaultId, GoogleModelCatalog.suggestions.first())
        assertEquals(listOf(defaultId), ModelCatalogSearch.filter(GoogleModelCatalog.suggestions, defaultId))

        val parsed = GoogleModelCatalog.parse(
            modelsBody("gemini-4-hydrogen-20261101", "gemini-2.5-pro", "gemini-4-hydrogen", "gemma-3-27b-it")
        )
        assertEquals(
            listOf("gemini-4-hydrogen", "gemini-2.5-pro", "gemini-4-hydrogen-20261101", "gemma-3-27b-it"),
            parsed
        )
        assertEquals(
            listOf("gemini-4-hydrogen", "gemini-4-hydrogen-20261101"),
            ModelCatalogSearch.filter(parsed, defaultId)
        )
    }

    @Test
    fun errorBodyAfterSuggestionsKeepsActiveQueryClearableWithNoResults() {
        val limit = 40
        val query = "pro"
        val suggestions = GoogleModelCatalog.suggestions
        assertFalse(ModelCatalogSearch.shouldShowSearch(suggestions.size, limit, ""))
        assertTrue(ModelCatalogSearch.shouldShowSearch(suggestions.size, limit, query))
        assertEquals(listOf("gemini-2.5-pro"), ModelCatalogSearch.filter(suggestions, query))

        val refreshed = GoogleModelCatalog.parse("""{"error": {"code": 429, "status": "RESOURCE_EXHAUSTED"}}""")
        assertTrue(refreshed.isEmpty())
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(refreshed, query))
        assertTrue(ModelCatalogSearch.shouldShowSearch(refreshed.size, limit, query))
        assertFalse(ModelCatalogSearch.shouldShowSearch(refreshed.size, limit, "  "))
    }

    @Test
    fun nonChatModelsDroppedByParseCannotBeFoundByPickerSearch() {
        val raw = listOf(
            "aqa",
            "gemini-embedding-exp",
            "gemini-2.0-flash-exp-image-generation",
            "gemini-2.5-flash-native-audio-dialog",
            "Gemini-2.0-Flash-LIVE-001",
            "gemini-2.5-flash-lite",
            "gemma-3-27b-it"
        )
        val parsed = GoogleModelCatalog.parse(modelsBody(*raw.toTypedArray()))
        assertEquals(listOf("gemini-2.5-flash-lite", "gemma-3-27b-it"), parsed)

        // The same queries do hit the unfiltered ids, so an empty picker result comes from parse.
        assertEquals(listOf("gemini-2.5-flash-native-audio-dialog"), ModelCatalogSearch.filter(raw, "native audio"))
        assertEquals(listOf("Gemini-2.0-Flash-LIVE-001"), ModelCatalogSearch.filter(raw, "live"))
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(parsed, "native audio"))
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(parsed, "live"))
        assertEquals(listOf("gemini-2.5-flash-lite"), ModelCatalogSearch.filter(parsed, "flash"))
    }

    @Test
    fun namespacedAndParsedCopiesOfSameModelTieAtTopInInputOrder() {
        val parsed = GoogleModelCatalog.parse(modelsBody("gemini-2.5-flash", "gemini-2.5-flash-lite"))
        assertEquals(listOf("gemini-2.5-flash-lite", "gemini-2.5-flash"), parsed)

        val picker = listOf("google/gemini-2.5-flash-lite", "google/gemini-2.5-flash") + parsed
        assertEquals(
            listOf(
                "google/gemini-2.5-flash",
                "gemini-2.5-flash",
                "google/gemini-2.5-flash-lite",
                "gemini-2.5-flash-lite"
            ),
            ModelCatalogSearch.filter(picker, "gemini 2.5 flash")
        )
    }

    @Test
    fun stableAliasStaysFirstAfterPickerSearchNarrowsToOneFamily() {
        val parsed = GoogleModelCatalog.parse(
            modelsBody(
                "gemini-3-pro-preview",
                "gemini-2.5-pro",
                "gemini-3-pro-001",
                "gemini-3-flash",
                "gemini-3-pro-exp",
                "gemini-3-pro"
            )
        )
        assertEquals(
            listOf(
                "gemini-3-pro",
                "gemini-3-flash",
                "gemini-2.5-pro",
                "gemini-3-pro-preview",
                "gemini-3-pro-exp",
                "gemini-3-pro-001"
            ),
            parsed
        )
        assertEquals(
            listOf("gemini-3-pro", "gemini-3-pro-preview", "gemini-3-pro-exp", "gemini-3-pro-001"),
            ModelCatalogSearch.filter(parsed, "gemini 3 pro")
        )
    }

    @Test
    fun pastedEndpointUrlLandsInThePresetsOwnSection() {
        val presets = hostPresets()
        assertTrue(presets.isNotEmpty())
        for (preset in presets) {
            val url = "https://${preset.hostLabel}/v1/models"
            val found = ProviderCatalog.search(url)
            val sections = ProviderCatalog.grouped(url)
            assertTrue(preset in found)
            assertTrue(preset in sections.getValue(preset.group))
            assertEquals(found.toSet(), sections.values.flatten().toSet())
            assertEquals(found.size, sections.values.sumOf { it.size })
        }
    }

    @Test
    fun groupedSectionsPartitionSearchResultsForTypedQueries() {
        val queries = listOf("", "groq", "another-service", "lm-studio", "cleanapi", "google gemini", "api-anthropic")
        for (query in queries) {
            val found = ProviderCatalog.search(query)
            val sections = ProviderCatalog.grouped(query)
            assertEquals(PresetGroup.entries.filter { it in sections.keys }, sections.keys.toList())
            for ((group, members) in sections) {
                assertTrue(members.isNotEmpty())
                assertEquals(found.filter { it.group == group }, members)
            }
            assertEquals(found.size, sections.values.sumOf { it.size })
        }
        assertEquals(
            mapOf(PresetGroup.OTHER to listOf(ProviderPreset.CUSTOM, ProviderPreset.CUSTOM_ANTHROPIC)),
            ProviderCatalog.grouped("another-service")
        )
    }

    @Test
    fun urlPathAndQueryTextNeverActAsProviderSearchTerms() {
        assertEquals(listOf(ProviderPreset.OPENROUTER), ProviderCatalog.search("openrouter"))
        val pasted = listOf(
            "https://zqxv.invalid/openrouter",
            "https://zqxv.invalid/v1?provider=openrouter#openrouter",
            "zqxv.invalid/openrouter"
        )
        for (url in pasted) {
            assertEquals(emptyList<ProviderPreset>(), ProviderCatalog.search(url))
            assertTrue(ProviderCatalog.grouped(url).isEmpty())
        }
    }
}
