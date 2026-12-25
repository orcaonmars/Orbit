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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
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

    private fun show(dark: Boolean, scale: Float, staged: Int = 0, draft: String = "", adding: Boolean = false) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            HydrogenAITheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        ComposerBar(
                            maxImagesPerRequest = 8, draftText = draft, stagedAttachments = photos.take(staged), isSending = false,
                            onDraftChange = {}, onPickImages = {}, onTakePhoto = {}, onPickFile = {}, voiceAvailable = true,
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
}
