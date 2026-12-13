package com.hydrogen.ai.ui

import com.hydrogen.ai.model.SettingsSearch
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-contract regression checks for StudioSettingsScreen hierarchy and Orbit components. */
class StudioSettingsScreenTest {
    private val source = String(
        Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/StudioSettingsScreen.kt")),
        Charsets.UTF_8
    )

    @Test fun usesOrbitComponentsAndSemanticTokens() {
        assertTrue(source.contains("OrbitSectionHeader("))
        assertTrue(source.contains("OrbitListRow("))
        assertTrue(source.contains("OrbitDivider("))
        assertTrue(source.contains("OrbitSearchField("))
        assertTrue(source.contains("OrbitEmptyState("))
        assertTrue(source.contains("OrbitTheme.colors"))
        assertTrue(source.contains("OrbitTheme.space"))
        assertTrue(source.contains("OrbitTheme.shapes.l"))
        assertFalse(source.contains("Color(0x"))
    }

    @Test fun preservesGroupedCategoriesAndAllDestinations() {
        assertTrue(source.contains("R.string.studio_settings_preferences"))
        assertTrue(source.contains("R.string.studio_settings_connections"))
        assertTrue(source.contains("R.string.studio_settings_data"))
        assertTrue(source.contains("R.string.studio_settings_information"))
        assertTrue(source.contains("onPersonal"))
        assertTrue(source.contains("onMemory"))
        assertTrue(source.contains("onAppearance"))
        assertTrue(source.contains("onModels"))
        assertTrue(source.contains("onDesktop"))
        assertTrue(source.contains("onCompanion"))
        assertTrue(source.contains("onPrivacy"))
        assertTrue(source.contains("onBackup"))
        assertTrue(source.contains("onRestore"))
        assertTrue(source.contains("onExportMarkdown"))
        assertTrue(source.contains("onAbout"))
        assertTrue(source.contains("onDismiss"))
    }

    @Test fun searchKeywordsEnableProviderAndCompanionDiscovery() {
        assertTrue(source.contains("*it.searchKeywords.toTypedArray()"))
        val modelKeywords = StudioSettingsSearchKeywords.MODELS.toTypedArray()
        assertTrue(SettingsSearch.matches("openai", "Connections", "Models", *modelKeywords))
        assertTrue(SettingsSearch.matches("anthropic", "Connections", "Models", *modelKeywords))
        assertTrue(SettingsSearch.matches("claude", "Connections", "Models", *modelKeywords))
        assertTrue(SettingsSearch.matches("gemini", "Connections", "Models", *modelKeywords))
        assertTrue(SettingsSearch.matches("ollama", "Connections", "Models", *modelKeywords))
        assertTrue(SettingsSearch.matches("api key", "Connections", "Models", *modelKeywords))
        assertFalse(SettingsSearch.matches("privacy", "Connections", "Models", *modelKeywords))

        val desktopKeywords = StudioSettingsSearchKeywords.DESKTOP.toTypedArray()
        for (word in listOf("fleet", "qr", "approvals", "tasks")) {
            assertTrue(SettingsSearch.matches(word, "Orbit Desktop", *desktopKeywords))
        }
        val companionKeywords = StudioSettingsSearchKeywords.COMPANION.toTypedArray()
        assertTrue(SettingsSearch.matches("pc", "Connections", "Companion", *companionKeywords))
        assertTrue(SettingsSearch.matches("desktop", "Connections", "Companion", *companionKeywords))
        assertTrue(SettingsSearch.matches("pair", "Connections", "Companion", *companionKeywords))

        val exportKeywords = StudioSettingsSearchKeywords.EXPORT.toTypedArray()
        assertTrue(SettingsSearch.matches("markdown", "Data", "Export", *exportKeywords))
    }
}
