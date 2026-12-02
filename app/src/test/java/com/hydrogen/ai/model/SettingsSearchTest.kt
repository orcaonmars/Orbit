package com.hydrogen.ai.model

import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    @Test fun blankQueryShowsEverything() {
        assertTrue(SettingsSearch.matches("  ", "Appearance", "Theme and text size"))
    }

    @Test fun preservesHangulSyllableBoundaries() {
        assertFalse(SettingsSearch.matches("\uAC00", "\uAC01"))
        assertFalse(SettingsSearch.matches("\u1100\u1161", "\uAC01"))
        assertTrue(SettingsSearch.matches("\uAC00", "\uAC00"))
        assertTrue(SettingsSearch.matches("\u1100\u1161", "\uAC00"))
        assertTrue(SettingsSearch.matches("\uAC00", "\u1100\u1161"))
    }

    @Test fun matchesAcrossSectionTitleAndDescription() {
        assertTrue(SettingsSearch.matches(" PREFERENCES  text ", "Preferences", "Appearance", "Theme and text size"))
        assertTrue(SettingsSearch.matches("api model", "Connections", "Models and API keys"))
        assertFalse(SettingsSearch.matches("api privacy", "Connections", "Models and API keys"))
    }

    @Test fun foldsAccentsAndCompatibilityForms() {
        assertTrue(SettingsSearch.matches("modele", "Modèle"))
        assertTrue(SettingsSearch.matches("cafe", "Café"))
        assertTrue(SettingsSearch.matches("api", "ＡＰＩ"))
    }

    @Test fun matchesGreekSigmaSubstrings() {
        assertTrue(SettingsSearch.matches("\u039F\u03A3", "\u039F\u03A3\u0391"))
        assertTrue(SettingsSearch.matches("\u03BF\u03C2", "\u03BF\u03C3\u03B1"))
        assertTrue(SettingsSearch.matches("\u03BF\u03C3", "\u03BF\u03C2"))
        assertFalse(SettingsSearch.matches("\u039F\u03A3", "\u039F\u03A4\u0391"))
    }

    @Test fun matchesWifiIgnoringHyphenAndSpaces() {
        assertTrue(SettingsSearch.matches("wifi", "Network", "Wi-Fi"))
        assertTrue(SettingsSearch.matches("wi-fi", "Network", "Wi-Fi"))
    }

    @Test fun matchesHyphenAndPhraseCases() {
        assertTrue(SettingsSearch.matches("text to speech", "Accessibility", "Text-to-speech"))
        assertTrue(SettingsSearch.matches("api-key", "Connections", "API key"))
    }

    @Test fun ignoresStrayPunctuation() {
        assertTrue(SettingsSearch.matches("privacy.", "Privacy", "Data controls"))
        assertTrue(SettingsSearch.matches("\"privacy\"", "Privacy", "Data controls"))
    }

    @Test fun doesNotMatchAcrossLabelBoundaries() {
        assertFalse(SettingsSearch.matches("keyboard", "key", "board"))
    }

    @Test fun matchesCjkSubstrings() {
        assertTrue(SettingsSearch.matches("設定", "アプリ設定", "外観"))
    }

    @Test fun punctuationOnlyQueryMatchesEverything() {
        assertTrue(SettingsSearch.matches("...\"-", "Appearance", "Theme and text size"))
    }

    @Test fun matchesFullwidthApiAndCjkSettingsWithMixedWhitespace() {
        assertTrue(
            SettingsSearch.matches(
                "  \uFF21\uFF30\uFF29\u3000\u8BBE\u7F6E  ",
                "Connections",
                "\uFF21\uFF30\uFF29 keys",
                "General \u8BBE\u7F6E"
            )
        )
        assertTrue(
            SettingsSearch.matches(
                "api\u8BBE\u7F6E",
                "Connections",
                "API \u8BBE\u7F6E"
            )
        )
    }

    @Test fun handlesTurkishDefaultLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            assertTrue(SettingsSearch.matches("api", "API"))
            assertTrue(SettingsSearch.matches("privacy", "PRIVACY"))
            assertTrue(SettingsSearch.matches("internet", "İnternet"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun matchesMixedLanguageWhitespaceAndCompactLabel() {
        assertTrue(
            SettingsSearch.matches(
                "  ＡＰＩ\u3000設定  ",
                "Connections",
                "ＡＰＩ keys",
                "General  設定"
            )
        )
        assertTrue(
            SettingsSearch.matches(
                "api設定",
                "Connections",
                "ＡＰＩ 設定"
            )
        )
    }

    @Test fun matchesHangulAfterSyllableDecomposition() {
        assertTrue(SettingsSearch.matches("설정", "일반", "앱 설정"))
        assertTrue(SettingsSearch.matches("앱 설정", "일반", "앱 설정"))
        assertTrue(SettingsSearch.matches("앱설정", "일반", "앱 설정"))
        assertFalse(SettingsSearch.matches("설정", "일반", "설명"))
    }
}
