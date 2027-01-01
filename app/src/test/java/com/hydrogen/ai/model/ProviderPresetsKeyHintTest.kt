package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetsKeyHintTest {

    @Test
    fun cleanKeyTrimsSpacesAndWrappingQuotes() {
        assertEquals("sk-abc", ProviderPresets.cleanKey("  sk-abc  "))
        assertEquals("sk-abc", ProviderPresets.cleanKey("\"sk-abc\""))
        assertEquals("sk-abc", ProviderPresets.cleanKey("'sk-abc'"))
        assertEquals("sk-abc", ProviderPresets.cleanKey("`sk-abc`"))
        assertEquals("sk-abc", ProviderPresets.cleanKey("\" sk-abc \""))
    }

    @Test
    fun cleanKeyDropsWhitespaceInsideTheKey() {
        assertEquals("sk-abcd", ProviderPresets.cleanKey("sk-ab\nc d"))
        assertEquals("sk-abcd", ProviderPresets.cleanKey("sk-ab\tcd\r\n"))
    }

    @Test
    fun cleanKeyStripsCurlHeaderPrefixesInAnyCase() {
        assertEquals("sk-abc", ProviderPresets.cleanKey("Bearer sk-abc"))
        assertEquals("sk-abc", ProviderPresets.cleanKey("BEARER sk-abc"))
        assertEquals("sk-ant-xyz", ProviderPresets.cleanKey("x-api-key: sk-ant-xyz"))
        assertEquals("sk-ant-xyz", ProviderPresets.cleanKey("X-Api-Key:sk-ant-xyz"))
    }

    @Test
    fun googleKeysKeepTheirContentAndTheHeaderLabelIsNotAnotherKey() {
        for (key in listOf("AQ.demo-token-for-tests", "AIza" + "x".repeat(35))) {
            assertNull(ProviderPresets.keyFormatHint(ProviderPreset.GOOGLE_GEMINI, key))
            assertEquals(
                "This looks like a key for Google Gemini. Check that you picked the right provider.",
                ProviderPresets.keyFormatHint(ProviderPreset.CUSTOM, key)
            )
            assertEquals(key, ProviderPresets.cleanKey("X-Goog-Api-Key: $key"))
            assertEquals(listOf(key), ProviderPresets.splitPastedKeys("X-Goog-Api-Key: $key"))
        }
    }

    @Test
    fun cleanKeyStripsAuthorizationHeaderFollowedByBearer() {
        assertEquals("sk-abc", ProviderPresets.cleanKey("Authorization: Bearer sk-abc"))
    }

    @Test
    fun cleanKeyStripsQuotesLeftAfterThePrefix() {
        assertEquals("sk-abc", ProviderPresets.cleanKey("Bearer \"sk-abc\""))
    }

    @Test
    fun cleanKeyOfBlankIsEmpty() {
        assertEquals("", ProviderPresets.cleanKey(""))
        assertEquals("", ProviderPresets.cleanKey("   "))
    }

    @Test
    fun anthropicKeyInOpenAiCardNamesAnthropic() {
        assertEquals(
            "This looks like a key for Anthropic. Check that you picked the right provider.",
            ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, "sk-ant-api03-abcdef")
        )
    }

    @Test
    fun keyInItsOwnCardHasNoHint() {
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.ANTHROPIC, "sk-ant-api03-abcdef"))
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.OPENROUTER, "sk-or-v1-abcdef"))
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.GROQ, "gsk_abcdefgh"))
    }

    @Test
    fun longestMatchingPrefixDecidesTheOwner() {
        // "sk-or-" (OpenRouter) beats the shorter "sk-" that OpenAI and DeepSeek share.
        assertEquals(
            "This looks like a key for OpenRouter. Check that you picked the right provider.",
            ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, "sk-or-v1-abcdef")
        )
        // "sk-proj-" belongs to OpenAI alone.
        assertEquals(
            "This looks like a key for OpenAI. Check that you picked the right provider.",
            ProviderPresets.keyFormatHint(ProviderPreset.CUSTOM, "sk-proj-abcdef")
        )
    }

    @Test
    fun sharedPrefixWithSeveralOwnersGivesNoHint() {
        // Plain "sk-" is both OpenAI's and DeepSeek's, so it can't name one owner.
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.ANTHROPIC, "sk-abcdefghij"))
        // And a card that is one of the owners is never warned.
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.DEEPSEEK, "sk-abcdefgh"))
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, "sk-abcdefgh"))
    }

    @Test
    fun otherPrefixesNameTheirService() {
        assertEquals(
            "This looks like a key for xAI. Check that you picked the right provider.",
            ProviderPresets.keyFormatHint(ProviderPreset.GROQ, "xai-abcdefgh")
        )
        assertEquals(
            "This looks like a key for Groq. Check that you picked the right provider.",
            ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, "gsk_abcdefgh")
        )
    }

    @Test
    fun shortOrUnknownKeysGiveNoHint() {
        // Seven characters: too short to judge, even though it is exactly Anthropic's prefix.
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, "sk-ant-"))
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.MISTRAL, "abcdef123456"))
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, ""))
    }

    @Test
    fun hintLooksAtTheCleanedKey() {
        assertEquals(
            "This looks like a key for Anthropic. Check that you picked the right provider.",
            ProviderPresets.keyFormatHint(ProviderPreset.OPENAI, "Bearer sk-ant-abc123")
        )
        assertNull(ProviderPresets.keyFormatHint(ProviderPreset.ANTHROPIC, "  \"sk-ant-abc123\"  "))
    }

    @Test
    fun addressKeyedRoutesAreRelayAndAnthropicOnly() {
        assertTrue(ProviderPresets.usesAddressKeys(ProviderRoute.GEMINI_HYDROGEN_RELAY))
        assertTrue(ProviderPresets.usesAddressKeys(ProviderRoute.ANTHROPIC_MESSAGES))
        assertFalse(ProviderPresets.usesAddressKeys(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT))
        assertFalse(ProviderPresets.usesAddressKeys(ProviderRoute.LOCAL_OFFLINE))
    }
}
