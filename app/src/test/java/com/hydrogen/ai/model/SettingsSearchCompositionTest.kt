package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchCompositionTest {
    private fun composing(query: String, vararg labels: String): Boolean =
        SettingsSearch.matchesComposing(query, 0, query.length, *labels)

    @Test fun committingTheSameTextRestoresSyllableBoundaries() {
        assertTrue(composing("\uAC00", "\uAC01"))
        assertFalse(SettingsSearch.matches("\uAC00", "\uAC01"))
        assertTrue(composing("\uC11C", "\uC124\uC815"))
        assertFalse(SettingsSearch.matches("\uC11C", "\uC124\uC815"))
        assertTrue(SettingsSearch.matches("\uC124\uC815", "\uC124\uC815"))
    }

    @Test fun onlyTheLastHangulCharacterIsOpenEnded() {
        assertTrue(composing("\uC124\u3148", "\uC124\uC815"))
        assertFalse(composing("\uC11C\uC815", "\uC124\uC815"))
        assertFalse(composing("\uAC00\uB098", "\uAC01\uB098"))
        assertFalse(composing("\uAC01", "\uAC00"))
        assertFalse(composing("\uC120", "\uC124\uC815"))
        assertTrue(SettingsSearch.matchesComposing("\uC124\u3148", 1, 2, "\uC124\uC815"))
        assertFalse(SettingsSearch.matchesComposing("\u1100\u1161", 1, 2, "\uAC01"))
    }

    @Test fun invalidOrNonterminalCompositionUsesCommittedMatching() {
        val query = "\uC11C"
        for ((start, end) in listOf(-1 to 1, 0 to 0, 1 to 1, 0 to 2, 2 to 1)) {
            assertFalse(SettingsSearch.matchesComposing(query, start, end, "\uC124\uC815"))
        }
        assertFalse(SettingsSearch.matchesComposing("\uC11C api", 0, 1, "\uC124\uC815 api"))
        assertTrue(SettingsSearch.matchesComposing("api", -1, 8, "API keys"))
    }

    @Test fun compatibilityAndConjoiningJamoWorkDuringComposition() {
        assertTrue(composing("\u3145", "\uC124\uC815"))
        assertTrue(composing("\u1109\u1165", "\uC124\uC815"))
        assertTrue(composing("\uC124\u110C", "\uC124\uC815"))
        assertTrue(composing("\uC124\u3148", "\u1109\u1165\u11AF\u110C\u1165\u11BC"))
        assertFalse(SettingsSearch.matches("\u1109\u1165", "\uC124\uC815"))
    }

    @Test fun mixedScriptsAndEarlierTokensKeepTheirCommittedRules() {
        assertTrue(SettingsSearch.matchesComposing("API \uC11C", 4, 5, "API \uC124\uC815"))
        assertTrue(SettingsSearch.matchesComposing("api\uC11C", 3, 4, "API \uC124\uC815"))
        assertFalse(SettingsSearch.matches("api\uC11C", "API \uC124\uC815"))
        assertFalse(composing("privacy \uC11C", "API \uC124\uC815"))
        assertFalse(composing("api\uC11C", "API", "\uC124\uC815"))
    }

    @Test fun finalConsonantMigrationIsNotPredicted() {
        assertFalse(composing("\uAC01", "\uAC00\uAE30"))
        assertFalse(composing("\uC77F", "\uC77C\uBC18"))
    }

    @Test fun nonHangulCompositionPreservesExistingSearchResults() {
        val queries = listOf("api", "cafe\u0301", "\u039F\u03A3", "\u8A2D\u5B9A", "themeand", "wifi", "api-", "...")
        val labels = listOf("API keys", "Caf\u00E9", "\u03BF\u03C3\u03B1", "\u8A2D\u5B9A", "Theme and text size", "Wi-Fi")
        for (query in queries) for (label in labels) {
            assertEquals("$query / $label", SettingsSearch.matches(query, label), composing(query, label))
        }
    }
}
