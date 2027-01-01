package com.hydrogen.ai.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.createNamedComposeRule
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DeskSettingsLayoutTest {
    @get:Rule val compose = createNamedComposeRule()
    private val valid = mutableStateOf(true)
    private val answers = mutableListOf<Pair<Boolean, Boolean>>()
    private var closed = 0

    private fun show(json: String) {
        val proposal = Json.parseToJsonElement(json).settingsProposal()!!
        compose.atLargeType { DeskSettingsPage(proposal, valid.value, true, { closed++ }) { yes, risk -> answers.add(yes to risk) } }
    }
    private fun fits(label: String) =
        compose.onNodeWithText(label, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()

    @Test fun showsBothValuesAndWhatTheyAllowAndNeedsASecondYes() {
        show(SETTINGS_REPLY)
        fits("Apply these 2 changes?")
        fits("Now: Paper")
        fits("Becomes: Night")
        fits("Now: Off")
        fits("Becomes: 1. Writing: gpt-5.5\n2. Reader: local/reader-7b, on the PC")
        fits("High risk")
        fits("A model you add here can cost money. Your PC shows what it sends and asks before each switch.")
        fits("Why: You asked for a backup model")
        compose.onNodeWithText("Approve").assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertIsNotEnabled()
        compose.onNodeWithText("I read what this change allows").performScrollTo().assertIsOff().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Approve").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(true to true), answers) }
    }

    @Test fun neverSaysThatThePcAsksWhenItSwitchesByItself() {
        show(SETTINGS_ALONE)
        fits("Apply these 2 changes?")
        fits("Stays: On")
        fits("Now: No paid models")
        fits("Becomes: $2.50")
        fits("Your PC switches to these models without asking.")
        fits("Replies after a switch can cost up to $2.50 a day. The last one can go over.")
        compose.onAllNodesWithText("A model you add here can cost money. Your PC shows what it sends and asks before each switch.").assertCountEquals(0)
        compose.onNodeWithText("Approve").assertIsNotEnabled()
    }

    @Test fun saysWhenMoreOfAChatGoesAlongWithoutAQuestion() {
        show(SETTINGS_CARRY)
        fits("Becomes: Full: all chat text")
        fits("More of each chat goes to the next provider without a question.")
        compose.onNodeWithText("Approve").assertIsNotEnabled()
    }

    @Test fun sendingLessOfAChatAllowsNothingNew() {
        show(SETTINGS_CARRY.replace("\"light\",\"after\":\"full\"", "\"full\",\"after\":\"light\""))
        fits("Becomes: Light: summary and last 4 turns")
        compose.onAllNodesWithText("More of each chat goes to the next provider without a question.").assertCountEquals(0)
    }

    @Test fun showsListsNumbersAndEmptyValuesInWords() {
        show(SETTINGS_MORE)
        fits("Now: No entries")
        fits("Becomes: \n• git push *\n• npm publish")
        fits("Now: 2")
        fits("Now: Default")
        fits("Becomes: 15 px")
        fits("Now: None")
        fits("More tasks at once can use your paid models faster.")
    }

    @Test fun aSmallChangeTakesOnePressAndBackDecidesNothing() {
        show(SETTINGS_LOW)
        fits("Becomes: 110%")
        fits("Low risk")
        compose.onNodeWithContentDescription("Back, decide later").performClick()
        compose.runOnIdle { assertEquals(1, closed); assertEquals(0, answers.size) }
        compose.onNodeWithText("Approve").performClick()
        compose.runOnIdle { assertEquals(listOf(true to false), answers) }
    }

    @Test fun aChangeForThePcOffersOnlyDecline() {
        show(SETTINGS_REPLY.replace("\"theme\"", "\"somethingNew\""))
        fits("Approve this change on your PC. You can decline it here.")
        compose.onAllNodesWithText("Approve").assertCountEquals(0)
        compose.onNodeWithText("Decline").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf(false to false), answers) }
    }

    @Test fun aChangeThatIsGoneTakesNoAnswer() {
        show(SETTINGS_LOW)
        compose.runOnIdle { valid.value = false }
        fits("This settings change is no longer waiting. Ask again on your PC.")
        compose.onAllNodesWithText("Approve").assertCountEquals(0)
        compose.onAllNodesWithText("Decline").assertCountEquals(0)
    }
}
