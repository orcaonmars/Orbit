package com.hydrogen.ai.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.offline.ModelPriority
import com.hydrogen.ai.model.offline.PhoneModelRating
import com.hydrogen.ai.model.offline.PhoneWordSpeed
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp")
class PhoneModelRatingComponentsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun measuredAndEstimatedSpeedsAreNamedOnTheirOwnNodeAndQualityStaysSeparate() {
        var measured by mutableStateOf(false)
        compose.setContent {
            HydrogenAITheme { PhoneModelRatingLines(PhoneModelRating(PhoneWordSpeed(14.1, measured), 4)) }
        }
        compose.onNode(hasText("Speed: Fast, about 14 words/s") and hasText("Estimate")).assertIsDisplayed()
        compose.onNodeWithText("Measured on this phone").assertDoesNotExist()
        compose.runOnIdle { measured = true }
        compose.onNode(hasText("Speed: Fast, 14 words/s") and hasText("Measured on this phone")).assertIsDisplayed()
        compose.onNodeWithText("Estimate").assertDoesNotExist()
        compose.onNodeWithText("Quality: 4/5 (estimated)").assertIsDisplayed()
        compose.onAllNodes(hasText("Quality:", substring = true) and hasText("Measured on this phone")).assertCountEquals(0)
    }

    @Test fun missingMetadataDoesNotInventRatingsOrRecommendAnUnfitModel() {
        compose.setContent {
            HydrogenAITheme { Column {
                PhoneModelRecommendation(null, ModelPriority.QUALITY)
                PhoneModelRatingLines(PhoneModelRating(null, null))
            } }
        }
        compose.onNodeWithText("No model to recommend for this phone right now.").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Speed: Not enough model details").assertIsDisplayed()
        compose.onNodeWithText("Quality: Not enough model details").assertIsDisplayed()
        compose.onNodeWithText("Measured on this phone").assertDoesNotExist()
        compose.onNodeWithText("Estimate").assertDoesNotExist()
    }

    @Test fun prioritiesAnnounceTheirSelectionAndOnlyTightOptionsGiveAnExplicitMemoryWarning() {
        compose.setContent {
            var priority by remember { mutableStateOf(ModelPriority.BALANCED) }
            HydrogenAITheme { Column {
                PhoneModelPriorityChooser(priority, { priority = it })
                PhoneModelRecommendation("Fixture", priority, tight = true)
            } }
        }
        compose.onNodeWithText("Balanced").assertIsSelected()
        compose.onNodeWithText("Recommended: Fixture").assertIsDisplayed()
        compose.onNodeWithText("Memory is tight for every option that fits. This one balances speed and quality.").assertIsDisplayed()
        compose.onNodeWithText("Fastest").performClick().assertIsSelected()
        compose.onNodeWithText("Balanced").assertIsNotSelected()
        compose.onNodeWithText("Memory is tight for every option that fits. This one favors speed.").assertIsDisplayed()
        compose.onNodeWithText("Best quality").performClick().assertIsSelected()
        compose.onNodeWithText("Memory is tight for every option that fits. This one favors quality.").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp")
    fun slowerThanOneWordPerSecondStaysNonzeroAndLocalized() {
        compose.setContent {
            HydrogenAITheme { Column {
                PhoneModelRecommendation("Fixture", ModelPriority.FASTEST)
                PhoneModelRatingLines(PhoneModelRating(PhoneWordSpeed(0.03, true), 2))
            } }
        }
        compose.onNodeWithText("推荐：Fixture").assertIsDisplayed()
        compose.onNodeWithText("这是在这台手机上能流畅运行的模型中最快的。").assertIsDisplayed()
        compose.onNode(hasText("速度：慢，每秒不到 0.1 个词") and hasText("本机实测")).assertIsDisplayed()
        compose.onNodeWithText("质量：2/5（预估）").assertIsDisplayed()
    }

    @Test fun repeatedSpeedActionsNameTheirModelForTalkBack() {
        var model: String? = null
        compose.setContent {
            HydrogenAITheme { Column {
                PhoneModelSpeedTestAction(false, { model = "First" }, modelName = "First")
                PhoneModelSpeedTestAction(false, { model = "Second" }, modelName = "Second")
            } }
        }
        compose.onNodeWithContentDescription("Test speed: Second").performClick()
        compose.runOnIdle { assertEquals("Second", model) }
    }

    @Test fun aRunningSpeedCheckCannotBeStartedTwice() {
        var starts = 0
        compose.setContent {
            var running by remember { mutableStateOf(false) }
            HydrogenAITheme { PhoneModelSpeedTestAction(running, { starts++; running = true }) }
        }
        compose.onNodeWithText("Test speed").performClick()
        compose.onNodeWithText("Testing speed").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, starts) }
    }

    @Test fun recommendationUpdatesInOnePoliteAnnouncement() {
        compose.setContent {
            var priority by remember { mutableStateOf(ModelPriority.BALANCED) }
            HydrogenAITheme { Column {
                PhoneModelPriorityChooser(priority, { priority = it })
                val name = if (priority == ModelPriority.FASTEST) "Quick" else "Steady"
                PhoneModelRecommendation(name, priority)
            } }
        }
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNode(hasText("Recommended: Steady") and hasText(
            "Best balance of speed and quality among models that run well on this phone."
        )).assert(polite)
        compose.onNodeWithText("Fastest").performClick().assertIsSelected()
        compose.onNode(hasText("Recommended: Quick") and hasText(
            "Fastest model that runs well on this phone."
        )).assert(polite)
    }

    @Test fun ratesNearBandBoundariesRetainEnoughPrecision() {
        // Both formerly rounded up to the next band even though the actual rate was below it.
        compose.setContent {
            HydrogenAITheme { Column {
                PhoneModelRatingLines(PhoneModelRating(PhoneWordSpeed(1.95, true), 1))
                PhoneModelRatingLines(PhoneModelRating(PhoneWordSpeed(7.95, false), 3))
            } }
        }
        compose.onNode(hasText("Speed: Slow, 1.95 words/s") and hasText("Measured on this phone")).assertIsDisplayed()
        compose.onNode(hasText("Speed: Steady, about 7.95 words/s") and hasText("Estimate")).assertIsDisplayed()
        assertEquals("7.99", formatPhoneWordsPerSecond(PhoneWordSpeed(7.999, true), Locale.US))
        assertEquals("8", formatPhoneWordsPerSecond(PhoneWordSpeed(8.0, true), Locale.US))
        assertEquals("1,95", formatPhoneWordsPerSecond(PhoneWordSpeed(1.95, true), Locale.GERMANY))
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h640dp")
    fun priorityChooserWrapsWithoutClippingOrOverlappingAtDoubleFontScale() = checkLargeFontChooser()

    @Test @Config(qualifiers = "en-rUS-w320dp-h640dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun priorityChooserAlsoFitsWithNativeTextMeasurement() = checkLargeFontChooser()

    private fun checkLargeFontChooser() {
        // Make wrapping inevitable even with the test runner's font metrics: three 48 dp targets plus
        // the row gaps cannot fit in 144 dp. Still exercise real layout and text at twice normal size.
        val narrow = 144.dp
        val chooserTag = "narrow-phone-priority-chooser"
        compose.setContent {
            var priority by remember { mutableStateOf(ModelPriority.BALANCED) }
            HydrogenAITheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    PhoneModelPriorityChooser(priority, { priority = it }, Modifier.width(narrow).testTag(chooserTag))
                }
            }
        }
        compose.onNodeWithTag(chooserTag).assertWidthIsEqualTo(narrow)
        val labels = listOf("Fastest", "Balanced", "Best quality")
        val bounds = labels.map { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
                .fetchSemanticsNode().boundsInRoot
        }
        assertTrue("Choices must be able to wrap across rows", bounds.map { it.top }.distinct().size > 1)
        for (i in bounds.indices) for (j in i + 1 until bounds.size) {
            val a = bounds[i]
            val b = bounds[j]
            assertTrue("Choice targets must not overlap", a.right <= b.left || b.right <= a.left ||
                a.bottom <= b.top || b.bottom <= a.top)
        }
        fun assertChoiceTextFits(label: String) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.size)
            assertEquals("Layout must actually use double font scale", 2f, layouts.single().layoutInput.density.fontScale, 0f)
            val layout = layouts.single()
            assertFalse("Large choice label must not be clipped: $label, size=${layout.size}, " +
                "constraints=${layout.layoutInput.constraints}, lines=${layout.lineCount}, " +
                "widthOverflow=${layout.didOverflowWidth}, heightOverflow=${layout.didOverflowHeight}",
                layout.hasVisualOverflow)
        }
        for (label in labels) {
            assertChoiceTextFits(label)
            compose.onNodeWithText(label).performClick().assertIsSelected()
            assertChoiceTextFits(label)
        }
    }

}
