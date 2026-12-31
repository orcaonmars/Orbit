package com.hydrogen.ai.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.model.offline.ModelPriority
import com.hydrogen.ai.model.offline.PhoneModelRating
import com.hydrogen.ai.model.offline.PhoneWordSpeed
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
}
