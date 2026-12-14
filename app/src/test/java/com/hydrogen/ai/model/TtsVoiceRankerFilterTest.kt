package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TtsVoiceRankerFilterTest {
    private fun voice(
        name: String,
        lang: String = "en",
        country: String = "US",
        quality: Int = 300,
        latency: Int = 300,
        network: Boolean = false,
        notInstalled: Boolean = false
    ) = TtsVoiceRanker.Candidate(name, lang, country, quality, latency, network, notInstalled)

    @Test
    fun emptyOrFullyFilteredListsPickNothing() {
        assertNull(TtsVoiceRanker.pick(emptyList(), "en", "US"))
        assertNull(TtsVoiceRanker.pick(
            listOf(voice("cloud", network = true), voice("missing", notInstalled = true),
                voice("both", network = true, notInstalled = true)),
            "en", "US"
        ))
    }

    @Test
    fun languageMustMatchExactlyIgnoringCaseOnly() {
        assertEquals("upper", TtsVoiceRanker.pick(listOf(voice("upper", lang = "EN")), "en", "US")?.name)
        assertEquals("lower", TtsVoiceRanker.pick(listOf(voice("lower")), "EN", "US")?.name)
        assertNull(TtsVoiceRanker.pick(listOf(voice("tagged", lang = "en-US")), "en", "US"))
        assertNull(TtsVoiceRanker.pick(listOf(voice("iso3", lang = "eng")), "en", "US"))
    }

    @Test
    fun matchingCountryOutranksHigherQualityAndLowerLatency() {
        val picked = TtsVoiceRanker.pick(
            listOf(voice("gb", country = "GB", quality = 500, latency = 100), voice("us", country = "us", quality = 100, latency = 500)),
            "en", "US"
        )
        assertEquals("us", picked?.name)
    }

    @Test
    fun nameTieBreakUsesPlainStringOrder() {
        // Uppercase letters sort before lowercase ones in String.compareTo.
        val picked = TtsVoiceRanker.pick(listOf(voice("alpha"), voice("Beta")), "en", "US")
        assertEquals("Beta", picked?.name)
    }

    @Test
    fun negativeQualityAndLatencyValuesStillOrderNumerically() {
        val picked = TtsVoiceRanker.pick(
            listOf(voice("worse", quality = -1, latency = -50), voice("zero", quality = 0, latency = 0)),
            "en", "US"
        )
        assertEquals("zero", picked?.name)
        val fastest = TtsVoiceRanker.pick(
            listOf(voice("a", latency = 0), voice("b", latency = -10)),
            "en", "US"
        )
        assertEquals("b", fastest?.name)
    }

    @Test
    fun returnsTheOriginalCandidateInstance() {
        val best = voice("best", quality = 400)
        val picked = TtsVoiceRanker.pick(listOf(voice("other"), best), "en", "US")
        assertSame(best, picked)
    }

    @Test
    fun inputOrderDoesNotChangeThePick() {
        val voices = listOf(voice("c", latency = 200), voice("a", quality = 350), voice("b", country = "CA", quality = 900))
        val expected = TtsVoiceRanker.pick(voices, "en", "US")
        assertEquals("a", expected?.name)
        assertEquals(expected, TtsVoiceRanker.pick(voices.reversed(), "en", "US"))
        assertEquals(expected, TtsVoiceRanker.pick(listOf(voices[1], voices[2], voices[0]), "en", "US"))
    }
}
