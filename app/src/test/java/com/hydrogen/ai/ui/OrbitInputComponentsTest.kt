package com.hydrogen.ai.ui

import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static guard for the next reusable UI components, in addition to the actual Kotlin compile gate. */
class OrbitInputComponentsTest {
    private val component = Paths.get("src/main/java/com/hydrogen/ai/ui/components/OrbitInputComponents.kt")
    private val icons = Paths.get("src/main/java/com/hydrogen/ai/ui/theme/OrbitIcons.kt")
    private fun source(path: java.nio.file.Path): String = String(Files.readAllBytes(path), Charsets.UTF_8)

    @Test fun searchFieldIsControlledAndHasAWorkingClearAction() {
        val source = source(component)
        assertTrue(source.contains("value: String"))
        assertTrue(source.contains("onValueChange: (String) -> Unit"))
        assertTrue(source.contains("if (value.isNotEmpty())"))
        assertTrue(source.contains("onClick = { onValueChange(\"\") }"))
        assertTrue(source.contains("singleLine = true"))
        assertTrue(source.contains("enabled = enabled"))
    }

    @Test fun clearButtonInheritsDisabledStateOfSearchField() {
        val source = source(component)
        val start = source.indexOf("trailingIcon = {")
        val end = source.indexOf("colors = OutlinedTextFieldDefaults.colors(")
        assertTrue("trailingIcon block must exist", start >= 0)
        assertTrue("trailingIcon must precede the field colors", end > start)
        val trailing = source.substring(start, end)
        assertTrue(trailing.contains("OrbitIconButton("))
        assertTrue(trailing.contains("onClick = { onValueChange(\"\") }"))
        assertTrue(trailing.contains("enabled = enabled"))
    }

    @Test fun iconButtonsHaveFortyEightDpTargetAndSemanticDescription() {
        val source = source(component)
        assertTrue(source.contains("modifier = modifier.size(OrbitTheme.space.touch)"))
        assertTrue(source.contains("contentDescription = contentDescription"))
        assertTrue(source.contains("modifier = Modifier.size(24.dp)"))
        assertFalse(source.contains("Icons.Default"))
        assertFalse(source.contains("Icons.Filled"))
    }

    @Test fun searchAndCloseIconsAreFromSharedIconFamily() {
        val source = source(icons)
        assertTrue(source.contains("val Search: ImageVector"))
        assertTrue(source.contains("val Close: ImageVector"))
        assertTrue(source.contains("name = \"OrbitSearch\""))
        assertTrue(source.contains("name = \"OrbitClose\""))
        assertTrue(source(component).contains("OrbitIcons.Search"))
        assertTrue(source(component).contains("OrbitIcons.Close"))
    }

    @Test fun searchFieldPreviewsCoverPaperNightAndLargeFont() {
        val source = source(component)
        assertTrue(source.contains("PaperSearchPreview"))
        assertTrue(source.contains("NightSearchPreview"))
        assertTrue(source.contains("LargeTextSearchPreview"))
        assertTrue(source.contains("fontScale = 1.5f"))
    }

    @Test fun disabledStateUsesExplicitColorsAndSuppressesSelectedSurface() {
        val source = source(component)
        assertTrue(source.contains("disabledBorderColor = colors.line.copy(alpha = 0.5f)"))
        assertTrue(source.contains("disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)"))
        assertTrue(source.contains("disabledTextColor = colors.muted"))
        assertTrue(source.contains("disabledLabelColor = colors.muted.copy(alpha = 0.5f)"))
        assertTrue(source.contains("tint = if (enabled) colors.muted else colors.muted.copy(alpha = 0.5f)"))
        assertTrue(source.contains("if (enabled && selected) colors.surface2 else Color.Transparent"))
        assertTrue(source.contains("!enabled -> colors.muted.copy(alpha = 0.5f)"))
    }
}
