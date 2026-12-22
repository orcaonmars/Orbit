package com.hydrogen.ai.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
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
class DesktopPlanReviewLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aChangedTaskExplainsWhyPlanConfirmationIsDisabled() = verifyReview(
        original = "Orbit Desktop switches to Act in Demo, with your desktop permissions. Steps that need review wait for your OK.",
        changed = "This task changed. Review its latest status.",
        act = "Switch to Act", cancel = "Cancel"
    )

    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    @Test fun aChangedTaskUsesTheExistingChineseNotice() = verifyReview(
        original = "Orbit Desktop 将在 Demo 中切换到执行模式，使用电脑上的权限。需要审核的步骤仍须你确认后才会运行。",
        changed = "任务已更改。请查看最新状态。",
        act = "切换到执行模式", cancel = "取消"
    )

    private fun verifyReview(original: String, changed: String, act: String, cancel: String) {
        val proposal = DeskTask(
            DeskSummary("ordinary-task", "Fixture plan", "Demo", "plan", "idle", 0), seq = 1L,
            messages = emptyList(), steps = emptyList(), todos = emptyList(), planReady = true, planRevision = "plan_1"
        )
        val current = mutableStateOf(proposal)
        val busy = mutableStateOf(false)
        val open = mutableStateOf(true)
        var confirmations = 0
        compose.atLargeType {
            if (open.value) DeskPlanReviewDialog(
                proposal, current.value, busy.value, dismiss = { open.value = false }, confirm = { confirmations++ }
            )
        }
        compose.onNodeWithText(original).assertExists()
        compose.onNodeWithText(changed).assertDoesNotExist()
        compose.onNodeWithText(act).assertIsEnabled()

        compose.runOnIdle { busy.value = true }
        compose.onNodeWithText(act).assertIsNotEnabled()
        compose.onNodeWithText(changed).assertDoesNotExist()

        compose.runOnIdle {
            current.value = proposal.copy(seq = 2L, planRevision = "plan_2")
            busy.value = false
        }
        compose.onNodeWithText(original).assertDoesNotExist()
        compose.onNodeWithText(changed).assertIsDisplayed()
        compose.onNodeWithText(act).assertIsNotEnabled()
        compose.onNodeWithText(cancel).assertIsEnabled().performClick()
        compose.onNodeWithText(changed).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, confirmations) }
    }
}
