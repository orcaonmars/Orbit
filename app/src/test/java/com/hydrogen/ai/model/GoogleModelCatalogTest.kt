package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleModelCatalogTest {
    private fun chatModelsBody(ids: List<String>): String =
        ids.joinToString(prefix = """{"models": [""", postfix = "]}") { id ->
            """{"name": "models/$id", "supportedGenerationMethods": ["generateContent"]}"""
        }

    @Test
    fun unversionedAliasesReceiveNoPriorityAndExpMarkerRespectsWordBoundary() {
        val ids = listOf("gemini-exp-1206", "gemini-expert-chat", "gemini-2.5-flash")
        val expected = listOf("gemini-2.5-flash", "gemini-expert-chat", "gemini-exp-1206")

        assertEquals(expected, GoogleModelCatalog.parse(chatModelsBody(ids)))
        assertEquals(expected, GoogleModelCatalog.parse(chatModelsBody(ids.reversed())))
        // An unmarked alias stays above experimental names without becoming a preferred model.
        assertEquals(
            listOf("gemini-expert-chat", "gemini-3-pro-exp"),
            GoogleModelCatalog.parse(chatModelsBody(listOf("gemini-3-pro-exp", "gemini-expert-chat")))
        )
    }

    @Test
    fun aliasTierPrecedesVersionAndVersionedBuildsPrecedeUnversionedExperiments() {
        val expected = listOf(
            "gemini-2.0-flash",
            "gemini-3-pro-preview",
            "gemini-2.5-flash-001",
            "gemini-exp-1206"
        )

        assertEquals(expected, GoogleModelCatalog.parse(chatModelsBody(expected.reversed())))
        assertEquals(expected, GoogleModelCatalog.parse(chatModelsBody(expected + expected)))
    }

    @Test
    fun numericVersionTiesUseIdOrderIndependentOfResponseOrder() {
        val expected = listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-02.005-pro")

        assertEquals(expected, GoogleModelCatalog.parse(chatModelsBody(expected.reversed())))
        assertEquals(expected, GoogleModelCatalog.parse(chatModelsBody(expected)))
    }

    @Test
    fun ordersGeminiVersionComponentsNumerically() {
        val body = """
            {"models": [
              {"name": "models/gemini-9-pro", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-10-pro", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.9-pro", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.10-pro", "supportedGenerationMethods": ["generateContent"]}
            ]}
        """.trimIndent()

        assertEquals(
            listOf(
                "gemini-10-pro",
                "gemini-9-pro",
                "gemini-2.10-pro",
                "gemini-2.9-pro"
            ),
            GoogleModelCatalog.parse(body)
        )
    }

    @Test
    fun isolatesMalformedEntriesAndPreservesUnicodeIdentity() {
        val body = """
            {"models": [
              null,
              {"name": "models/bad-methods", "supportedGenerationMethods": {}},
              {"name": "models/wrong-case", "supportedGenerationMethods": ["GenerateContent"]},
              {"name": "models/gemini-2.5-flash", "supportedGenerationMethods":
                [null, {}, [], 1, true, "generateContent"]},
              {"name": "models/\u0067emini-2.5-flash", "supportedGenerationMethods":
                ["generateContent"]},
              {"name": "models/gemma-\u200Bchat", "supportedGenerationMethods":
                ["generateContent"]}
            ]}
        """.trimIndent()

        assertEquals(
            listOf("gemini-2.5-flash", "gemma-\u200Bchat"),
            GoogleModelCatalog.parse(body)
        )
    }


    @Test
    fun defaultGoogleModelIsGeminiHydrogen() {
        assertEquals("gemini-4-hydrogen", HydrogenDefaults.GOOGLE_AI_STUDIO_DEFAULT_MODEL)
        assertEquals(HydrogenDefaults.GOOGLE_AI_STUDIO_DEFAULT_MODEL, GoogleModelCatalog.suggestions.first())
        assertEquals("gemini-4-hydrogen", ProviderPreset.GOOGLE_GEMINI.defaultModelId)
    }

    @Test
    fun keepsChatModelsOnlyAndPutsHydrogenFirst() {
        val body = """
            {"models": [
              {"name": "models/gemini-2.5-flash", "supportedGenerationMethods": ["generateContent", "countTokens"]},
              {"name": "models/text-embedding-004", "supportedGenerationMethods": ["embedContent"]},
              {"name": "models/gemma-3-27b-it", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-4-hydrogen", "supportedGenerationMethods": ["generateContent"], "extra": 1},
              {"name": "models/gemini-2.5-flash-preview-tts", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-3-pro", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.5-flash", "supportedGenerationMethods": ["generateContent"]},
              {"supportedGenerationMethods": ["generateContent"]},
              "not-an-object"
            ], "nextPageToken": "x"}
        """.trimIndent()

        assertEquals(
            listOf("gemini-4-hydrogen", "gemini-3-pro", "gemini-2.5-flash", "gemma-3-27b-it"),
            GoogleModelCatalog.parse(body)
        )
    }

    @Test
    fun malformedOrEmptyBodiesGiveEmptyList() {
        assertTrue(GoogleModelCatalog.parse("").isEmpty())
        assertTrue(GoogleModelCatalog.parse("not json").isEmpty())
        assertTrue(GoogleModelCatalog.parse("""{"models": "nope"}""").isEmpty())
        assertTrue(GoogleModelCatalog.parse("""{"error": {"code": 403}}""").isEmpty())
    }

    @Test
    fun stableAliasesComeBeforeTheirPreviewsAndDatedBuilds() {
        val body = """
            {"models": [
              {"name": "models/gemini-2.0-flash-001", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.5-flash-preview-05-06", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.0-flash", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.5-pro-exp-03-25", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-4-hydrogen", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.5-flash", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.5-pro", "supportedGenerationMethods": ["generateContent"]}
            ]}
        """.trimIndent()

        val ids = GoogleModelCatalog.parse(body)
        assertEquals("gemini-4-hydrogen", ids.first())
        // Newest stable alias first, then the named previews, so the default one-tap pick is never an experiment.
        assertEquals(
            listOf(
                "gemini-4-hydrogen",
                "gemini-2.5-pro",
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-2.5-pro-exp-03-25",
                "gemini-2.5-flash-preview-05-06",
                "gemini-2.0-flash-001"
            ),
            ids
        )
    }

    @Test
    fun builtInSuggestionsKeepTheDefaultFirstAndAreDistinct() {
        val ids = GoogleModelCatalog.suggestions
        assertEquals(HydrogenDefaults.PRIMARY_MODEL_ID, ids.first())
        assertEquals(ids.distinct(), ids)
        assertTrue(ids.drop(1).all { it.startsWith("gemini") && "embedding" !in it })
    }

    @Test
    fun ignoresNonStringNamesAndNormalizesWhitespaceAroundPrefix() {
        val body = """
            {"models": [
              {"name": null, "supportedGenerationMethods": ["generateContent"]},
              {"name": 123, "supportedGenerationMethods": ["generateContent"]},
              {"name": true, "supportedGenerationMethods": ["generateContent"]},
              {"name": "   ", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/  ", "supportedGenerationMethods": ["generateContent"]},
              {"name": "  models/gemini-2.5-flash  ", "supportedGenerationMethods": ["generateContent"]},
              {"name": "models/gemini-2.5-flash", "supportedGenerationMethods": ["generateContent"]}
            ]}
        """.trimIndent()

        assertEquals(listOf("gemini-2.5-flash"), GoogleModelCatalog.parse(body))
    }
}
