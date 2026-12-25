package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.WebSearch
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

/** The whole toolbar on a small phone: every button stays on screen and in the same order, whatever is staged. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h560dp-xhdpi")
class ComposerLooksTest {
    @get:Rule val compose = createNamedComposeRule()

    private val photos by lazy {
        val root = File(RuntimeEnvironment.getApplication().filesDir, "hydrogen_attachments").apply { mkdirs() }
        listOf(0xFF6B8F71, 0xFFB08968, 0xFF5B7C99, 0xFF9A6B8F, 0xFF7A7A52, 0xFF8C5B4A, 0xFF4F7F7B).mapIndexed { index, color ->
            val file = File(root, "tray-$index.png")
            val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            image.eraseColor(color.toInt())
            Canvas(image).drawCircle(32f, 40f, 16f, android.graphics.Paint().apply { this.color = Color.argb(90, 255, 255, 255) })
            file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            AttachmentManifestItem(id = "p$index", displayName = "leaf-$index.png", localUri = file.toURI().toString(),
                mimeType = "image/png", sizeBytes = file.length())
        }
    }

    private fun show(dark: Boolean, scale: Float, staged: Int = 0, draft: String = "", adding: Boolean = false,
        pastes: List<String> = emptyList(), queued: List<QueuedMessage> = emptyList(), sending: Boolean = false,
        queue: (Boolean) -> Unit = {}, acts: QueueActions = QueueActions({}, {}, {}), changed: (String) -> Unit = {}) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            HydrogenAITheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        ComposerBar(
                            maxImagesPerRequest = 8, draftText = draft, stagedAttachments = photos.take(staged), isSending = sending,
                            queued = queued, queueActions = acts, onQueue = queue,
                            onDraftChange = changed, pastes = pastes, onPickImages = {}, onTakePhoto = {}, onPickFile = {}, voiceAvailable = true,
                            onVoiceInput = {}, composerFocus = remember { FocusRequester() }, onRemoveAttachment = {},
                            onClearAttachments = {}, onSend = {}, onCancelSend = {}, importingPhotos = adding,
                            onStartVoiceChat = {}, reasoningChoices = ReasoningMode.entries, searchProvider = WebSearch.entries.first(),
                            modelName = "Gemini 3 Flash"
                        )
                    }
                }
            }
        }
    }

    private fun inOrder(vararg names: String) {
        val places = names.map { compose.onNodeWithContentDescription(it, substring = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        for ((left, right) in places.zipWithNext()) assertTrue("$left then $right", left.right <= right.left)
        assertTrue("Off screen: ${places.last()}", places.last().right <= 720f)
    }

    private fun keep(name: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Loading preview", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "composer").apply { mkdirs() } } ?: return
        val view = (compose.onNode(isRoot()).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun empty(dark: Boolean, scale: Float, name: String) {
        show(dark, scale)
        keep(name)
        inOrder("Add photos", "Web search", "Start voice chat", "Dictate", "Send message")
    }

    @Test fun emptyDark() = empty(true, 1f, "empty-dark-100")
    @Test fun emptyLight() = empty(false, 1f, "empty-light-100")
    @Test fun emptyAtLargeType() = empty(true, 1.3f, "empty-dark-130")
    @Test fun emptyAtTheLargestType() = empty(true, 2f, "empty-dark-200")

    private fun staged(dark: Boolean, scale: Float, name: String) {
        show(dark, scale, staged = 7, draft = "What are these leaves?")
        keep(name)
        inOrder("Add photos", "Web search", "Dictate", "Send message")
        compose.onNodeWithContentDescription("3 more photos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Start voice chat").assertDoesNotExist()
    }

    @Test fun photosDark() = staged(true, 1f, "photos-dark-100")
    @Test fun photosLight() = staged(false, 1f, "photos-light-100")
    @Test fun photosAtTheLargestType() = staged(true, 2f, "photos-dark-200")

    @Test fun addingPhotosTurnsInItsOwnTile() {
        show(dark = true, scale = 1f, staged = 2, adding = true)
        keep("adding-dark-100")
        compose.onNodeWithContentDescription("Remove photo 2 of 2", substring = true).assertExists()
    }

    private val log = (1..42).joinToString("\n") { "12:0$it  worker $it could not open the file" }

    private fun pasted(dark: Boolean, scale: Float, name: String) {
        show(dark, scale, draft = "Why does this fail?\n\n$log", pastes = listOf(log))
        keep(name)
        compose.onNodeWithText("Pasted text, 42 lines").assertExists()
        compose.onNodeWithText("Why does this fail?").assertExists()
        inOrder("Add photos", "Web search", "Dictate", "Send message")
    }

    @Test fun pastedDark() = pasted(true, 1f, "pasted-dark-100")
    @Test fun pastedLight() = pasted(false, 1f, "pasted-light-100")
    @Test fun pastedAtTheLargestType() = pasted(true, 2f, "pasted-dark-200")

    private fun words(dark: Boolean, scale: Float, name: String) {
        show(dark, scale, draft = "Why does this fail?\n\n$log")
        keep(name)
        compose.onNodeWithText("Pasted text", substring = true).assertDoesNotExist()
    }

    @Test fun openedAgainItIsOrdinaryWords() = words(true, 1f, "words-dark-100")
    @Test fun openedAgainItIsOrdinaryWordsInLight() = words(false, 1f, "words-light-100")
    @Test fun openedAgainItIsOrdinaryWordsAtTheLargestType() = words(true, 2f, "words-dark-200")

    @Test fun aPastedTextCanBeTakenOut() {
        val drafts = mutableListOf<String>()
        show(dark = true, scale = 1f, draft = "Why?\n\n$log", pastes = listOf(log), changed = { drafts += it })
        compose.onNodeWithContentDescription("Remove pasted text").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("Why?"), drafts)
    }

    @Test fun aLongPasteBecomesACard() {
        val drafts = mutableListOf<String>()
        show(dark = true, scale = 1f, draft = "Why? ", changed = { drafts += it })
        compose.onNode(hasSetTextAction()).performTextReplacement("Why? $log")
        assertEquals(listOf("Why? \n\n$log"), drafts)
    }

    private val lines = listOf("Then compare it with last week's log", "Write the fix as a patch", "Add a test for it", "And update the notes", "Thanks")
        .mapIndexed { index, text -> QueuedMessage("q$index", "a", text) }

    private fun waiting(dark: Boolean, scale: Float, name: String) {
        show(dark, scale, draft = "One more thing", queued = lines, sending = true)
        keep(name)
        compose.onNodeWithText(lines[2].text).assertExists()
        compose.onNodeWithText(lines[3].text).assertDoesNotExist()
        compose.onNodeWithText("2 more waiting").assertExists()
        inOrder("Send after this reply", "Stop response")
    }

    @Test fun waitingDark() = waiting(true, 1f, "waiting-dark-100")
    @Test fun waitingLight() = waiting(false, 1f, "waiting-light-100")
    @Test fun waitingAtLargeType() = waiting(true, 1.3f, "waiting-dark-130")
    @Test fun waitingAtTheLargestType() = waiting(true, 2f, "waiting-dark-200")

    @Test fun sendWaitsAndALongPressGoesNow() {
        val now = mutableListOf<Boolean>()
        show(dark = true, scale = 1f, draft = "Next", sending = true, queue = { now += it })
        compose.onNodeWithContentDescription("Send after this reply").assertTouchHeightIsEqualTo(48.dp).performClick()
        compose.onNodeWithContentDescription("Send after this reply").performTouchInput { longClick() }
        assertEquals(listOf(false, true), now)
    }

    @Test fun nothingWrittenLeavesOnlyStop() {
        show(dark = true, scale = 1f, sending = true)
        compose.onNodeWithContentDescription("Stop response").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send after this reply").assertDoesNotExist()
    }

    @Test fun eachWaitingMessageCanBeEditedRemovedOrSent() {
        val done = mutableListOf<String>()
        show(dark = true, scale = 1f, queued = lines.take(1), acts = QueueActions({ done += "edit $it" }, { done += "remove $it" }, { done += "send $it" }))
        for (name in listOf("Edit", "Remove", "Send")) {
            compose.onNodeWithContentDescription("$name “Then compare", substring = true).assertHeightIsAtLeast(48.dp).performClick()
        }
        assertEquals(listOf("edit q0", "remove q0", "send q0"), done)
    }
}
