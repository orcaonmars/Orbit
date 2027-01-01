package com.hydrogen.ai.ui.components

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ui.createNamedComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** #168: render the dialog and press its buttons, instead of reading its source. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class OrbitDialogBehaviorTest {
    @get:Rule val compose = createNamedComposeRule()

    private var confirms = 0
    private var dismisses = 0
    private var hooks = 0
    private val events = mutableListOf<String>()

    private fun show(visible: Boolean = true, dismissLabel: String? = "Cancel") {
        compose.setContent {
            var open by androidx.compose.runtime.remember { mutableStateOf(visible) }
            OrbitDialog(
                visible = open,
                title = "Delete chat?",
                message = "This can't be undone.",
                onConfirm = { confirms++; events += "confirm"; open = false },
                onDismiss = { dismisses++; events += "dismiss"; open = false },
                confirmLabel = "Delete",
                dismissLabel = dismissLabel,
                destructive = true,
                onDismissRequest = { hooks++; events += "hook" }
            )
        }
    }

    @Test fun confirmFiresOnlyConfirmOnce() {
        show()
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle {
            assertEquals(1, confirms)
            assertEquals(0, dismisses)
            assertEquals(0, hooks)
        }
        compose.onNodeWithText("Delete chat?").assertDoesNotExist()
    }

    @Test fun cancelDismissesWithoutSubmitting() {
        show()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(0, confirms)
            assertEquals(1, dismisses)
            assertEquals(0, hooks)
        }
        compose.onNodeWithText("Delete chat?").assertDoesNotExist()
    }

    @Test fun backRunsTheHookThenDismissesOnceWithoutSubmitting() {
        show()
        compose.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertEquals(listOf("hook", "dismiss"), events)
            assertEquals(0, confirms)
        }
    }

    @Test fun aHiddenDialogShowsNothing() {
        show(visible = false)
        compose.onNodeWithText("Delete chat?").assertDoesNotExist()
    }

    @Test fun aFormKeepsItsButtonsApartAndAnOffButtonDoesNothing() {
        compose.setContent {
            OrbitDialog(
                title = "Chat instructions", onDismiss = { events += "dismiss" },
                confirm = OrbitDialogAction("Save", enabled = false) { events += "save" },
                dismiss = OrbitDialogAction("Cancel") { events += "cancel" },
                extra = OrbitDialogAction("Clear") { events += "clear" }
            ) { androidx.compose.material3.Text("The form") }
        }
        compose.onNodeWithText("The form").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled().performClick()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(listOf("clear", "cancel", "dismiss"), events) }
    }

    @Test fun aSingleActionDialogHasNoCancel() {
        show(dismissLabel = null)
        compose.onNodeWithText("Delete chat?").assertExists()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }
}
