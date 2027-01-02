package com.hydrogen.ai.desktop

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One question from the PC on a small phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp-xhdpi")
class DeskApprovalLooksTest {
    @get:Rule val compose = createNamedComposeRule()

    private val command = DeskStep("s1", "run_command", "pending", "Remove the old build", "rm -rf build", null, false,
        listOf("Deletes files"), null, null)
    private val edit = DeskStep("s2", "edit_file", "pending", "src/clock.ts", null,
        "--- a/src/clock.ts\n+++ b/src/clock.ts\n@@ -1,3 +1,3 @@\n export const zone = 'UTC';\n-export const hours = 12;\n+export const hours = 24;\n" +
            (1..40).joinToString("\n") { " // line $it" }, false, emptyList(), null, null)
    private val answers = mutableListOf<Triple<Boolean, Boolean, String>>()
    private var left = 0
    private var textScale = 0f

    private fun show(step: DeskStep, dark: Boolean = true, scale: Float = 1f) {
        // The system's setting, since a dialog takes its text size from its own window.
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                DeskStepPanel(step, valid = true, heading = "Pagoda Desktop", about = "clock-app", busy = false, withNote = true,
                    dismiss = { left++ }) { yes, risk, note -> answers += Triple(yes, risk, note) }
                val density = LocalDensity.current
                SideEffect { textScale = density.fontScale }
            }
        }
    }

    private fun keep(name: String) {
        compose.waitForIdle()
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "approval").apply { mkdirs() } } ?: return
        val view = (compose.onNode(isDialog()).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun question(step: DeskStep, dark: Boolean, scale: Float, name: String, yes: String, no: String) {
        show(step, dark, scale)
        keep(name)
        assertEquals(scale, textScale)
        for (label in listOf(yes, no)) compose.onNodeWithText(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test fun commandDark() = question(command, true, 1f, "command-dark-100", "Run once", "Don't run")
    @Test fun commandLight() = question(command, false, 1f, "command-light-100", "Run once", "Don't run")
    @Test fun commandAtLargeType() = question(command, true, 1.3f, "command-dark-130", "Run once", "Don't run")
    @Test fun commandAtTheLargestType() = question(command, true, 2f, "command-dark-200", "Run once", "Don't run")
    @Test fun aLongDiffLeavesTheAnswersInReach() = question(edit, true, 1f, "edit-dark-100", "Edit once", "Don't edit")
    @Test fun aLongDiffLeavesTheAnswersInReachInLight() = question(edit, false, 1f, "edit-light-100", "Edit once", "Don't edit")

    @Test fun aRiskyCommandSaysItLastsAndAsksTwice() {
        show(command)
        compose.onNodeWithText("Can't be undone", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Run once").performClick()
        compose.runOnIdle { assertTrue(answers.isEmpty()) }
        compose.onAllNodesWithText("Run once").onLast().performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(true, true, "")), answers) }
    }

    @Test fun anEditNeedsOneYes() {
        show(edit)
        compose.onNodeWithText("Can't be undone", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Edit once").performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(true, false, "")), answers) }
    }

    @Test fun aNoCanSayWhatToDoInstead() {
        show(edit)
        compose.onNodeWithText("Don't edit").performClick()
        compose.onNodeWithText("Tell Pagoda what to do instead (optional)").assertIsDisplayed()
        compose.onNodeWithText("Tell Pagoda what to do instead (optional)").performTextInput("Use a setting")
        compose.onNodeWithText("Don't edit").performClick()
        compose.runOnIdle { assertEquals(listOf(Triple(false, false, "Use a setting")), answers) }
    }

    @Test fun backDecidesNothing() {
        show(command)
        compose.onNodeWithContentDescription("Back, decide later").performClick()
        compose.runOnIdle { assertEquals(1, left); assertTrue(answers.isEmpty()) }
    }

    @Test fun whatCannotBeShownWholeOffersNoYes() {
        show(edit.copy(diffTruncated = true))
        compose.onNodeWithText("Edit once").assertDoesNotExist()
        compose.onNodeWithText("Don't edit").assertIsDisplayed()
    }

    @Test fun anAnswerLeavesALine() {
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                    Column { DeskReceipts(listOf(DeskReceipt.of(edit, true), DeskReceipt.of(command, false))) }
                }
            }
        }
        compose.onNodeWithText("Allowed once: src/clock.ts").assertIsDisplayed()
        compose.onNodeWithText("Not allowed: rm -rf build").assertIsDisplayed()
    }
}
