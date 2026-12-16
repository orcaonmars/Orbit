package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DraftPhotoInspectorTest {
    @get:Rule val compose = createComposeRule()
    // Deliberately invert the IDs. A photo number is its position, not a filename or an ID.
    private val photos = (500 downTo 1).map {
        AttachmentManifestItem("id-$it", "receipt.png", "image/png", 32, "")
    }
    private val draft = mutableStateOf(photos)
    private val sending = mutableStateOf(false)
    private val removed = mutableListOf<String>()

    private fun preview(label: String): SemanticsNodeInteraction {
        val unavailable = "Preview unavailable for $label"
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription(unavailable).fetchSemanticsNodes().size == 1
        }
        return compose.onNodeWithContentDescription(unavailable)
    }

    @Composable
    private fun Draft() {
        Box(Modifier.fillMaxWidth().height(320.dp)) {
            ComposerBar(
                maxImagesPerRequest = 8, draftText = "Choose one", stagedAttachments = draft.value,
                isSending = sending.value, onDraftChange = {}, onPickImages = {}, onTakePhoto = null,
                onPickFile = {}, voiceAvailable = false, onVoiceInput = {},
                composerFocus = remember { FocusRequester() },
                onRemoveAttachment = { id ->
                    removed.add(id)
                    draft.value = draft.value.filterNot { it.id == id }
                },
                onClearAttachments = { error("Must not clear the tray") },
                onSend = { error("Review must not send") }, onCancelSend = {}
            )
        }
    }

    @Test fun jumpAndRemoveUseTheReviewedIdentityNotTheOpenerOrTheFilename() {
        compose.atLargeType { Draft() }
        val first = preview("photo 1 of 500, receipt.png")
        val remove = compose.onNodeWithContentDescription("Remove photo 1 of 500, receipt.png")
        // The composer starts at its send row. Scroll the outer viewport, not the horizontal thumbnail list.
        val viewport = compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                hasAnyDescendant(hasText("Clear all"))
        )
        val vertical = viewport.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        viewport.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, vertical.maxValue()) }
        first.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        remove.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        assertTrue(first.fetchSemanticsNode().boundsInRoot.right <= remove.fetchSemanticsNode().boundsInRoot.left)
        first.performClick()
        compose.onNodeWithText("Go to…").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("237")
        compose.onNodeWithText("View photo").performScrollTo().performClick()
        compose.onNodeWithText("Photo 237 of 500").assertIsDisplayed().assertTextFits()
        compose.runOnIdle { assertTrue(removed.isEmpty()) }
        compose.onNodeWithText("Remove from draft", useUnmergedTree = true).assertTextFits()
        compose.onNodeWithText("Remove from draft").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Photo 237 of 500").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(photos[236].id), removed)
            assertEquals(photos.filterIndexed { index, _ -> index != 236 }, draft.value)
        }
        compose.onNodeWithContentDescription("Remove photo 1 of 499, receipt.png").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(photos[236].id, photos.first().id), removed) }
    }

    @Test fun sendingOrReplacingTheBatchRevokesRemoval() {
        draft.value = photos.take(1)
        compose.atLargeType {
            // The active Stop indicator otherwise keeps the test clock advancing.
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) { Draft() }
        }
        preview("receipt.png").performScrollTo().performClick()
        compose.onNodeWithText("Remove from draft").assertExists()
        compose.runOnIdle { sending.value = true }
        compose.onNodeWithText("Remove from draft").assertDoesNotExist()
        compose.runOnIdle { draft.value = photos.takeLast(1) }
        compose.onNodeWithText("Photo 1 of 1").assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove receipt.png").assertIsNotEnabled()
        compose.runOnIdle { assertTrue(removed.isEmpty()) }
    }

    @Test fun malformedDuplicateIdsDoNotOfferToRemoveMultiplePhotosAtOnce() {
        draft.value = listOf(photos.first(), photos.first())
        compose.atLargeType { Draft() }
        compose.onNodeWithContentDescription("Remove photo 1 of 2, receipt.png").assertIsNotEnabled()
        preview("photo 1 of 2, receipt.png")
            .performScrollTo().performClick()
        compose.onNodeWithText("Photo 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("Remove from draft").assertDoesNotExist()
    }
}
