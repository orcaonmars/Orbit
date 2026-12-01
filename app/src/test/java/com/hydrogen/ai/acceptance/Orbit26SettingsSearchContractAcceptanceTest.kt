package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit26SettingsSearchContractAcceptanceTest {

    private data class Destination(val label: String, val description: String, val section: String)

    private fun visible(catalog: List<Destination>, query: String): List<String> =
        catalog
            .filter { SettingsSearch.matches(query, it.label, it.description, it.section) }
            .map { it.label }

    private val englishCatalog = listOf(
        Destination("Appearance", "Theme and text size", "Preferences"),
        Destination("Wi-Fi", "Network and internet", "Connections"),
        Destination("Models", "Models and API keys", "Connections"),
        Destination("Privacy", "Data controls", "Security"),
        Destination("Caf\u00E9 mode", "Quiet notifications", "Preferences")
    )

    private val localizedCatalog = listOf(
        Destination("Mod\u00E8le", "Choix du mod\u00E8le", "G\u00E9n\u00E9ral"),
        Destination(
            "\u03A1\u03C5\u03B8\u03BC\u03AF\u03C3\u03B5\u03B9\u03C2",
            "\u0393\u03B5\u03BD\u03B9\u03BA\u03AD\u03C2 \u03B5\u03C0\u03B9\u03BB\u03BF\u03B3\u03AD\u03C2",
            "\u03A3\u03CD\u03C3\u03C4\u03B7\u03BC\u03B1"
        ),
        Destination(
            "\u041D\u0430\u0441\u0442\u0440\u043E\u0439\u043A\u0438",
            "\u0422\u0451\u043C\u043D\u0430\u044F \u0442\u0435\u043C\u0430",
            "\u0421\u0438\u0441\u0442\u0435\u043C\u0430"
        ),
        Destination("\u30A2\u30D7\u30EA\u8A2D\u5B9A", "\u5916\u89B3", "\u4E00\u822C")
    )

    @Test
    fun progressiveTypingNarrowsResultsAndBackspaceRestoresSameOrderedList() {
        val all = englishCatalog.map { it.label }
        assertEquals(all, visible(englishCatalog, ""))
        assertEquals(listOf("Appearance", "Models", "Privacy", "Caf\u00E9 mode"), visible(englishCatalog, "p"))
        assertEquals(listOf("Appearance", "Privacy", "Caf\u00E9 mode"), visible(englishCatalog, "pr"))
        assertEquals(listOf("Privacy"), visible(englishCatalog, "pri"))
        assertEquals(emptyList<String>(), visible(englishCatalog, "priv x"))
        assertEquals(listOf("Privacy"), visible(englishCatalog, "pri"))
        assertEquals(listOf("Appearance", "Privacy", "Caf\u00E9 mode"), visible(englishCatalog, "pr"))
        assertEquals(all, visible(englishCatalog, ""))
        assertEquals(listOf("Wi-Fi", "Models"), visible(englishCatalog, "connections"))
        assertEquals(listOf("Models"), visible(englishCatalog, "connections api"))
        assertEquals(listOf("Wi-Fi"), visible(englishCatalog, "CONNECTIONS  wi-fi"))
    }

    @Test
    fun mixedScriptCatalogFiltersByScriptWithoutHomoglyphCrossMatches() {
        val greekLabel = localizedCatalog[1].label
        val russianLabel = localizedCatalog[2].label
        assertEquals(listOf("Mod\u00E8le"), visible(localizedCatalog, "modele"))
        assertEquals(listOf("Mod\u00E8le"), visible(localizedCatalog, "general"))
        assertEquals(listOf(greekLabel), visible(localizedCatalog, "\u03A3\u03A5\u03A3\u03A4\u0397\u039C\u0391"))
        assertEquals(listOf(russianLabel), visible(localizedCatalog, "\u0442\u0435\u043C\u043D\u0430\u044F"))
        assertEquals(listOf("\u30A2\u30D7\u30EA\u8A2D\u5B9A"), visible(localizedCatalog, "\u8A2D\u5B9A"))
        assertEquals(listOf("Mod\u00E8le"), visible(localizedCatalog, "a"))
        assertEquals(listOf(russianLabel), visible(localizedCatalog, "\u0430"))
    }

    @Test
    fun ligatureAndRomanNumeralCompatibilityFormsFoldToLatin() {
        assertTrue(SettingsSearch.matches("wifi", "Network", "Wi\uFB01"))
        assertTrue(SettingsSearch.matches("\uFB01lters", "Content filters"))
        assertTrue(SettingsSearch.matches("iv", "Chapter \u2163"))
        assertFalse(SettingsSearch.matches("chapter 4", "Chapter \u2163"))
    }

    @Test
    fun compatibilityDigitsFoldButNativeScriptDigitsStayDistinct() {
        assertTrue(SettingsSearch.matches("level2", "Level\u00B2"))
        assertTrue(SettingsSearch.matches("step 1", "Step \u2460"))
        assertTrue(SettingsSearch.matches("4", "Step \uFF14"))
        assertFalse(SettingsSearch.matches("4", "Step \u0664"))
        assertTrue(SettingsSearch.matches("\u0664", "Step \u0664"))
    }

    @Test
    fun precomposedAndDecomposedAccentsAreInterchangeable() {
        assertTrue(SettingsSearch.matches("cafe\u0301", "Caf\u00E9"))
        assertTrue(SettingsSearch.matches("Caf\u00E9", "cafe\u0301 mode"))
        assertTrue(SettingsSearch.matches("CAF\u00C9 MODE", "Caf\u00E9 mode"))
        assertTrue(SettingsSearch.matches("cafe", "Cafe\u0301\u0323"))
    }

    @Test
    fun tokensRequireExactSubstringsNotStemsOrPlurals() {
        assertTrue(SettingsSearch.matches("them", "Appearance", "Theme and text size"))
        assertTrue(SettingsSearch.matches("eme", "Appearance", "Theme and text size"))
        assertFalse(SettingsSearch.matches("themes", "Appearance", "Theme and text size"))
        assertFalse(SettingsSearch.matches("texts", "Appearance", "Theme and text size"))
    }

    @Test
    fun compactQueryMustEqualOneWholeLabel() {
        assertTrue(SettingsSearch.matches("themeandtextsize", "Theme and text size"))
        assertTrue(SettingsSearch.matches("ThemeAndTextSize", "Theme and text size"))
        assertFalse(SettingsSearch.matches("themeand", "Theme and text size"))
        assertFalse(SettingsSearch.matches("wifinetwork", "Wi-Fi", "Network"))
    }

    @Test
    fun multiTokenQueriesAreOrderIndependentAcrossLabels() {
        val labels = arrayOf("Preferences", "Appearance", "Theme and text size")
        assertTrue(SettingsSearch.matches("size theme", *labels))
        assertTrue(SettingsSearch.matches("text text", *labels))
        assertTrue(SettingsSearch.matches("preferences size", *labels))
        assertFalse(SettingsSearch.matches("size privacy", *labels))
    }

    @Test
    fun lettersWithoutCanonicalDecompositionAreNotTransliterated() {
        assertTrue(SettingsSearch.matches("stra\u00DFe", "Stra\u00DFe"))
        assertTrue(SettingsSearch.matches("stra\u00DFe", "STRA\u1E9EE"))
        assertFalse(SettingsSearch.matches("strasse", "Stra\u00DFe"))
        assertTrue(SettingsSearch.matches("cai", "C\u00E0i \u0111\u1EB7t"))
        assertTrue(SettingsSearch.matches("cai \u0111at", "C\u00E0i \u0111\u1EB7t"))
        assertFalse(SettingsSearch.matches("cai dat", "C\u00E0i \u0111\u1EB7t"))
        assertTrue(SettingsSearch.matches("\u0142odz", "\u0141\u00F3d\u017A"))
        assertFalse(SettingsSearch.matches("lodz", "\u0141\u00F3d\u017A"))
    }

    @Test
    fun greekUppercaseWithTonosMatchesPlainLowercase() {
        val label = "\u03A1\u03C5\u03B8\u03BC\u03AF\u03C3\u03B5\u03B9\u03C2"
        assertTrue(SettingsSearch.matches("\u03C1\u03C5\u03B8\u03BC\u03B9\u03C3\u03B5\u03B9\u03C2", label))
        assertTrue(SettingsSearch.matches("\u03A1\u03A5\u0398\u039C\u038A\u03A3\u0395\u0399\u03A3", label))
        assertTrue(SettingsSearch.matches("\u03C1\u03C5\u03B8\u03BC", label))
        assertFalse(SettingsSearch.matches("\u03C1\u03C5\u03B8\u03BC\u03B9\u03C3\u03B7", label))
    }

    @Test
    fun cyrillicShortIAndYoFoldToBaseLetters() {
        val settings = "\u041D\u0430\u0441\u0442\u0440\u043E\u0439\u043A\u0438"
        assertTrue(SettingsSearch.matches("\u043D\u0430\u0441\u0442\u0440\u043E\u0439\u043A\u0438", settings))
        assertTrue(SettingsSearch.matches("\u043D\u0430\u0441\u0442\u0440\u043E\u0438\u043A\u0438", settings))
        assertTrue(SettingsSearch.matches("\u041D\u0410\u0421\u0422\u0420\u041E\u0419\u041A\u0418", settings))
        val darkTheme = "\u0422\u0451\u043C\u043D\u0430\u044F \u0442\u0435\u043C\u0430"
        assertTrue(SettingsSearch.matches("\u0442\u0435\u043C\u043D\u0430\u044F", darkTheme))
        assertFalse(SettingsSearch.matches("\u0442\u0435\u043C\u043D\u044B\u0439", darkTheme))
    }

    @Test
    fun emojiAndInvisibleFormatCharactersActAsSeparators() {
        assertTrue(SettingsSearch.matches("privacy", "\uD83D\uDD12Privacy"))
        assertTrue(SettingsSearch.matches("\uD83D\uDD12 privacy", "Privacy"))
        assertTrue(SettingsSearch.matches("\uD83D\uDD12", "Privacy"))
        assertTrue(SettingsSearch.matches("wifi", "Wi\u200DFi"))
        assertTrue(SettingsSearch.matches("privacy", "Pri\u00ADvacy"))
        assertTrue(SettingsSearch.matches("text size", "Text\u00A0size"))
    }
}
