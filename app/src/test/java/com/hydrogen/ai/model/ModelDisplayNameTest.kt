package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDisplayNameTest {
    @Test
    fun dates_after_colon_or_space_are_dropped_from_labels() {
        for (separator in listOf(":", " ")) {
            val id = "gpt-4o-mini${separator}2024-07-18"
            assertEquals("GPT-4o Mini", ModelDisplayName.friendly(id))
            assertEquals("GPT-4o Mini", ModelDisplayName.short(id))
        }
    }

    @Test
    fun plain_acronyms_keep_their_capitals() {
        assertEquals("Orbit QA Model", ModelDisplayName.friendly("orbit-qa-model"))
        assertEquals("My AI LLM", ModelDisplayName.friendly("my-ai-llm"))
    }

    @Test
    fun drops_publisher_and_folder_prefixes() {
        assertEquals("gemma-4-26b-a4b-it", ModelDisplayName.of("local-private/gemma-4-26b-a4b-it"))
        assertEquals("gemini-2.5-flash", ModelDisplayName.of("models/gemini-2.5-flash"))
        assertEquals("gemini-4-hydrogen", ModelDisplayName.of("gemini-4-hydrogen"))
    }

    @Test
    fun windows_backslash_paths_drop_the_folder_like_slashes() {
        assertEquals("gemma-3-4b-it", ModelDisplayName.of("C:\\models\\gemma-3-4b-it"))
        assertEquals("gemma-3-4b-it", ModelDisplayName.of("C:\\models\\gemma-3-4b-it\\"))
        assertEquals("Gemma 3 4B", ModelDisplayName.friendly("C:\\models\\gemma-3-4b-it"))
        assertEquals(ModelDisplayName.short("gemma-3-4b-it"), ModelDisplayName.short("C:\\models\\gemma-3-4b-it"))
        assertEquals("Qwen2.5 7B", ModelDisplayName.friendly("D:/llm\\qwen2.5:7b-instruct-q4_K_M"))
    }

    @Test
    fun drops_ollama_latest_tag_but_keeps_other_tags() {
        assertEquals("llama3.2", ModelDisplayName.of("llama3.2:latest"))
        assertEquals("qwen2.5:7b", ModelDisplayName.of("qwen2.5:7b"))
    }

    @Test
    fun blank_and_odd_input_never_throw() {
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of(""))
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of("   "))
        assertEquals("org", ModelDisplayName.of("org/"))
        assertEquals(":latest", ModelDisplayName.of(":latest"))
    }

    @Test
    fun friendly_names_read_like_product_names() {
        assertEquals("Gemma 4 26B A4B", ModelDisplayName.friendly("local-private/gemma-4-26b-a4b-it"))
        assertEquals("Gemini 2.5 Flash", ModelDisplayName.friendly("models/gemini-2.5-flash"))
        assertEquals("Qwen2.5 7B", ModelDisplayName.friendly("qwen2.5:7b-instruct-q4_K_M"))
        assertEquals("Llama3.2", ModelDisplayName.friendly("llama3.2:latest"))
        assertEquals("Claude 3.5 Sonnet", ModelDisplayName.friendly("claude-3-5-sonnet-20241022"))
        assertEquals("Claude Sonnet 4.5", ModelDisplayName.friendly("claude-sonnet-4-5"))
        assertEquals("GPT-4o Mini", ModelDisplayName.friendly("gpt-4o-mini-2024-07-18"))
        assertEquals("GPT-OSS 20B", ModelDisplayName.friendly("openai/gpt-oss-20b"))
        assertEquals("DeepSeek R1", ModelDisplayName.friendly("deepseek-r1"))
        assertEquals("o3 Mini", ModelDisplayName.friendly("o3-mini"))
        assertEquals("Mistral 7B V0.2", ModelDisplayName.friendly("TheBloke/mistral-7b-instruct-v0.2-GGUF"))
        assertEquals("Gemini 2.5 Pro", ModelDisplayName.friendly("gemini-2.5-pro-preview-05-06"))
        assertEquals("Gemma 3n E2B", ModelDisplayName.friendly("google/gemma-3n-e2b-it"))
        assertEquals("Llama 3.1 8B", ModelDisplayName.friendly("Meta-Llama-3.1-8B-Instruct-Q8_0.gguf".removeSuffix(".gguf").removePrefix("Meta-")))
        assertEquals("Gemini 4 Hydrogen", ModelDisplayName.friendly("gemini-4-hydrogen"))
    }

    @Test
    fun friendly_never_loses_the_name_entirely() {
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.friendly("  "))
        assertEquals("instruct", ModelDisplayName.friendly("instruct"))
        assertEquals("GPT", ModelDisplayName.friendly("gpt"))
        val long = ModelDisplayName.friendly("x".repeat(500))
        assertEquals(ModelDisplayName.MAX_CHARS, long.length)
        assertTrue(long.endsWith("…"))
        val longWords = ModelDisplayName.friendly(List(20) { "word" }.joinToString("-"))
        assertTrue(longWords.length <= ModelDisplayName.MAX_CHARS)
    }

    @Test
    fun very_long_names_are_capped() {
        val shown = ModelDisplayName.of("x".repeat(500))
        assertEquals(ModelDisplayName.MAX_CHARS, shown.length)
        assertTrue(shown.endsWith("…"))
    }

    @Test
    fun short_names_drop_the_family_when_the_rest_still_names_the_model() {
        assertEquals("2.5 Flash", ModelDisplayName.short("models/gemini-2.5-flash"))
        assertEquals("2.5 Pro", ModelDisplayName.short("gemini-2.5-pro-preview-05-06"))
        assertEquals("3.5 Sonnet", ModelDisplayName.short("claude-3-5-sonnet-20241022"))
        assertEquals("Sonnet 4.5", ModelDisplayName.short("claude-sonnet-4-5"))
        assertEquals("Opus 5.5", ModelDisplayName.short("claude-opus-5-5"))
    }

    @Test
    fun short_names_keep_the_family_when_it_is_the_only_name_or_carries_the_model() {
        // A leftover size or version alone would not say which model it is.
        assertEquals("Gemma 4 26B A4B", ModelDisplayName.short("local-private/gemma-4-26b-a4b-it"))
        assertEquals("Llama 3.1 8B", ModelDisplayName.short("Meta-Llama-3.1-8B-Instruct-Q8_0"))
        assertEquals("Qwen2.5 7B", ModelDisplayName.short("qwen2.5:7b-instruct-q4_K_M"))
        assertEquals("Mistral 7B V0.2", ModelDisplayName.short("TheBloke/mistral-7b-instruct-v0.2-GGUF"))
        assertEquals("Gemma 3n E2B", ModelDisplayName.short("google/gemma-3n-e2b-it"))
        // The first word is part of the name itself.
        assertEquals("GPT-4o Mini", ModelDisplayName.short("gpt-4o-mini-2024-07-18"))
        assertEquals("GPT-OSS 20B", ModelDisplayName.short("openai/gpt-oss-20b"))
        assertEquals("o3 Mini", ModelDisplayName.short("o3-mini"))
        assertEquals("DeepSeek R1", ModelDisplayName.short("deepseek-r1"))
        assertEquals("Gemini 4 Hydrogen", ModelDisplayName.short("gemini-4-hydrogen"))
    }

    @Test
    fun short_names_are_stable_and_never_blank() {
        // The same model reached through a service prefix reads identically, so the chip does not flicker.
        assertEquals(ModelDisplayName.short("gemini-2.5-flash"), ModelDisplayName.short("models/gemini-2.5-flash"))
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.short("  "))
        assertEquals("instruct", ModelDisplayName.short("instruct"))
        assertEquals("Llama3.2", ModelDisplayName.short("llama3.2:latest"))
        assertEquals(
            ModelDisplayName.MAX_CHARS,
            ModelDisplayName.short(List(20) { "word" }.joinToString("-")).length
        )
    }

    @Test
    fun chatgpt_ids_keep_the_openai_hyphen() {
        assertEquals("chatgpt-4o-latest", ModelDisplayName.of("chatgpt-4o-latest"))
        assertEquals("ChatGPT-4o", ModelDisplayName.friendly("chatgpt-4o-latest"))
        assertEquals("ChatGPT-4o", ModelDisplayName.short("chatgpt-4o-latest"))
    }

    @Test
    fun mixture_of_experts_sizes_read_as_sizes() {
        assertEquals("mixtral-8x7b-instruct", ModelDisplayName.of("mixtral-8x7b-instruct"))
        assertEquals("Mixtral 8x7B", ModelDisplayName.friendly("mixtral-8x7b-instruct"))
        assertEquals("Mixtral 8x7B", ModelDisplayName.short("mixtral-8x7b-instruct"))
        assertEquals("Mixtral 8x22B", ModelDisplayName.friendly("mixtral-8x22b-instruct"))
        assertEquals("Mixtral 8x22B", ModelDisplayName.short("mixtral-8x22b-instruct"))
    }

    @Test
    fun trailing_google_revision_is_noise_only_as_the_last_token() {
        assertEquals("gemini-1.5-pro-002", ModelDisplayName.of("gemini-1.5-pro-002"))
        assertEquals("Gemini 1.5 Pro", ModelDisplayName.friendly("gemini-1.5-pro-002"))
        assertEquals("1.5 Pro", ModelDisplayName.short("gemini-1.5-pro-002"))
        assertEquals("gemini-2.0-flash-001", ModelDisplayName.of("models/gemini-2.0-flash-001"))
        assertEquals("Gemini 2.0 Flash", ModelDisplayName.friendly("models/gemini-2.0-flash-001"))
        assertEquals("2.0 Flash", ModelDisplayName.short("models/gemini-2.0-flash-001"))
        // A revision-looking token that is not last, and a size, both stay.
        assertEquals("Llama 3.1 405B", ModelDisplayName.friendly("llama-3.1-405b"))
        assertEquals("Model 001 Pro", ModelDisplayName.friendly("model-001-pro"))
    }

    @Test
    fun long_ids_are_cleaned_before_capping() {
        val longSegment = "gemini-2.5-pro-instruct-gguf-q4_k_m-2025-01-01-preview"
        assertTrue(longSegment.length > ModelDisplayName.MAX_CHARS)
        assertTrue(ModelDisplayName.of("hf.co/org/$longSegment").endsWith("…"))
        assertEquals("Gemini 2.5 Pro", ModelDisplayName.friendly("hf.co/org/$longSegment"))
        assertEquals("2.5 Pro", ModelDisplayName.short("hf.co/org/$longSegment"))
        val fineTune = "ft-gpt-4o-mini-2024-07-18-personal-org-custom-suffix-abc"
        assertTrue(fineTune.length > ModelDisplayName.MAX_CHARS)
        assertEquals("Ft GPT 4o Mini Personal Org Custom Suffix Abc", ModelDisplayName.friendly(fineTune))
        assertTrue(ModelDisplayName.friendly(fineTune).length <= ModelDisplayName.MAX_CHARS)
    }

    @Test
    fun latest_tag_is_dropped_in_any_case() {
        assertEquals("llama3.2", ModelDisplayName.of("llama3.2:LATEST"))
        assertEquals("llama3.2", ModelDisplayName.of("llama3.2:Latest"))
        assertEquals("Llama3.2", ModelDisplayName.friendly("llama3.2:LATEST"))
        assertEquals("Llama3.2", ModelDisplayName.short("llama3.2:LATEST"))
        assertEquals(":LATEST", ModelDisplayName.of(":LATEST"))
    }

    @Test
    fun cap_never_ends_on_a_lone_high_surrogate() {
        val id = "a".repeat(ModelDisplayName.MAX_CHARS - 2) + "🚀" + "z"
        val shown = ModelDisplayName.of(id)
        assertTrue(shown.endsWith("a…"))
        assertTrue(shown.none { Character.isSurrogate(it) })
        assertTrue(ModelDisplayName.friendly(id).none { Character.isSurrogate(it) })
        assertTrue(ModelDisplayName.short(id).none { Character.isSurrogate(it) })
    }

    @Test
    fun model_file_extension_is_dropped_from_friendly_names() {
        assertEquals("Llama 3.1 8B", ModelDisplayName.friendly("Llama-3.1-8B-Instruct-Q8_0.gguf"))
        assertEquals("Llama 3.1 8B", ModelDisplayName.short("Llama-3.1-8B-Instruct-Q8_0.gguf"))
        assertEquals("Gemma 3 4B", ModelDisplayName.friendly("local-private/gemma-3-4b-it-Q4_K_M.GGUF"))
        // The untruncated label still shows the file name as-is.
        assertEquals("Llama-3.1-8B-Instruct-Q8_0.gguf", ModelDisplayName.of("Llama-3.1-8B-Instruct-Q8_0.gguf"))
    }

    @Test
    fun known_ids_are_unchanged() {
        assertEquals("claude-3-5-sonnet-20241022", ModelDisplayName.of("claude-3-5-sonnet-20241022"))
        assertEquals("Claude 3.5 Sonnet", ModelDisplayName.friendly("claude-3-5-sonnet-20241022"))
        assertEquals("3.5 Sonnet", ModelDisplayName.short("claude-3-5-sonnet-20241022"))
        assertEquals("gpt-4o-mini", ModelDisplayName.of("gpt-4o-mini"))
        assertEquals("GPT-4o Mini", ModelDisplayName.friendly("gpt-4o-mini"))
        assertEquals("GPT-4o Mini", ModelDisplayName.short("gpt-4o-mini"))
        assertEquals("qwen2.5:7b-instruct-q4_K_M", ModelDisplayName.of("qwen2.5:7b-instruct-q4_K_M"))
        assertEquals("Qwen2.5 7B", ModelDisplayName.friendly("qwen2.5:7b-instruct-q4_K_M"))
        assertEquals("Qwen2.5 7B", ModelDisplayName.short("qwen2.5:7b-instruct-q4_K_M"))
        assertEquals("llama-3.1-405b", ModelDisplayName.of("llama-3.1-405b"))
        assertEquals("Llama 3.1 405B", ModelDisplayName.friendly("llama-3.1-405b"))
        assertEquals("Llama 3.1 405B", ModelDisplayName.short("llama-3.1-405b"))
        assertEquals("gemma-4-26b-a4b-it", ModelDisplayName.of("gemma-4-26b-a4b-it"))
        assertEquals("Gemma 4 26B A4B", ModelDisplayName.friendly("gemma-4-26b-a4b-it"))
        assertEquals("Gemma 4 26B A4B", ModelDisplayName.short("gemma-4-26b-a4b-it"))
        assertEquals("o3-mini", ModelDisplayName.of("o3-mini"))
        assertEquals("o3 Mini", ModelDisplayName.friendly("o3-mini"))
        assertEquals("o3 Mini", ModelDisplayName.short("o3-mini"))
    }

    @Test
    fun answers_side_by_side_get_product_names_that_still_differ() {
        val hosted = listOf("claude-sonnet-5-5", "gpt-5.5")
        assertEquals("Claude Sonnet 5.5", ModelDisplayName.friendlyAmong("claude-sonnet-5-5", hosted))
        assertEquals("GPT-5.5", ModelDisplayName.friendlyAmong("gpt-5.5", hosted))
        val local = listOf("qwen2.5:7b-instruct-q4_K_M", "qwen2.5:7b-instruct-q8_0")
        assertEquals("qwen2.5:7b-instruct-q4_K_M", ModelDisplayName.friendlyAmong(local[0], local))
        assertEquals("qwen2.5:7b-instruct-q8_0", ModelDisplayName.friendlyAmong(local[1], local))
    }
}
