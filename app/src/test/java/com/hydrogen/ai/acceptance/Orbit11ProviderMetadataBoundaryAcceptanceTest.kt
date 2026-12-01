package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.GoogleModelCatalog
import com.hydrogen.ai.model.ModelCatalogSearch
import com.hydrogen.ai.model.ProviderCatalog
import com.hydrogen.ai.model.ProviderPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit11ProviderMetadataBoundaryAcceptanceTest {

    private fun googleBody(vararg ids: String): String =
        ids.joinToString(prefix = "{\"models\": [", postfix = "]}", separator = ",") {
            "{\"name\": \"models/$it\", \"supportedGenerationMethods\": [\"generateContent\"]}"
        }

    private fun fullwidth(text: String): String =
        text.map { if (it in '!'..'~') (it.code + 0xFEE0).toChar() else it }.joinToString("")

    // ModelCatalogSearch

    @Test
    fun filterMembershipAgreesWithSingleFieldMatches() {
        val ids = listOf(
            "openai/gpt-4o",
            "Qwen/Qwen2.5-7B-Instruct",
            "lab/\u0392\u03AE\u03C4\u03B1-Max",
            "---",
            "",
            "vendor/\u6A21\u578B-v2",
            "a/b",
        )
        val queries = listOf("gpt", "4o", "qwen 7b", "\u03B2\u03AE\u03C4\u03B1", "\u6A21\u578B v2", "max", "x", "b", "a b")
        for (q in queries) {
            val result = ModelCatalogSearch.filter(ids, q)
            assertTrue(ids.containsAll(result))
            assertEquals(result.distinct(), result)
            for (id in ids) {
                assertEquals("query=$q id=$id", ModelCatalogSearch.matches(listOf(id), q), id in result)
            }
        }
    }

    @Test
    fun greekCaseFoldingRanksExactModelAheadOfLongerVariant() {
        val longer = "lab/\u0392\u03AE\u03C4\u03B1-Max"   // Βήτα-Max
        val exact = "lab/\u0392\u0389\u03A4\u0391"        // ΒΉΤΑ
        val other = "lab/\u0393\u03AC\u03BC\u03BC\u03B1"  // Γάμμα
        val ids = listOf(longer, exact, other)
        assertEquals(listOf(exact, longer), ModelCatalogSearch.filter(ids, "\u03B2\u03AE\u03C4\u03B1"))
        assertEquals(listOf(exact, longer), ModelCatalogSearch.filter(ids, "\u0392\u0389\u03A4\u0391"))
    }

    @Test
    fun unicodeSpaceCharactersSplitTermsButZeroWidthSpaceDoesNot() {
        val ids = listOf("openai/gpt-4o", "openai/gpt-4o-mini", "meta/llama-3")
        val baseline = ModelCatalogSearch.filter(ids, "gpt 4o")
        assertEquals(listOf("openai/gpt-4o", "openai/gpt-4o-mini"), baseline)
        for (space in listOf("\u00A0", "\u3000", "\u2003", "\t", "\n")) {
            assertEquals(baseline, ModelCatalogSearch.filter(ids, "gpt${space}4o"))
            assertTrue(ModelCatalogSearch.matches(listOf("openai/gpt-4o"), "gpt${space}4o"))
        }
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(ids, "gpt\u200B4o"))
        assertFalse(ModelCatalogSearch.matches(listOf("openai/gpt-4o"), "gpt\u200B4o"))
    }

    @Test
    fun emptyAndSeparatorOnlyFieldsNeverSatisfyANonBlankQuery() {
        assertTrue(ModelCatalogSearch.matches(emptyList(), ""))
        assertTrue(ModelCatalogSearch.matches(emptyList(), " -_ "))
        assertFalse(ModelCatalogSearch.matches(emptyList(), "a"))
        assertFalse(ModelCatalogSearch.matches(listOf("", " ", "-_./:"), "a"))
        assertTrue(ModelCatalogSearch.matches(listOf("", "Alpha"), "alpha"))

        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(emptyList(), "anything"))
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(emptyList(), ""))
        assertEquals(emptyList<String>(), ModelCatalogSearch.filter(listOf("", "---"), "a"))
        assertEquals(listOf("", "---"), ModelCatalogSearch.filter(listOf("", "---"), " "))
    }

    @Test
    fun thousandIdCatalogRanksExactThenNamePrefixThenRestInInputOrder() {
        val numbers = (0 until 1000).toList()
        val ids = numbers.map { "vendor/model-$it" }
        val expected = (
            listOf(7) +
                numbers.filter { it != 7 && "$it".startsWith("7") } +
                numbers.filter { '7' in "$it" && !"$it".startsWith("7") }
            ).map { "vendor/model-$it" }

        val result = ModelCatalogSearch.filter(ids, "model-7")
        assertEquals(271, result.size)
        assertEquals(expected, result)
    }

    // GoogleModelCatalog

    @Test
    fun datedBuildSuffixNeedsExactlyThreeFourOrEightDigits() {
        val body = googleBody(
            "gemini-z-12",
            "gemini-z-123",
            "gemini-z-1234",
            "gemini-z-12345",
            "gemini-z-1234567",
            "gemini-z-12345678",
            "gemini-z-123456789",
        )
        assertEquals(
            listOf(
                "gemini-z-123456789",
                "gemini-z-1234567",
                "gemini-z-12345",
                "gemini-z-12",
                "gemini-z-12345678",
                "gemini-z-1234",
                "gemini-z-123",
            ),
            GoogleModelCatalog.parse(body)
        )
    }

    @Test
    fun nonGeminiUnicodeIdsKeepExactTextAndSortByDescendingCodeUnits() {
        val llama = "\uD83E\uDD99-llama"
        val cjk = "\u6A21\u578B-chat"
        val umlaut = "\u00FCnicode-chat"
        val body = googleBody("zeta-chat", umlaut, "gemini-2.5-flash", cjk, llama)
        assertEquals(
            listOf("gemini-2.5-flash", llama, cjk, umlaut, "zeta-chat"),
            GoogleModelCatalog.parse(body)
        )
    }

    @Test
    fun structurallyEmptyModelListsGiveEmptyResult() {
        assertTrue(GoogleModelCatalog.parse("""{"models": []}""").isEmpty())
        assertTrue(GoogleModelCatalog.parse("""{"models": null}""").isEmpty())
        assertTrue(GoogleModelCatalog.parse("[]").isEmpty())
        assertTrue(GoogleModelCatalog.parse("   ").isEmpty())
        val noUsableEntries = """
            {"models": [
              {},
              {"name": ""},
              {"name": "models/", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-x", "supportedGenerationMethods": []},
              {"name": "models/gemini-y"}
            ]}
        """.trimIndent()
        assertTrue(GoogleModelCatalog.parse(noUsableEntries).isEmpty())
    }

    // ProviderCatalog

    @Test
    fun fullwidthAndUnicodeSpacedProviderQueriesFoldToAsciiForms() {
        assertEquals(listOf(ProviderPreset.OPENROUTER), ProviderCatalog.search(fullwidth("OPENROUTER")))
        assertEquals(ProviderCatalog.search("lm-studio"), ProviderCatalog.search(fullwidth("lm-studio")))
        assertEquals(listOf(ProviderPreset.LM_STUDIO), ProviderCatalog.search(fullwidth("lm-studio")))
        assertEquals(listOf(ProviderPreset.GOOGLE_GEMINI), ProviderCatalog.search(fullwidth("google:gemini")))
        assertEquals(listOf(ProviderPreset.GOOGLE_GEMINI), ProviderCatalog.search("google\u00A0gemini"))
        assertEquals(listOf(ProviderPreset.GOOGLE_GEMINI), ProviderCatalog.search("google\u3000gemini"))
    }

    @Test
    fun termQueriesCommuteWithFilteringTheSuppliedPresetList() {
        val all = ProviderPreset.entries
        val subsets = listOf(
            all.reversed(),
            all.filterIndexed { i, _ -> i % 2 == 0 },
            all.filterIndexed { i, _ -> i % 2 == 1 },
            listOf(all.last(), all.first()),
        )
        val queries = listOf(
            "anthropic", "google gemini", "custom providers", "pc",
            "on your pc", "another-service", "SECRET", "lm studio",
        )
        for (q in queries) {
            val full = ProviderCatalog.search(q)
            for (subset in subsets) {
                assertEquals("query=$q", subset.filter { it in full }, ProviderCatalog.search(q, subset))
            }
        }
    }

    @Test
    fun emptyPresetListYieldsNoMatchesOrSectionsForAnyQuery() {
        val queries = listOf(
            "", "   ", " -_ ", "openrouter", "google gemini",
            "https://user:pw@api.anthropic.com:443/v1?key=SECRET",
            "localhost:1234", "127.0.0.1",
        )
        for (q in queries) {
            assertEquals("query=$q", emptyList<ProviderPreset>(), ProviderCatalog.search(q, emptyList()))
            assertTrue("query=$q", ProviderCatalog.grouped(q, emptyList()).isEmpty())
        }
    }

    @Test
    fun longRepeatedTermsAndSeparatorRunsBehaveLikeTheirShortForms() {
        assertEquals(listOf(ProviderPreset.OPENROUTER), ProviderCatalog.search("openrouter ".repeat(1000)))
        assertEquals(listOf(ProviderPreset.OPENROUTER), ProviderCatalog.search("OpenRouter\t".repeat(1000)))
        assertEquals(ProviderPreset.entries, ProviderCatalog.search("-_.:".repeat(2500)))
        assertEquals(
            ProviderPreset.entries.size,
            ProviderCatalog.grouped("-_.:".repeat(2500)).values.sumOf { it.size }
        )
    }
}
