package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogSearchTiersTest {
    @Test fun searchFieldAppearsOnlyAboveTheVisibleLimitOrWithARealQuery() {
        assertFalse(ModelCatalogSearch.shouldShowSearch(40, 40, ""))
        assertTrue(ModelCatalogSearch.shouldShowSearch(41, 40, ""))
        assertFalse(ModelCatalogSearch.shouldShowSearch(40, 40, "   "))
        assertFalse(ModelCatalogSearch.shouldShowSearch(0, 0, ""))
        assertTrue(ModelCatalogSearch.shouldShowSearch(0, 0, "x"))
    }

    @Test fun filterOrdersExactThenNamePrefixThenWordBoundaryThenInside() {
        val ids = listOf(
            "x/supergpt-4o",
            "vendor/gpt-4o-mini",
            "openai/gpt-3.5",
            "other/my-gpt-4o",
            "gpt-4o"
        )
        assertEquals(
            listOf("gpt-4o", "vendor/gpt-4o-mini", "other/my-gpt-4o", "x/supergpt-4o"),
            ModelCatalogSearch.filter(ids, "gpt-4o")
        )
    }

    @Test fun exactMatchCanBeOnTheNameAfterTheProviderPrefix() {
        assertEquals(
            listOf("openai/GPT-4o", "gpt-4o-mini"),
            ModelCatalogSearch.filter(listOf("gpt-4o-mini", "openai/GPT-4o"), "gpt4o")
        )
    }

    @Test fun onlyTheLastSlashStartsTheModelName() {
        assertEquals(
            listOf("a/b/llama", "a/llama/b"),
            ModelCatalogSearch.filter(listOf("a/llama/b", "a/b/llama"), "llama")
        )
    }

    @Test fun filterOnAnEmptyCatalogIsEmpty() {
        assertTrue(ModelCatalogSearch.filter(emptyList(), "gpt").isEmpty())
        assertTrue(ModelCatalogSearch.filter(emptyList(), "").isEmpty())
    }

    @Test fun matchesWithNoFieldsNeedsABlankQuery() {
        assertTrue(ModelCatalogSearch.matches(emptyList(), ""))
        assertTrue(ModelCatalogSearch.matches(emptyList(), " - "))
        assertFalse(ModelCatalogSearch.matches(emptyList(), "gpt"))
        assertFalse(ModelCatalogSearch.matches(listOf("---", "  "), "gpt"))
    }

    @Test fun matchesIsCaseInsensitiveAndFindsSubstrings() {
        assertTrue(ModelCatalogSearch.matches(listOf("GPT-4o"), "gpt4O"))
        assertTrue(ModelCatalogSearch.matches(listOf("---", "gpt"), "PT"))
        assertFalse(ModelCatalogSearch.matches(listOf("gpt-4o"), "gpt 5"))
    }
}
