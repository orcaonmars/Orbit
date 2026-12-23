package com.hydrogen.ai.ui

import com.hydrogen.ai.R
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.ThemeMode
import com.hydrogen.ai.ui.theme.OrbitAccents
import com.hydrogen.ai.ui.theme.OrbitPalettes
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Behaviour and source contract for the M8 appearance panel. */
class AppearanceSheetTest {
    private val source = String(
        Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/AppearanceSheet.kt")),
        Charsets.UTF_8
    )

    @Test
    fun everyExistingSettingStillWritesThroughTheController() {
        assertTrue(source.contains("fun AppearanceSheet(controller: AppearanceController, onDismiss: () -> Unit)"))
        assertTrue(source.contains("controller.onChange(prefs.copy(themeMode = mode))"))
        assertTrue(source.contains("controller.onChange(prefs.copy(accent = id))"))
        assertTrue(source.contains("controller.onChange(prefs.copy(pureBlack = it))"))
        assertTrue(source.contains("prefs.themeMode == mode"))
        assertTrue(source.contains("id == prefs.accent"))
        assertTrue(source.contains("Switch(checked = prefs.pureBlack, onCheckedChange = null)"))
    }

    @Test
    fun themeIsAVisualRadioGroupAndSectionsAreHeadings() {
        assertTrue(source.contains("OrbitSectionHeader(uiResources.getString(R.string.appearance_theme))"))
        assertTrue(source.contains("OrbitSectionHeader(uiResources.getString(R.string.appearance_accent))"))
        assertTrue(source.contains("OrbitSectionHeader(uiResources.getString(R.string.appearance_display))"))
        assertTrue(source.contains("Modifier.semantics { heading() }"))
        assertTrue(source.contains("selectableGroup()"))
        assertTrue(source.contains("role = Role.RadioButton"))
        assertTrue(source.contains("role = Role.Switch"))
        assertTrue(source.contains("ThemeChoiceCard("))
        assertFalse(source.contains("SingleChoiceSegmentedButtonRow"))
        assertFalse(source.contains("SegmentedButton"))
    }

    @Test
    fun panelUsesOrbitThemeTokensAndGroupedRows() {
        assertTrue(source.contains("OrbitTheme.colors"))
        assertTrue(source.contains("OrbitTheme.space"))
        assertTrue(source.contains("OrbitTheme.shapes"))
        assertTrue(source.contains("Surface("))
        assertTrue(source.contains("BorderStroke(1.dp, OrbitTheme.colors.line)"))
        assertFalse(source.contains("Color(0x"))
        assertFalse(source.contains("Icons.Default"))
    }

    @Test
    fun systemFollowsThePhoneAndLightIgnoresPureBlack() {
        assertEquals(
            OrbitPalettes.Paper,
            themePaletteFor(ThemeMode.SYSTEM, systemDark = false, pureBlack = false, accent = AccentId.DEFAULT)
        )
        assertEquals(
            OrbitPalettes.Night,
            themePaletteFor(ThemeMode.SYSTEM, systemDark = true, pureBlack = false, accent = AccentId.DEFAULT)
        )
        assertEquals(
            OrbitPalettes.Paper,
            themePaletteFor(ThemeMode.LIGHT, systemDark = true, pureBlack = true, accent = AccentId.DEFAULT)
        )
    }

    @Test
    fun darkPureBlackResolvesToMidnightAndKeepsTheChosenAccent() {
        assertEquals(
            OrbitPalettes.Midnight,
            themePaletteFor(ThemeMode.DARK, systemDark = false, pureBlack = true, accent = AccentId.DEFAULT)
        )
        assertEquals(
            OrbitAccents.Tide.nightFill,
            themePaletteFor(ThemeMode.DARK, systemDark = false, pureBlack = false, accent = AccentId.TIDE).accentFill
        )
        assertEquals(
            OrbitAccents.Tide.paperFill,
            themePaletteFor(ThemeMode.LIGHT, systemDark = true, pureBlack = false, accent = AccentId.TIDE).accentFill
        )
    }

    @Test
    fun systemPureBlackFollowsThePhoneSoTheSystemCardShowsPaperAndMidnight() {
        val phoneDark = themePaletteFor(ThemeMode.SYSTEM, systemDark = true, pureBlack = true, accent = AccentId.DEFAULT)
        val phoneLight = themePaletteFor(ThemeMode.SYSTEM, systemDark = false, pureBlack = true, accent = AccentId.DEFAULT)

        assertEquals(OrbitPalettes.Midnight, phoneDark)
        assertEquals(OrbitPalettes.Paper, phoneLight)
        assertFalse(phoneDark == phoneLight)
    }

    @Test
    fun chooserCopyIsPresentAndPreviewStateIsTruthful() {
        assertEquals(ThemeMode.values().size, ThemeMode.values().map { themeDescription(it) }.toSet().size)

        assertEquals(R.string.appearance_preview_system_dark, previewStateLabel(ThemeMode.SYSTEM, systemDark = true, pureBlack = false))
        assertEquals(R.string.appearance_preview_system_black, previewStateLabel(ThemeMode.SYSTEM, systemDark = true, pureBlack = true))
        assertEquals(R.string.appearance_preview_system_light, previewStateLabel(ThemeMode.SYSTEM, systemDark = false, pureBlack = true))
        assertEquals(R.string.appearance_theme_light, previewStateLabel(ThemeMode.LIGHT, systemDark = true, pureBlack = true))
        assertEquals(R.string.appearance_theme_dark, previewStateLabel(ThemeMode.DARK, systemDark = false, pureBlack = false))
        assertEquals(R.string.appearance_preview_dark_black, previewStateLabel(ThemeMode.DARK, systemDark = false, pureBlack = true))
    }

    @Test
    fun previewHeaderWrapsAtLargeFontScaleAndUsesMutedContrast() {
        val headerBlock = source.substringAfter("Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {")
            .substringBefore("AppearancePreview()")
        assertTrue(headerBlock.contains("FlowRow("))
        assertTrue(headerBlock.contains("verticalArrangement = Arrangement.spacedBy(space.xxs)"))
        assertTrue(headerBlock.contains("previewStateLabel("))
        assertTrue(headerBlock.contains("color = OrbitTheme.colors.muted"))
        assertFalse(headerBlock.contains("color = OrbitTheme.colors.faint"))
    }

    @Test
    fun previewUsesOrbitTokensAndAccessibleSummary() {
        val previewBlock = source.substringAfter("private fun AppearancePreview()")
            .substringBefore("private fun AccentSwatch(")
        assertTrue(previewBlock.contains("OrbitTheme.space"))
        assertTrue(previewBlock.contains("OrbitTheme.shapes"))
        assertTrue(previewBlock.contains("clearAndSetSemantics"))
        assertTrue(previewBlock.contains("contentDescription = uiResources.getString(R.string.ui_live_chat_preview)"))
        assertFalse(previewBlock.contains("RoundedCornerShape(14.dp)"))
        assertFalse(previewBlock.contains("RoundedCornerShape(28.dp)"))
    }

    @Test
    fun controlsEnforceMinimumTouchTargetsAndCoherentOrbitColors() {
        assertTrue(source.contains(".heightIn(min = space.touch)"))
        assertTrue(source.contains(".heightIn(min = OrbitTheme.space.touch)"))
        val swatchBlock = source.substringAfter("private fun AccentSwatch(")
            .substringBefore("@Preview(")
        assertTrue(swatchBlock.contains("OrbitTheme.colors"))
        assertTrue(swatchBlock.contains("orbit.text"))
        assertTrue(swatchBlock.contains("orbit.muted"))
    }
}
