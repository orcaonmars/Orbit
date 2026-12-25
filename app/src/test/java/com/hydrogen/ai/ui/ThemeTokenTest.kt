package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitShapeTokens
import com.hydrogen.ai.ui.theme.OrbitSpacing
import com.hydrogen.ai.ui.theme.materialShapes
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Check the actual call sites too: a screen can import the theme and still bypass its defaults. */
class ThemeTokenTest {
    @Test fun allScreensUseSharedStyleAndIconFamilies() {
        val rules = listOf(
            Regex("""Color\s*\(\s*0x[0-9A-Fa-f]{8}\s*\)"""),
            Regex("""\bRoundedCornerShape\("""),
            Regex("""\d\.sp\b"""),
            Regex("""import androidx\.compose\.material\.icons\."""),
            Regex("""(?:padding|spacedBy)\([^)]*\b[1-9]\d*\.dp\b"""),
            // Stock Material components read these two. Screens use labelMedium and bodySmall.
            Regex("""\.label(?:Large|Small)\b"""),
            Regex("""widthIn\(max = \d+\.dp\)"""),
            // Text grows by less than fontScale on Android 14 and up. Measure it with sp.toDp() instead.
            Regex("""\* \w*(?:LocalDensity\.current\.|density\.)?fontScale\b"""),
            Regex("""\bfontScale \* """)
        )
        val root = File("src/main/java/com/hydrogen/ai")
        val screens = listOf("ui", "desktop").flatMap { folder ->
            File(root, folder).walkTopDown()
                .filter { it.extension == "kt" && it.parentFile?.name != "theme" }
                .toList()
        }
        assertTrue("Missing screen sources", screens.size > 30)
        val violations = screens.flatMap { screen ->
            val source = screen.readText()
            rules.mapNotNull { rule -> rule.find(source)?.let { "${screen.name}: ${it.value}" } }
        }
        assertEquals(emptyList<String>(), violations)
    }

    @Test fun stockAndCustomComponentsUseIdenticalCorners() {
        val corners = OrbitShapeTokens()
        val material = corners.materialShapes()
        assertEquals(corners.xs, material.extraSmall)
        assertEquals(corners.s, material.small)
        assertEquals(corners.m, material.medium)
        assertEquals(corners.l, material.large)
        assertEquals(corners.xl, material.extraLarge)
        assertEquals(48.dp, OrbitSpacing().touch)
        assertEquals(56.dp, OrbitSpacing().row)
    }

    @Test fun navigationMirrorsButMediaAndSymbolsKeepTheirMeaning() {
        assertTrue(OrbitIcons.ArrowBack.autoMirror)
        assertTrue(OrbitIcons.ChevronRight.autoMirror)
        assertTrue(OrbitIcons.ChevronLeft.autoMirror)
        assertTrue(!OrbitIcons.Play.autoMirror)
        assertTrue(!OrbitIcons.Check.autoMirror)
        for (icon in listOf(OrbitIcons.Calendar, OrbitIcons.Envelope,
            OrbitIcons.Flag, OrbitIcons.Checklist, OrbitIcons.Book)) {
            assertEquals(24.dp, icon.defaultWidth)
            assertEquals(24.dp, icon.defaultHeight)
        }
    }
}
