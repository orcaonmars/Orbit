package com.hydrogen.ai.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ui.atLargeType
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
class DesktopStepReviewFreshnessTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aChangedStepHidesTheOldHeadingAndKeepsOnlyTheReturnPath() {
        val step = DeskStep(
            id = "step_1", kind = "run_command", status = "pending", title = "Earlier demo step",
            command = "Fixture command", diff = null, diffTruncated = false, risks = emptyList(),
            output = null, exitCode = null
        )
        val task = DeskTask(
            DeskSummary("task_1", "Demo task", "Demo", "act", "waiting", 1), seq = 1L,
            messages = emptyList(), steps = listOf(step), todos = emptyList(), planReady = false
        )
        val current = mutableStateOf(task)
        val open = mutableStateOf(true)
        var decisions = 0
        val warning = "This step changed. Go back to the task and review the new version."
        compose.atLargeType {
            if (open.value) DeskReviewPanel(
                DeskReview(task.summary.id, step), current.value, busy = false,
                dismiss = { open.value = false }, decide = { _, _, _ -> decisions++ }
            )
        }
        compose.onNodeWithText(step.title).assertIsDisplayed()
        compose.onNodeWithText("Approve step").assertIsEnabled()
        compose.onNodeWithText(warning).assertDoesNotExist()

        compose.runOnIdle {
            current.value = task.copy(seq = 2L, steps = listOf(step.copy(title = "Current demo step")))
        }
        compose.onNodeWithText(warning).assertIsDisplayed()
        compose.onNodeWithText(step.title).assertDoesNotExist()
        compose.onNodeWithText("Demo  /  run command").assertDoesNotExist()
        compose.onNodeWithText("Approve step").assertDoesNotExist()
        compose.onNodeWithText("Reject").assertDoesNotExist()
        compose.onNodeWithContentDescription("Return to task").assertIsEnabled().performClick()
        compose.onNodeWithText(warning).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, decisions) }
    }
}
