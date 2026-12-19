package com.hydrogen.ai.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFile
import com.hydrogen.ai.model.Projects
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ProjectPriorityLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val files = listOf(
        ProjectFile("a", "notes.txt", "x".repeat(Projects.FILES_BUDGET_CHARS - 4)),
        ProjectFile("b", "notes.txt", "BETAextra"),
        ProjectFile("c", "notes.txt", "CHARLIE")
    )
    private val project = mutableStateOf(Project("p", "Reading", files = files))

    private fun open() {
        val importer = DocumentImporter(LocalAttachmentStorage(RuntimeEnvironment.getApplication().cacheDir))
        compose.atLargeType {
            ProjectSheet(
                project = project.value, chatCount = 0, importer = importer,
                onCreate = { _, _ -> error("Unexpected create") },
                onSave = { _, _, _ -> error("Unexpected edit") },
                onAddFile = { _, _, _, _ -> error("Unexpected import") },
                onRemoveFile = { _, _ -> error("Unexpected removal") },
                onMoveFile = { id, file, move ->
                    assertEquals(project.value.id, id)
                    project.value = Projects.moveFile(project.value, file, move, 12)
                },
                onDelete = { error("Unexpected delete") }, onDismiss = {}
            )
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun keyboardAndTouchMovesFollowTheSameFileAndUpdateWhichTextFits() {
        open()
        compose.onNodeWithContentDescription("Move notes.txt up, file 1 of 3").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move notes.txt down, file 3 of 3").assertIsNotEnabled()
        val up = compose.onNodeWithContentDescription("Move notes.txt up, file 3 of 3")
            .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        // A modal sheet owns a separate window. Leave touch mode there, not on the host activity.
        compose.runOnIdle { ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch() }
        up.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        up.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(listOf("a", "c", "b"), project.value.files.map { it.id }) }
        compose.onNodeWithContentDescription("Move notes.txt up, file 2 of 3").assertIsFocused()
        compose.onNodeWithText("4 of 7 characters used", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithContentDescription("Move notes.txt up, file 2 of 3")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("c", "a", "b"), project.value.files.map { it.id }) }
        compose.onNodeWithText("7 characters used", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("File name only, no text").assert(hasStateDescription("File 3 of 3"))
            .performScrollTo().performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("BETAextra"))
        compose.onNodeWithText("BETAextra").assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Included without web search").assertDoesNotExist()
    }

    @Test fun dialogSeparatesExactIncludedPrefixFromTheRest() {
        open()
        compose.onNodeWithText("4 of 9 characters used").performScrollTo().performClick()
        val preview = compose.onNode(hasScrollToIndexAction())
        for (label in listOf("Included without web search", "BETA", "Text left out", "extra")) {
            preview.performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertIsDisplayed().assertTextFits()
        }
    }

    @Test fun emptyAndSingleFileProjectsHaveNoDeadReorderActions() {
        project.value = project.value.copy(files = emptyList())
        open()
        compose.onNodeWithText("Add notes, specs or reference files. Orbit reads their text: text and code files, PDFs and Word files.").performScrollTo().assertTextFits()
        compose.runOnIdle { project.value = project.value.copy(files = listOf(files.last().copy(name = "a".repeat(116) + ".txt"))) }
        compose.onNodeWithText(project.value.files.single().name, useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithContentDescription("Move ", substring = true).assertDoesNotExist()
    }
}
