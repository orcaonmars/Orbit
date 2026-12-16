package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class PhotoInspectorTest {
    @get:Rule val compose = createComposeRule()

    private val root get() = File(RuntimeEnvironment.getApplication().filesDir, "hydrogen_attachments").apply { mkdirs() }

    private fun photo(number: Int, uri: String = "") =
        AttachmentManifestItem("id-$number", "receipt.png", "image/png", 10, uri)

    private fun receipt(name: String, width: Int = 4096, height: Int = 512): File {
        val original = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(original)
            canvas.drawColor(Color.WHITE)
            canvas.drawRect(0f, 0f, width * .12f, height.toFloat(), Paint().apply { color = Color.RED })
            canvas.drawRect(width * .88f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.BLUE })
            val file = File(root, name)
            val format = if (name.endsWith(".jpg")) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
            file.outputStream().use { assertTrue(original.compress(format, 100, it)) }
            return file
        } finally {
            original.recycle()
        }
    }

    @Test fun duplicateNamesKeepTheirOriginalNumbersAndMissingCopiesDoNotBlockNavigation() {
        val file = receipt("237.png")
        val original = file.readBytes()
        // A full-frame decode of every copy would retain over 240 MiB. Only the selected frame is needed.
        val items = (1..500).map {
            val copy = File(root, "$it.png")
            if (it != 238 && it != 237) copy.writeBytes(original)
            photo(it, copy.toURI().toString())
        }
        val message = ChatMessage("message", "turn", MessageRole.USER, "", createdAtEpochMs = 0, attachments = items)
        compose.atLargeType { MessageAttachments(message) }
        compose.onAllNodesWithText("receipt.png")[0].assertIsDisplayed().performClick()
        compose.onNodeWithText("Photo 1 of 500").assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("Previous photo").assertIsNotEnabled()
        compose.onNodeWithText("Go to…").assertHeightIsAtLeast(48.dp).performClick()
        val number = compose.onNode(hasSetTextAction())
        for (bad in listOf("0", "501", "-3", "1.2", "9999999999999999999999")) {
            number.performTextReplacement(bad)
            compose.onNodeWithText("View photo").assertIsNotEnabled()
        }
        number.performTextReplacement("237")
        number.performImeAction()
        compose.onNodeWithText("Photo 237 of 500").assertIsDisplayed().assertTextFits()
        waitForPhoto(237)
        compose.onNodeWithText("Remove from draft").assertDoesNotExist()
        compose.onNodeWithContentDescription("Next photo").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Full photo 237").assertDoesNotExist()
        compose.onNodeWithText("Photo 238 of 500").assertIsDisplayed()
        val missing = "This photo isn’t available on this phone."
        compose.waitUntil(5_000) { compose.onAllNodesWithText(missing).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(missing).assertIsDisplayed().assertTextFits()
        compose.onNodeWithContentDescription("Previous photo").performClick()
        waitForPhoto(237)
        compose.onNodeWithText("Go to…").performClick()
        compose.onNodeWithContentDescription("Back to photo").performClick()
        compose.onNodeWithText("Photo 237 of 500").assertIsDisplayed()
        compose.onNodeWithText("Go to…").performClick()
        number.performTextReplacement("500")
        compose.onNodeWithText("View photo").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Next photo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close preview").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Photo 500 of 500").assertDoesNotExist()
        compose.onNodeWithText("500 photos").assertIsDisplayed()
        assertArrayEquals(original, file.readBytes())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun answerLinksOpenTheRightPrivateCopyAndCannotFollowTheSameNumberIntoAnotherChat() {
        val file = receipt("37.png", 128, 64)
        val batch = (1..214).map { photo(it, if (it == 37) file.toURI().toString() else "") }
        val question = ChatMessage("q", "turn", MessageRole.USER, "", 1, attachments = batch)
        val answer = ChatMessage("a", "turn", MessageRole.ASSISTANT, "See **photo 37**.", 2)
        val chat = Conversation("thread", "Photos", 1, 2, messages = listOf(question, answer))
        val active = mutableStateOf(chat)
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                ChatBodyContent(
                    modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(),
                    state = ChatUiState(isLoading = false, conversations = listOf(active.value),
                        activeConversationId = active.value.id, readiness = ProviderReadiness(configured = true)),
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {},
                    onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                    onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> },
                    onAskPcAction = { _, _ -> }
                )
            }
        }
        val text = compose.onNodeWithText("See photo 37.", useUnmergedTree = true)
        text.assertIsDisplayed().assertTextFits()
        val original = text.fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val stale = original.getLinkAnnotations(0, original.length).single().item as LinkAnnotation.Clickable
        text.performFirstLinkClick()
        compose.onNodeWithText("Photo 37 of 214").assertIsDisplayed().assertTextFits()
        waitForPhoto(37)
        compose.onNodeWithText("Remove from draft").assertDoesNotExist()
        // Even a branch with identical messages must not keep the old inspector open.
        compose.runOnIdle { active.value = chat.copy(id = "branch") }
        compose.onNodeWithText("Photo 37 of 214").assertDoesNotExist()
        // A delayed press from the old composition has no authority over this one.
        compose.runOnIdle { stale.linkInteractionListener!!.onClick(stale) }
        compose.onNodeWithText("Photo 37 of 214").assertDoesNotExist()
        compose.runOnIdle {
            active.value = active.value.copy(messages = listOf(question.copy(attachments = batch.reversed()), answer))
        }
        text.performFirstLinkClick()
        compose.onNodeWithText("Photo 37 of 214").assertIsDisplayed()
        val missing = "This photo isn’t available on this phone."
        compose.waitUntil(5_000) { compose.onAllNodesWithText(missing).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Full photo 37").assertDoesNotExist()
    }

    @Test fun backReturnsKeyboardFocusToTheOriginalPhoto() {
        lateinit var mode: InputModeManager
        val message = ChatMessage("message", "turn", MessageRole.USER, "", 0, attachments = listOf(photo(1)))
        compose.atLargeType {
            mode = LocalInputModeManager.current
            MessageAttachments(message)
        }
        compose.runOnIdle { mode.requestInputMode(InputMode.Keyboard) }
        val opener = compose.onNodeWithText("receipt.png")
        opener.performClick()
        compose.onNodeWithText("Photo 1 of 1").assertIsDisplayed()
        compose.onNodeWithText("Go to…").assertDoesNotExist()
        compose.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Photo 1 of 1").assertDoesNotExist()
        opener.assertIsFocused()
    }

    private fun waitForPhoto(number: Int) {
        val label = "Full photo $number"
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(label).assertIsDisplayed()
    }

    @Test fun landscapeReceiptShowsBothEdgesAndReadsOnlyItsPrivateCopy() {
        val file = receipt("wide.png")
        val item = photo(1, file.toURI().toString())
        lateinit var host: View
        compose.atLargeType {
            host = LocalView.current
            PhotoFrame(item, 1, Modifier.fillMaxSize())
        }
        waitForPhoto(1)
        val bounds = compose.onNodeWithContentDescription("Full photo 1").fetchSemanticsNode().boundsInRoot
        val frame = compose.runOnIdle {
            Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }
        }
        try {
            assertEquals(Color.RED, frame.getPixel(bounds.left.toInt() + 8, bounds.center.y.toInt()))
            assertEquals(Color.BLUE, frame.getPixel(bounds.right.toInt() - 8, bounds.center.y.toInt()))
        } finally {
            frame.recycle()
        }
    }

    @Test fun decodeIsLocalOnlyBoundedAndUpright() {
        val file = receipt("tall.jpg", 128, 4096)
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val bytes = file.readBytes()
        for (edge in listOf(192, 256, PHOTO_PREVIEW_EDGE)) {
            val bitmap = checkNotNull(decodePhotoPreview(root, file.toURI().toString(), edge))
            try {
                assertTrue(bitmap.width > bitmap.height)
                assertTrue(bitmap.width <= edge)
                assertTrue(bitmap.allocationByteCount <= edge * edge * 4)
            } finally {
                bitmap.recycle()
            }
        }
        assertArrayEquals(bytes, file.readBytes())
        val outside = File(root.parentFile, "not-an-attachment.jpg").apply { writeBytes(bytes) }
        val corrupt = File(root, "unreadable.png").apply { writeText("not an image") }
        for (uri in listOf("https://example.invalid/image", "content://gallery/image",
            outside.toURI().toString(), corrupt.toURI().toString(), "", File(root, "missing").toURI().toString())) {
            assertNull(decodePhotoPreview(root, uri, PHOTO_PREVIEW_EDGE))
        }
    }
}
