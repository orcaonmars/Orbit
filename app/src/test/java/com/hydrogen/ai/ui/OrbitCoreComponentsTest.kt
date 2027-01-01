package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.OrbitSpacing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.buttonPaint
import com.hydrogen.ai.ui.components.disabledPaint
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM contracts for shared controls. */
class OrbitCoreComponentsTest {
    private val primary = Color(0xFFDD8822)
    private val onPrimary = Color.Black
    private val surface = Color.Gray
    private val text = Color.White
    private val muted = Color.LightGray
    private val negative = Color.Red

    private fun paint(style: OrbitButtonStyle) =
        buttonPaint(style, primary, onPrimary, surface, text, muted, negative)

    @Test fun allButtonStylesMapToSemanticColors() {
        assertEquals(primary, paint(OrbitButtonStyle.Primary).background)
        assertEquals(onPrimary, paint(OrbitButtonStyle.Primary).foreground)
        assertEquals(surface, paint(OrbitButtonStyle.Secondary).background)
        assertEquals(text, paint(OrbitButtonStyle.Secondary).foreground)
        assertEquals(primary.copy(alpha = 0.14f), paint(OrbitButtonStyle.Tonal).background)
        assertEquals(Color.Transparent, paint(OrbitButtonStyle.Ghost).background)
        assertEquals(muted, paint(OrbitButtonStyle.Ghost).foreground)
        assertEquals(negative, paint(OrbitButtonStyle.Danger).foreground)
    }

    @Test fun translucentStylesKeepTheirTintSourceAndForegroundRole() {
        assertEquals(negative.copy(alpha = 0.14f), paint(OrbitButtonStyle.Danger).background)
        assertEquals(text, paint(OrbitButtonStyle.Tonal).foreground)
        assertEquals(paint(OrbitButtonStyle.Tonal).background.alpha,
            paint(OrbitButtonStyle.Danger).background.alpha, 0.0001f)
    }

    @Test fun buttonSizesMatchDesignContract() {
        assertEquals(48.dp, OrbitButtonSize.M.minimumHeight(OrbitSpacing()))
        assertEquals(56.dp, OrbitButtonSize.L.minimumHeight(OrbitSpacing()))
    }

    @Test fun disabledPaintScalesExistingAlphaInsteadOfOverwritingIt() {
        val ghost = disabledPaint(paint(OrbitButtonStyle.Ghost))
        assertEquals(Color.Transparent, ghost.background)
        val tonal = paint(OrbitButtonStyle.Tonal)
        assertEquals(tonal.background.alpha * 0.5f, disabledPaint(tonal).background.alpha, 0.01f)
        val danger = paint(OrbitButtonStyle.Danger)
        assertEquals(danger.background.alpha * 0.5f, disabledPaint(danger).background.alpha, 0.01f)
        val primaryDisabled = disabledPaint(paint(OrbitButtonStyle.Primary))
        assertEquals(0.5f, primaryDisabled.background.alpha, 0.01f)
        assertEquals(0.6f, primaryDisabled.foreground.alpha, 0.01f)
    }

    @Test fun sourceIncludesLoadingGuardAndThreePreviewModes() {
        val source = String(Files.readAllBytes(Paths.get(
            "src/main/java/com/hydrogen/ai/ui/components/OrbitCoreComponents.kt"
        )), Charsets.UTF_8)
        assertTrue(source.contains("enabled = enabled && !loading"))
        assertTrue(source.contains("ringColor = disabled.foreground, dotColor = disabled.foreground"))
        assertTrue(source.contains("leadingIcon: ImageVector? = null"))
        assertTrue(source.contains("fun OrbitDivider("))
        assertTrue(source.contains("fun OrbitEmptyState("))
        assertTrue(source.contains("actionLabel != null && onAction != null"))
        assertTrue(source.contains("PaperControlsPreview"))
        assertTrue(source.contains("NightControlsPreview"))
        assertTrue(source.contains("LargeFontControlsPreview"))
        assertFalse(source.contains("Icons.Default"))
    }
}
