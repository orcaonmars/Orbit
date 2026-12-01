package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit26SettingsSearchBoundaryAcceptanceTest {

    @Test
    fun emptyOrSeparatorOnlyLabelsMatchOnlyBlankQueries() {
        assertFalse(SettingsSearch.matches("api"))
        assertTrue(SettingsSearch.matches("   "))
        assertFalse(SettingsSearch.matches("api", "", "  ", "---"))
        assertTrue(SettingsSearch.matches("", "", ""))
    }

    @Test
    fun labelArgumentOrderDoesNotChangeResults() {
        val a = "Connections"
        val b = "Models and API keys"
        val c = "Wi-Fi"
        val expected = linkedMapOf(
            "api model" to true,
            "wifi" to true,
            "connections keys" to true,
            "keyboard" to false,
            "privacy" to false
        )
        for ((query, result) in expected) {
            assertEquals(query, result, SettingsSearch.matches(query, a, b, c))
            assertEquals(query, result, SettingsSearch.matches(query, c, a, b))
            assertEquals(query, result, SettingsSearch.matches(query, b, c, a))
        }
    }

    @Test
    fun repeatedTokensDuplicateLabelsAndRepeatedCallsAreStable() {
        val labels = arrayOf("Connections", "Models and API keys")
        assertEquals(SettingsSearch.matches("api", *labels), SettingsSearch.matches("api api API", *labels))
        assertEquals(SettingsSearch.matches("privacy", *labels), SettingsSearch.matches("privacy privacy", *labels))
        repeat(3) {
            assertTrue(SettingsSearch.matches("api model", *labels))
            assertFalse(SettingsSearch.matches("api privacy", *labels))
        }
        assertFalse(SettingsSearch.matches("keyboard", "key", "key", "board", "board"))
    }

    @Test
    fun combiningMarkOnlyQueryShowsEverythingAndStackedMarksAreStripped() {
        assertTrue(SettingsSearch.matches("\u0301\u0308", "Appearance"))
        assertTrue(SettingsSearch.matches("\u0301\u0308"))
        assertTrue(SettingsSearch.matches("e\u0301\u0302\u0323", "E"))
        assertFalse(SettingsSearch.matches("e\u0301\u0302", "a"))
    }

    @Test
    fun supplementaryPlaneLettersLowercaseAndAreNotSeparators() {
        val deseretCapitalLongI = "\uD801\uDC00"
        val deseretSmallLongI = "\uD801\uDC28"
        val deseretSmallLongE = "\uD801\uDC29"
        assertTrue(SettingsSearch.matches(deseretSmallLongI, deseretCapitalLongI))
        assertTrue(SettingsSearch.matches(deseretCapitalLongI, deseretSmallLongI))
        assertFalse(SettingsSearch.matches(deseretSmallLongI, deseretSmallLongE))
        assertFalse(SettingsSearch.matches("\uD840\uDC00", "\uD840\uDC01"))
    }

    @Test
    fun halfwidthKatakanaFoldsToFullwidthButHiraganaStaysDistinct() {
        val fullwidth = "\u30BB\u30C3\u30C6\u30A4"
        val halfwidth = "\uFF7E\uFF6F\uFF83\uFF72"
        val hiragana = "\u305B\u3063\u3066\u3044"
        assertTrue(SettingsSearch.matches(fullwidth, halfwidth))
        assertTrue(SettingsSearch.matches(halfwidth, fullwidth))
        assertTrue(SettingsSearch.matches("\u30C7", "\uFF83\uFF9E"))
        assertFalse(SettingsSearch.matches(hiragana, fullwidth))
    }

    @Test
    fun arabicHarakatAndShaddaAreIgnored() {
        val vocalizedLabel = "\u0627\u0644\u062E\u064F\u0635\u064F\u0648\u0635\u0650\u064A\u0651\u064E\u0629"
        val plainQuery = "\u062E\u0635\u0648\u0635\u064A\u0629"
        assertTrue(SettingsSearch.matches(plainQuery, vocalizedLabel))
        assertTrue(SettingsSearch.matches("\u062E\u064F\u0635\u064F\u0648\u0635", "\u0627\u0644\u062E\u0635\u0648\u0635\u064A\u0629"))
        assertFalse(SettingsSearch.matches("\u062E\u0635\u0648\u0635", "\u062E\u0627\u0635"))
    }

    @Test
    fun unicodeWhitespaceVariantsSplitQueryTokens() {
        assertTrue(
            SettingsSearch.matches(
                "THEME\u00A0text\u2003size\tand\u202F\n",
                "Appearance",
                "Theme and text size"
            )
        )
        assertFalse(SettingsSearch.matches("theme\u00A0privacy", "Appearance", "Theme and text size"))
    }

    @Test
    fun longBoundedLabelAndQueryKeepExactResults() {
        val longLabel = "a ".repeat(5_000) + "Privacy"
        val repeatedQuery = "privacy ".repeat(500)
        assertTrue(SettingsSearch.matches("privacy", longLabel))
        assertTrue(SettingsSearch.matches(repeatedQuery, "Privacy", "Data controls"))
        assertFalse(SettingsSearch.matches("privacyx", longLabel))
        assertFalse(SettingsSearch.matches(repeatedQuery + "billing", "Privacy", "Data controls"))
    }
}
