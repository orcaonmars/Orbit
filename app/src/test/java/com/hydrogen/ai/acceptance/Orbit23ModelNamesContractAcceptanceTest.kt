package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ModelDisplayName
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Contract tests for model display labels and suffix handling in [ModelDisplayName].
 * Synthetic ids only. Focus: which trailing markers (dates, revisions, ":latest", quantization,
 * precision and runtime tags) are dropped, the order they are dropped in, and how the
 * top bar (of), header (friendly) and chip (short) labels stay consistent.
 */
class Orbit23ModelNamesContractAcceptanceTest {

    @Test
    fun dateStampIsDroppedAfterHyphenOrUnderscoreAndBeforeLaterTags() {
        // Underscore-separated id with a compact date at the end.
        assertEquals("Claude 3.5 Sonnet", ModelDisplayName.friendly("claude_3_5_sonnet_20241022"))
        assertEquals("3.5 Sonnet", ModelDisplayName.short("claude_3_5_sonnet_20241022"))
        // Dashed date followed by an Ollama tag: the date goes, the quantization tag is noise.
        assertEquals("mistral-large-2024-11-18:q4_k_m", ModelDisplayName.of("mistral-large-2024-11-18:q4_k_m"))
        assertEquals("Mistral Large", ModelDisplayName.friendly("mistral-large-2024-11-18:q4_k_m"))
        assertEquals("Mistral Large", ModelDisplayName.short("mistral-large-2024-11-18:q4_k_m"))
        // Date in the middle, followed by a version tag that is kept.
        assertEquals("Claude 3 Opus V1", ModelDisplayName.friendly("claude-3-opus-20240229-v1"))
        assertEquals("Claude 3 Opus V1", ModelDisplayName.short("claude-3-opus-20240229-v1"))
    }

    @Test
    fun openAiSnapshotsWithDateStampShowTheirBareName() {
        assertEquals("o1-2024-12-17", ModelDisplayName.of("o1-2024-12-17"))
        assertEquals("o1", ModelDisplayName.friendly("o1-2024-12-17"))
        assertEquals("o1", ModelDisplayName.short("o1-2024-12-17"))
        assertEquals("o3 Mini", ModelDisplayName.friendly("o3-mini-2025-01-31"))
        assertEquals("o3 Mini", ModelDisplayName.short("o3-mini-2025-01-31"))
        assertEquals("GPT-4.1 Nano", ModelDisplayName.friendly("gpt-4.1-nano-2025-04-14"))
        assertEquals("GPT-4.1 Nano", ModelDisplayName.short("gpt-4.1-nano-2025-04-14"))
    }

    @Test
    fun latestTagIsRemovedBeforeDateAndRevisionSuffixes() {
        assertEquals("claude-3-5-haiku-20241022", ModelDisplayName.of("claude-3-5-haiku-20241022:latest"))
        assertEquals("Claude 3.5 Haiku", ModelDisplayName.friendly("claude-3-5-haiku-20241022:latest"))
        assertEquals("3.5 Haiku", ModelDisplayName.short("claude-3-5-haiku-20241022:latest"))
        assertEquals("text-embedding-004", ModelDisplayName.of("text-embedding-004:latest"))
        assertEquals("Text Embedding", ModelDisplayName.friendly("text-embedding-004:latest"))
        assertEquals("Text Embedding", ModelDisplayName.short("text-embedding-004:latest"))
    }

    @Test
    fun ofStripsOnlyTheFinalLatestTagWhileFriendlyTreatsLatestAsNoise() {
        assertEquals("llama3:latest-q4", ModelDisplayName.of("llama3:latest-q4"))
        assertEquals("Llama3", ModelDisplayName.friendly("llama3:latest-q4"))
        assertEquals("Llama3", ModelDisplayName.short("llama3:latest-q4"))
        assertEquals("llama3.2:latest", ModelDisplayName.of("llama3.2:latest:latest"))
        assertEquals("Llama3.2", ModelDisplayName.friendly("llama3.2:latest:latest"))
    }

    @Test
    fun precisionAndRuntimeSuffixesAreDroppedFromLabels() {
        val mlx = "mlx-community/Llama-3.2-3B-Instruct-4bit"
        assertEquals("Llama-3.2-3B-Instruct-4bit", ModelDisplayName.of(mlx))
        assertEquals("Llama 3.2 3B", ModelDisplayName.friendly(mlx))
        assertEquals("Llama 3.2 3B", ModelDisplayName.short(mlx))
        assertEquals("Gemma 2 9B", ModelDisplayName.friendly("gemma-2-9b-it-bf16"))
        assertEquals("Gemma 2 9B", ModelDisplayName.short("gemma-2-9b-it-bf16"))
        assertEquals("Llama 2 13B", ModelDisplayName.friendly("TheBloke/Llama-2-13B-chat-GPTQ"))
        assertEquals("DeepSeek Coder 6.7B", ModelDisplayName.friendly("deepseek-coder-6.7b-instruct-fp8"))
        assertEquals("Coder 6.7B", ModelDisplayName.short("deepseek-coder-6.7b-instruct-fp8"))
    }

