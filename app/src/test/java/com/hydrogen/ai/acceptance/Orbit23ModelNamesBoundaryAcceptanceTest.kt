package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ModelDisplayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit23ModelNamesBoundaryAcceptanceTest {

    @Test
    fun ofIsIdempotentIncludingPlaceholderAndCappedOutput() {
        val ids = listOf(
            "local-private/gemma-3",
            "llama3.2:latest",
            "chatgpt-4o-latest",
            "本地/通义-千问-7b",
            "x".repeat(500),
            ""
        )
        for (id in ids) {
            val once = ModelDisplayName.of(id)
            assertEquals("of must be a fixpoint for <$id>", once, ModelDisplayName.of(once))
            assertTrue(once.length <= ModelDisplayName.MAX_CHARS)
        }
    }

    @Test
    fun slashOnlyAndUnicodeWhitespaceOnlyIdsShowThePlaceholderOnEverySurface() {
        val blanks = listOf("///", " \\ / ", "\t\n", "\u3000\u2003")
        for (id in blanks) {
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of(id))
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.friendly(id))
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.short(id))
        }
    }

    @Test
    fun unicodeWhitespaceAroundTheIdAndTheLastSegmentIsTrimmed() {
        val padded = "\u3000models/gemini-2.5-flash\u2003"
        val spacedSegment = "models/ \tgemini-2.5-flash"
        for (id in listOf(padded, spacedSegment)) {
            assertEquals("gemini-2.5-flash", ModelDisplayName.of(id))
            assertEquals("Gemini 2.5 Flash", ModelDisplayName.friendly(id))
            assertEquals("2.5 Flash", ModelDisplayName.short(id))
        }
    }

    @Test
    fun capBoundaryKeepsExactlyMaxCharsAndCompleteSurrogatePairs() {
        val max = ModelDisplayName.MAX_CHARS
        val exact = "a".repeat(max)
        assertEquals(exact, ModelDisplayName.of(exact))

        val oneOver = "a".repeat(max + 1)
        assertEquals("a".repeat(max - 1) + "…", ModelDisplayName.of(oneOver))

        // The emoji's low surrogate sits just before the cut, so the whole pair is kept.
        val pairBeforeCut = "a".repeat(max - 3) + "🚀" + "zz"
        assertEquals(max + 1, pairBeforeCut.length)
        val shown = ModelDisplayName.of(pairBeforeCut)
        assertEquals("a".repeat(max - 3) + "🚀" + "…", shown)
        assertEquals(max, shown.length)
    }

    @Test
    fun nonAsciiTokensAreCapitalizedAndCjkFamilyWordCanLeaveTheChip() {
        assertEquals("Émile 7B", ModelDisplayName.friendly("émile-7b"))
        assertEquals("Émile 7B", ModelDisplayName.short("émile-7b"))

        assertEquals("通义-千问-7b", ModelDisplayName.of("本地/通义-千问-7b"))
        assertEquals("通义 千问 7B", ModelDisplayName.friendly("本地/通义-千问-7b"))
        assertEquals("千问 7B", ModelDisplayName.short("本地/通义-千问-7b"))

        // A token that starts with a non-letter (here a surrogate pair) passes through unchanged.
        assertEquals("🚀 Rocket", ModelDisplayName.friendly("🚀-rocket"))
        assertEquals("🚀 Rocket", ModelDisplayName.short("🚀-rocket"))
    }

    @Test
    fun hyphenColonSpaceAndUnderscoreSeparatorsGiveTheSameLabels() {
        val variants = listOf(
            "gemini-2.5-flash",
            "gemini:2.5:flash",
            "gemini 2.5 flash",
            "gemini_2.5_flash",
            "gemini--2.5--flash",
            "gemini - 2.5 - flash"
        )
        for (id in variants) {
            assertEquals("friendly for <$id>", "Gemini 2.5 Flash", ModelDisplayName.friendly(id))
            assertEquals("short for <$id>", "2.5 Flash", ModelDisplayName.short(id))
        }
    }

    @Test
    fun singleDigitPairsMergeLeftToRightWithoutChaining() {
        assertEquals("Model 1.2 3", ModelDisplayName.friendly("model-1-2-3"))
        assertEquals("Model 1.2 3", ModelDisplayName.short("model-1-2-3"))
        assertEquals("V 1.2 3.4", ModelDisplayName.friendly("v-1-2-3-4"))
        assertEquals("V 1.2 3.4", ModelDisplayName.short("v-1-2-3-4"))
        assertEquals("Claude 3.5 Haiku", ModelDisplayName.friendly("claude_3_5_haiku"))
    }

    @Test
    fun brandTokensAreNormalizedRegardlessOfInputCase() {
        for (id in listOf("DEEPSEEK-V3", "deepseek-v3", "DeepSeek-V3")) {
            assertEquals("DeepSeek V3", ModelDisplayName.friendly(id))
            assertEquals("DeepSeek V3", ModelDisplayName.short(id))
        }
        assertEquals("OLMo 2 7B", ModelDisplayName.friendly("OLMO-2-7B"))
        assertEquals("OLMo 2 7B", ModelDisplayName.short("OLMO-2-7B"))
        assertEquals("GLM 4 9B", ModelDisplayName.friendly("GLM-4-9B-CHAT"))
        assertEquals("SmolLM 135M", ModelDisplayName.friendly("SMOLLM-135M"))
    }

    @Test
    fun reasoningTagsAreLowercasedWhileOtherLetterDigitCodesAreUppercased() {
        assertEquals("o3 Mini", ModelDisplayName.friendly("O3-mini"))
        assertEquals("o3 Mini", ModelDisplayName.short("O3-mini"))
        assertEquals("O1-PREVIEW", ModelDisplayName.of("O1-PREVIEW"))
        assertEquals("o1", ModelDisplayName.friendly("O1-PREVIEW"))
        assertEquals("o1", ModelDisplayName.short("O1-PREVIEW"))
        assertEquals("o4 Mini High", ModelDisplayName.friendly("o4-mini-high"))
        assertEquals("o4 Mini High", ModelDisplayName.short("o4-mini-high"))
        assertEquals("DeepSeek R1", ModelDisplayName.friendly("deepseek-R1"))
    }

    @Test
    fun mixtureOfExpertsSizesNormalizeUppercaseMultiplierAndDecimalSize() {
        assertEquals("Mixtral-8X7B-Instruct", ModelDisplayName.of("Mixtral-8X7B-Instruct"))
        assertEquals("Mixtral 8x7B", ModelDisplayName.friendly("Mixtral-8X7B-Instruct"))
        assertEquals("Mixtral 8x7B", ModelDisplayName.short("Mixtral-8X7B-Instruct"))
        assertEquals("Mixtral 8x1.5B", ModelDisplayName.friendly("mixtral-8x1.5b"))
        assertEquals("Mixtral 8x1.5B", ModelDisplayName.short("mixtral-8x1.5b"))
    }

    @Test
    fun upperCaseBuildNoiseIsDroppedLikeLowerCase() {
        val expected = ModelDisplayName.friendly("gemma-3-4b-it")
        assertEquals("Gemma 3 4B", expected)
        for (id in listOf("gemma-3-4b-IT", "gemma-3-4b-Instruct", "gemma-3-4b-CHAT", "gemma-3-4b-HF")) {
            assertEquals("friendly for <$id>", expected, ModelDisplayName.friendly(id))
            assertEquals("short for <$id>", expected, ModelDisplayName.short(id))
        }
    }

    @Test
    fun shortLabelIsAlwaysATrailingWordSuffixOfFriendlyLabel() {
        val ids = listOf(
            "models/gemini-2.5-flash",
            "claude-sonnet-4-5",
            "gpt-4o-mini",
            "o4-mini-high",
            "llama-3.1-405b",
            "本地/通义-千问-7b",
            ""
        )
        for (id in ids) {
            val friendly = ModelDisplayName.friendly(id)
            val short = ModelDisplayName.short(id)
            assertTrue("short <$short> exceeds friendly <$friendly>", short.length <= friendly.length)
            assertTrue(
                "short <$short> is not a word suffix of friendly <$friendly>",
                friendly == short || friendly.endsWith(" $short")
            )
        }
    }
}
