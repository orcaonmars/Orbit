package com.hydrogen.ai.ui

import androidx.compose.ui.graphics.Color
import com.hydrogen.ai.ui.components.dialogConfirmColor
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static and JVM contract guards for the reusable OrbitDialog. Its callbacks are pressed for real in OrbitDialogBehaviorTest. */
class OrbitDialogTest {
    private val component = Paths.get("src/main/java/com/hydrogen/ai/ui/components/OrbitDialog.kt")
    private fun source(path: java.nio.file.Path): String = String(Files.readAllBytes(path), Charsets.UTF_8)

    private val accent = Color(0xFF9A520A)
    private val negative = Color(0xFFB3261E)

    @Test fun destructiveConfirmUsesNegativeColorAndOrdinaryConfirmUsesAccent() {
        assertEquals(negative, dialogConfirmColor(destructive = true, accent = accent, negative = negative))
        assertEquals(accent, dialogConfirmColor(destructive = false, accent = accent, negative = negative))
    }

    @Test fun dialogUsesOrbitThemeColorsAndTokens() {
        val src = source(component)
        assertTrue(src.contains("OrbitTheme.colors"))
        assertTrue(src.contains("OrbitTheme.shapes.xl"))
        assertTrue(src.contains("containerColor = colors.raised"))
        assertTrue(src.contains("textContentColor = colors.muted"))
        assertTrue(src.contains("dialogConfirmColor(confirm.destructive, colors.accent, colors.negative)"))
        assertFalse(src.contains("Icons.Default"))
    }

    @Test fun previewsRenderTheRealDialogInPaperNightAndLargeFont() {
        val src = source(component)
        assertTrue(src.contains("@Preview(name = \"Paper dialog\""))
        assertTrue(src.contains("@Preview(name = \"Night dialog\""))
        assertTrue(src.contains("@Preview(name = \"Large font dialog\", fontScale = 1.5f"))
        assertTrue(src.contains("LocalOrbitPalette provides OrbitPalettes.Paper"))
        assertTrue(src.contains("LocalOrbitPalette provides OrbitPalettes.Night"))
        // The preview body must compose OrbitDialog itself, not descriptive placeholder text.
        assertTrue(src.contains("fun DialogPreview(destructive: Boolean)"))
        assertTrue(src.contains("OrbitDialog("))
        assertTrue(src.contains("visible = true"))
        assertTrue(src.contains("destructive = destructive"))
        assertFalse(src.contains("Dialog previews are static"))
    }

    @Test fun destructivePreviewExercisesTheDangerVariant() {
        val src = source(component)
        assertTrue(src.contains("@Preview(name = \"Destructive dialog\""))
        assertTrue(src.contains("DialogPreview(destructive = true)"))
        assertTrue(src.contains("confirmLabel = if (destructive) uiResources.getString(R.string.saved_prompts_delete) else uiResources.getString(R.string.ui_move)"))
        val english = source(Paths.get("src/main/res/values/strings.xml"))
        assertTrue(english.contains("<string name=\"saved_prompts_delete\">Delete</string>"))
        assertTrue(english.contains("<string name=\"ui_move\">Move</string>"))
    }

    @Test fun dialogMessageIsVerticallyScrollable() {
        val src = source(component)
        assertTrue(src.contains("import androidx.compose.foundation.rememberScrollState"))
        assertTrue(src.contains("import androidx.compose.foundation.verticalScroll"))
        assertTrue(src.contains("Modifier.verticalScroll(rememberScrollState())"))
    }
}
