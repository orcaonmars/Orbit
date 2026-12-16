package com.hydrogen.ai.ui

import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source contract for OrbitMenu disabled state and shared theme tokens. */
class OrbitMenuTest {
    private val source = String(
        Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/OrbitMenu.kt")),
        Charsets.UTF_8
    )

    @Test fun disabledMenuItemsUseFaintTokenInsteadOfUnconditionalTextColor() {
        assertTrue(source.contains("val textColor = if (enabled) colors.text else colors.faint"))
        assertTrue(source.contains("disabledTextColor = colors.faint"))
        assertTrue(source.contains("disabledLeadingIconColor = colors.faint"))
        assertTrue(source.contains("disabledTrailingIconColor = colors.faint"))
        assertFalse(source.contains("LocalContentColor provides colors.text"))
    }

    @Test fun menuModifierOnlyConstrainsWidthAndAddsNoSecondScroller() {
        val menuCall = source.substringAfter("DropdownMenu(").substringBefore("content = content")
        assertTrue(menuCall.contains("modifier = modifier.widthIn(min = 220.dp).padding(horizontal = space.s).then(arrival),"))
        assertFalse(menuCall.contains("verticalScroll"))
    }
}
