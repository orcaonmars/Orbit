package com.hydrogen.ai.ui

import org.robolectric.annotation.GraphicsMode
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

internal fun ComposeContentTestRule.atLargeType(content: @Composable () -> Unit) {
    // Dialogs and sheets create their own windows and read the platform font size again.
    RuntimeEnvironment.setFontScale(2f)
    setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
            HydrogenAITheme(darkTheme = true) { content() }
        }
    }
}

/** Assert on the layout engine as well as the semantics tree; truncated text retains its full semantics. */
internal fun SemanticsNodeInteraction.assertTextFits() {
    val results = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
    assertTrue("No measured text", results.isNotEmpty())
    results.forEach { result ->
        assertEquals("Expected twice the default text size", 2f, result.layoutInput.density.fontScale, 0f)
        assertFalse(
            "Clipped ${result.layoutInput.text}: ${result.size}, paragraph ${result.multiParagraph.width} x " +
                "${result.multiParagraph.height}, ${result.lineCount} lines, ${result.layoutInput.constraints}",
            result.hasVisualOverflow
        )
        for (line in 0 until result.lineCount) assertFalse("Ellipsized line", result.isLineEllipsized(line))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class SmallScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun longRowAndButtonWrapAndStillExposeTheirActions() {
        var opened = 0
        val label = "Review desktop connections"
        val detail = "Choose where to send your messages. Each chat keeps the model you picked."
        val value = "Home workstation upstairs"
        val action = "Open connection settings"
        compose.atLargeType {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                OrbitListRow(label, { opened++ }, subtitle = detail, leadingIcon = OrbitIcons.Computer,
                    selected = true, showChevron = true, trailingText = value)
                OrbitButton(action, { opened++ })
            }
        }
        listOf(label, detail, value, action).forEach {
            compose.onNodeWithText(it, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
        }
        compose.onNodeWithText(label).assertIsSelected().assertHasClickAction().performScrollTo().performClick()
        compose.onNodeWithText(action).assertHeightIsAtLeast(48.dp).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, opened) }
    }
}