    @Test
    fun separateGgufAndImatrixQuantTokensAreDroppedAndPublisherWordLeavesTheChip() {
        val phi = "bartowski/Phi-3-Mini-4K-Instruct-GGUF"
        assertEquals("Phi 3 Mini 4K", ModelDisplayName.friendly(phi))
        // A bare "3" after the family would not name the model, so the chip keeps the family.
        assertEquals("Phi 3 Mini 4K", ModelDisplayName.short(phi))
        val meta = "Meta-Llama-3-8B-Instruct-IQ4_XS"
        assertEquals("Meta Llama 3 8B", ModelDisplayName.friendly(meta))
        assertEquals("Llama 3 8B", ModelDisplayName.short(meta))
    }

    @Test
    fun ollamaQuantizedTagsKeepSizeAndContextLength() {
        val phi = "phi3:14b-medium-128k-instruct-q5_K_M"
        assertEquals(phi, ModelDisplayName.of(phi))
        assertEquals("Phi3 14B Medium 128K", ModelDisplayName.friendly(phi))
        assertEquals("Phi3 14B Medium 128K", ModelDisplayName.short(phi))
        assertEquals("Gemma2 27B", ModelDisplayName.friendly("gemma2:27b-instruct-q8_0"))
        assertEquals("Llama3.1 70B", ModelDisplayName.friendly("llama3.1:70b-instruct-iq2_xxs"))
    }

    @Test
    fun idsMadeOnlyOfNoiseFallBackToTheUncleanedSegment() {
        assertEquals("instruct-q4_K_M", ModelDisplayName.friendly("hf/instruct-q4_K_M"))
        assertEquals("instruct-q4_K_M", ModelDisplayName.short("hf/instruct-q4_K_M"))
        assertEquals("gguf", ModelDisplayName.of("models/gguf:latest"))
        assertEquals("gguf", ModelDisplayName.friendly("models/gguf:latest"))
        // The fallback keeps the date stamp, because the raw segment is returned untouched.
        assertEquals("chat-20241022", ModelDisplayName.friendly("chat-20241022"))
        assertEquals("chat-20241022", ModelDisplayName.short("chat-20241022"))
    }

    @Test
    fun onlyGoogleShapedRevisionsAndTwentyFirstCenturyDatesAreStripped() {
        // Date first, then the revision it exposed.
        val chained = "gemini-2.0-flash-001-2025-01-01"
        assertEquals(chained, ModelDisplayName.of(chained))
        assertEquals("Gemini 2.0 Flash", ModelDisplayName.friendly(chained))
        assertEquals("2.0 Flash", ModelDisplayName.short(chained))
        // "-010" is not a "-00N" revision, and "1206" has no dashes, so both stay.
        assertEquals("Gemini 1.5 Pro 010", ModelDisplayName.friendly("gemini-1.5-pro-010"))
        assertEquals("1.5 Pro 010", ModelDisplayName.short("gemini-1.5-pro-010"))
        assertEquals("Gemini Exp 1206", ModelDisplayName.friendly("gemini-exp-1206"))
        assertEquals("Exp 1206", ModelDisplayName.short("gemini-exp-1206"))
        // Only 20xx dates count as date stamps.
        assertEquals("Model 19991231", ModelDisplayName.friendly("model-19991231"))
    }

    @Test
    fun switchingModelsUpdatesAllThreeLabelSurfacesConsistently() {
        data class Labels(val topBar: String, val header: String, val chip: String)

        fun select(id: String) = Labels(ModelDisplayName.of(id), ModelDisplayName.friendly(id), ModelDisplayName.short(id))

        val session = listOf(
            "ollama/gemma2:27b-instruct-q8_0",
            "openai/o1-2024-12-17",
            "vertex/text-embedding-004",
            "anthropic/claude-3-opus-20240229",
            "  ",
            "ollama/gemma2:27b-instruct-q8_0"
        ).map(::select)

        val placeholder = ModelDisplayName.PLACEHOLDER
        assertEquals(
            listOf(
                Labels("gemma2:27b-instruct-q8_0", "Gemma2 27B", "Gemma2 27B"),
                Labels("o1-2024-12-17", "o1", "o1"),
                Labels("text-embedding-004", "Text Embedding", "Text Embedding"),
                Labels("claude-3-opus-20240229", "Claude 3 Opus", "Claude 3 Opus"),
                Labels(placeholder, placeholder, placeholder),
                Labels("gemma2:27b-instruct-q8_0", "Gemma2 27B", "Gemma2 27B")
            ),
            session
        )
        // Returning to the first model after a blank selection restores identical labels.
        assertEquals(session.first(), session.last())
    }

    @Test
    fun friendlyLabelsAreStableWhenFedBackIn() {
        val ids = listOf(
            "claude-3-5-haiku-20241022:latest",
            "Meta-Llama-3-8B-Instruct-IQ4_XS",
            "gpt-4.1-nano-2025-04-14",
            "phi3:14b-medium-128k-instruct-q5_K_M",
            "o1-2024-12-17"
        )
        for (id in ids) {
            val label = ModelDisplayName.friendly(id)
            assertEquals(label, ModelDisplayName.friendly(label))
            // A chip built from a stored label matches the chip built from the original id.
            assertEquals(ModelDisplayName.short(id), ModelDisplayName.short(label))
        }
    }
}
