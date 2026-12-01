package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogSearchTest {
    @Test fun searchFoldsEnAndEmDashesOnBothSides() {
        for (separator in listOf('\u2013', '\u2014')) {
            val query = "claude${separator}3${separator}5"
            assertTrue(ModelCatalogSearch.matches(listOf("Claude 3.5 Sonnet"), query))
            assertTrue(ModelCatalogSearch.matches(listOf("Claude${separator}3${separator}5"), "claude 3.5"))

            val ids = listOf("anthropic/claude-3-5-sonnet", "anthropic/claude-3-5")
            assertEquals(listOf(ids[1], ids[0]), ModelCatalogSearch.filter(ids, query))

            val unicodeIds = listOf(ids[0], "anthropic/claude${separator}3${separator}5")
            assertEquals(
                listOf(unicodeIds[1], unicodeIds[0]),
                ModelCatalogSearch.filter(unicodeIds, "claude 3.5"),
            )
        }
    }

    @Test fun activeQueryRemainsClearableAfterCatalogShrinks() {
        assertEquals(true, ModelCatalogSearch.shouldShowSearch(100, 40, ""))
        assertEquals(true, ModelCatalogSearch.shouldShowSearch(3, 40, "nemotron"))
        assertEquals(true, ModelCatalogSearch.shouldShowSearch(0, 40, "nemotron"))
        assertEquals(false, ModelCatalogSearch.shouldShowSearch(3, 40, ""))
    }

    @Test fun searchMatchesEveryTermWithoutChangingProviderOrder() {
        val ids = listOf("qwen/qwen-3:free", "google/gemini-4", "qwen/qwen-3", "qwen/qwen-2:free")
        assertEquals(listOf(ids[0], ids[3]), ModelCatalogSearch.filter(ids, "  QWEN  free "))
        assertEquals(ids, ModelCatalogSearch.filter(ids, " "))
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(ids, "missing"))
    }

    @Test fun searchNormalizesSeparatorsAndCompactForms() {
        val ids = listOf(
            "anthropic/claude-sonnet-4-5",
            "openai/gpt-4o",
            "meta-llama/llama-3.1-8b-instruct",
        )
        assertEquals(listOf("anthropic/claude-sonnet-4-5"), ModelCatalogSearch.filter(ids, "claude sonnet 4.5"))
        assertEquals(listOf("openai/gpt-4o"), ModelCatalogSearch.filter(ids, "gpt4o"))
        assertEquals(listOf("meta-llama/llama-3.1-8b-instruct"), ModelCatalogSearch.filter(ids, "llama3"))
    }

    @Test fun separatorOnlyQueryReturnsCatalogUnchanged() {
        val ids = listOf("openai/gpt-4o", "anthropic/claude-sonnet-4-5", "openai/gpt-4o")
        assertEquals(ids, ModelCatalogSearch.filter(ids, " -_./: \t\n "))
    }

    @Test fun exactMatchRanksAheadOfLongerVariants() {
        val ids = listOf(
            "openai/gpt-4o-mini-search-preview",
            "openai/gpt-4o-2024-11-20",
            "openai/gpt-4o",
            "custom/my-gpt-4o-wrapper",
            "custom/x-mygpt-4o",
        )
        assertEquals(
            listOf(
                "openai/gpt-4o",
                "openai/gpt-4o-mini-search-preview",
                "openai/gpt-4o-2024-11-20",
                "custom/my-gpt-4o-wrapper",
                "custom/x-mygpt-4o",
            ),
            ModelCatalogSearch.filter(ids, "gpt-4o"),
        )
    }

    @Test fun multiTermQueriesAndTiesPreserveCatalogOrderAndDuplicates() {
        val ids = listOf(
            "meta-llama/llama-3.3-70b-instruct",
            "meta-llama/llama-3.1-8b-instruct",
            "meta-llama/llama-3.1-8b-instruct",
            "meta-llama/llama-3.1-70b-instruct",
        )
        assertEquals(
            listOf(
                "meta-llama/llama-3.1-8b-instruct",
                "meta-llama/llama-3.1-8b-instruct",
                "meta-llama/llama-3.1-70b-instruct",
            ),
            ModelCatalogSearch.filter(ids, "llama 3.1 instruct"),
        )
    }

    @Test fun multiFieldMatchesSupportsCompactFormsSeparatorsAndLocalLabel() {
        val fields = listOf(
            "Work",
            "meta-llama/llama-3.1-8b-instruct",
            "Llama 3.1 8B Instruct",
            "192.168.1.20:1234",
            "Local server",
        )
        assertTrue(ModelCatalogSearch.matches(fields, "work llama3"))
        assertTrue(ModelCatalogSearch.matches(fields, "llama 3 1 local"))
        assertTrue(ModelCatalogSearch.matches(fields, "local server"))
        assertTrue(ModelCatalogSearch.matches(fields, " -_./: "))
        assertFalse(ModelCatalogSearch.matches(fields, "work gpt4o"))
    }

    @Test fun multiFieldMatchesDoesNotJoinAdjacentFieldsForCompactMatching() {
        val fields = listOf("foo", "bar")
        assertTrue(ModelCatalogSearch.matches(fields, "foo bar"))
        assertFalse(ModelCatalogSearch.matches(fields, "foobar"))
    }
}
