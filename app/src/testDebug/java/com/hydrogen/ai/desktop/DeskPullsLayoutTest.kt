package com.hydrogen.ai.desktop

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
class DeskPullsLayoutTest {
    @get:Rule val compose = createNamedComposeRule()
    private var closed = 0
    private var allowed = 0
    private var opened = 0

    private fun page(list: String, json: String) {
        val review = Json.parseToJsonElement(json).pullReview(Json.parseToJsonElement(list).pulls().works.single())
        compose.atLargeType { DeskPullPage(review, true, null, { closed++ }) { allowed++ } }
    }
    private fun card(list: String) {
        val pulls = Json.parseToJsonElement(list).pulls()
        compose.atLargeType { DeskPullCard(pulls.works.single(), pulls.mayAllow, true) { opened++ } }
    }
    private fun fits(label: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(label))
        compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed().assertTextFits()
    }

    @Test fun aPushShowsEveryLineAndNeedsASecondYes() {
        page(PULLS_FIX, PULL_PUSH.replace("\"review\"", "\"touched\":[\"test.yml\"],\"conflicts\":[\"a.md\"],\"review\""))
        fits("#12 Add a receipt")
        fits("Files changed: 1. Into receipt, aaaaaaaaaaaa → bbbbbbbbbbbb")
        fits("Solves conflicts with main in:")
        fits("test.yml")
        fits("-wrong")
        fits("+right")
        fits("Push this change")
        compose.onNodeWithText("Push this change").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(0, allowed) }
        compose.onNodeWithText("Push to receipt?").assertIsDisplayed()
        compose.onNodeWithText("Push").performClick()
        compose.runOnIdle { assertEquals(1, allowed) }
    }

    @Test fun aMergeSaysWhatGoesWhereAndWhatIsDeleted() {
        page(PULLS_LIST, PULL_MERGE.replace("\"passed\"", "\"none\",\"deletes\":true"))
        fits("Merges print into main, commit cccccccccccc")
        fits("Merged as one commit")
        fits("This pull request has no checks, so nothing tested it.")
        fits("GitHub deletes the branch print after the merge.")
        fits("Merge this pull request")
        compose.onNodeWithText("Merge this pull request").performClick()
        compose.onNodeWithText("Merge #13 into main?").assertIsDisplayed()
        compose.onNodeWithText("Merge").performClick()
        compose.runOnIdle { assertEquals(1, allowed) }
    }

    @Test fun whatCanNotBeShownIsLeftToThePcAndBackDecidesNothing() {
        page(PULLS_FIX, PULL_PUSH.replace(Regex(",\"patch\":\"[^\"]*\""), ""))
        fits("This file can’t be shown here. Review it on your PC.")
        fits("Part of this can’t be shown or allowed here. Finish it on your PC.")
        compose.onAllNodesWithText("Push this change").assertCountEquals(0)
        compose.onNodeWithContentDescription("Back, decide later").performClick()
        compose.runOnIdle { assertEquals(listOf(1, 0), listOf(closed, allowed)) }
    }

    @Test fun aCardOpensItsQuestion() {
        card(PULLS_LIST)
        compose.onNodeWithText("#13 Print a receipt").assertIsDisplayed()
        compose.onNodeWithText("2 of 2 in this list").assertIsDisplayed()
        compose.onNodeWithText("Review the merge").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun aCardWithoutPermissionSaysWhereToAnswer() {
        card(PULLS_FIX.replace("\"mayAllow\":true,", ""))
        compose.onNodeWithText("Attempt 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("This waits for you on the PC.", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("Review the change").assertCountEquals(0)
    }
}
