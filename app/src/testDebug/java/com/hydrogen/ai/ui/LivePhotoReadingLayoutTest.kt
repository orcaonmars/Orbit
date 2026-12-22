package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.PhotoCoverage
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ImageSheetComposer
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class LivePhotoReadingLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun coverageAndRetryStayReadableAtLargeType() {
        var retries = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                HydrogenAITheme(darkTheme = true) {
                    PhotoCoverageNotice(PhotoCoverage((46..60).toList(), listOf(2, 41, 42, 43, 44, 45)),
                        canRetry = true, sending = false) { retries++ }
                }
            }
        }
        compose.onNodeWithText("Orbit couldn’t confirm delivery of photos 46–60.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Photos 2, 41–45 were available only in the overview.", substring = true)
            .assertIsDisplayed()
        val retry = compose.onNodeWithText("Retry incomplete batches").assertIsDisplayed().assertIsEnabled()
        val bounds = retry.getUnclippedBoundsInRoot()
        assertTrue(bounds.bottom - bounds.top >= 48.dp)
        retry.performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun chineseCoverageShowsSingleMissingPhotoWithoutAnUnsafeRetry() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                HydrogenAITheme(darkTheme = false) {
                    PhotoCoverageNotice(PhotoCoverage(listOf(8), listOf(1, 2), maybeCounted = true),
                        canRetry = false, sending = false) { error("Old reply") }
                }
            }
        }
        compose.onNodeWithText("Orbit 无法确认第 8 张照片是否发送成功。", substring = true).assertIsDisplayed()
        compose.onNodeWithText("第 1–2 张照片只出现在总览图中。", substring = true).assertIsDisplayed()
        compose.onNodeWithText("服务商仍可能把未完成的请求计入用量。", substring = true).assertIsDisplayed()
        compose.onNodeWithText("重试未完成的批次").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun realChatKeepsTheRangeAndFocusedStopVisibleAtLargeType() {
        val requests = AtomicInteger()
        val stopped = AtomicBoolean()
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(Conversation("chat", "Batch", 1L, 1L))
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() =
                    RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local", maxImagesPerRequest = 10)
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    requests.incrementAndGet()
                    try {
                        awaitCancellation()
                    } finally {
                        stopped.set(true)
                    }
                }
            },
            imageSheetComposer = object : ImageSheetComposer {
                override suspend fun compose(
                    items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
                ) =
                    items.first().copy(id = "sheet-$firstNumber")
                override fun discard(item: AttachmentManifestItem) = Unit
            }
        )
        val dark = mutableStateOf(true)
        val reduced = mutableStateOf(true)
        val height = mutableStateOf(568.dp)
        lateinit var input: InputModeManager
        lateinit var view: View
        val photos = samplePhotos()
        try {
            RuntimeEnvironment.setFontScale(2f)
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    HydrogenAITheme(darkTheme = dark.value) {
                        view = LocalView.current
                        input = LocalInputModeManager.current
                        CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = reduced.value)) {
                            Box(Modifier.fillMaxWidth().height(height.value)) { ChatScreen(model) }
                        }
                    }
                }
            }
            compose.waitForIdle()
            if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
            compose.runOnIdle {
                input.requestInputMode(InputMode.Keyboard)
                photos.forEach { check(model.addStagedAttachment(it)) }
                model.updateDraft("Find the cheapest item")
            }
            val stack = compose.onNodeWithContentDescription("Review 200 photos")
            stack.performScrollTo().activateByKeyboard()
            compose.onNodeWithText("Photo 1 of 200").assertIsDisplayed()
            compose.onNodeWithContentDescription("Close preview").performClick()
            assertEquals("Reviewing the private copies does not send", 0, requests.get())
            assertEquals(200, model.uiState.value.stagedAttachments.size)

            compose.onNodeWithContentDescription("Send message").assertIsEnabled().activateByKeyboard()
            // 200 photos are read in parts, so Orbit asks first with the request count and estimate.
            compose.waitUntil(5_000) { model.uiState.value.photoJobPrompt != null }
            assertEquals("Nothing goes before the OK", 0, requests.get())
            compose.runOnIdle { model.confirmPhotoJob() }
            compose.waitUntil(5_000) { model.uiState.value.photoReading != null && requests.get() == 1 }
            compose.mainClock.advanceTimeBy(2_000)
            val status = requireNotNull(model.uiState.value.photoReading)
            // At a 10-image request cap the reader is still on the first 40 photos.
            assertEquals(1, status.first)
            assertEquals(40, status.last)
            assertEquals(200, status.total)
            val caption = compose.onNodeWithText("Reading 1 to 40 of 200", useUnmergedTree = true)
            val ring = compose.onNodeWithContentDescription("Photo reading progress", useUnmergedTree = true)
            val stop = compose.onNodeWithContentDescription("Stop response")
            fun assertVisibleProgress(): Float {
                caption.assertIsDisplayed().assertTextFits()
                ring.assertIsDisplayed()
                stop.assertIsDisplayed().assertIsFocused()
                val labelBounds = caption.fetchSemanticsNode().boundsInRoot
                val ringBounds = ring.fetchSemanticsNode().boundsInRoot
                val stopBounds = stop.fetchSemanticsNode().boundsInRoot
                assertTrue("The ring, caption and Stop must not overlap",
                    ringBounds.right <= labelBounds.left && labelBounds.right <= stopBounds.left)
                assertEquals(caption.getUnclippedHeight(), labelBounds.height, 1f)
                assertEquals(ring.getUnclippedHeight(), ringBounds.height, 1f)
                assertEquals(1, compose.onAllNodesWithContentDescription("Orbit is reading photos 1 to 40 of 200",
                    useUnmergedTree = true).fetchSemanticsNodes().size)
                assertEquals("A stalled provider has completed no parts", 0f,
                    ring.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current, 0f)
                return stopBounds.bottom
            }
            val fullStopBottom = assertVisibleProgress()
            val warnings = model.uiState.value.preflightWarnings
            assertFalse("The preflight notice must not be discarded to make room", warnings.isEmpty())
            compose.onNodeWithText(warnings.joinToString("\n"), useUnmergedTree = true).assertExists()
            compose.mainClock.autoAdvance = false
            compose.runOnIdle {
                dark.value = false
                reduced.value = false
                height.value = 480.dp
                val ime = WindowInsetsCompat.Type.ime()
                ViewCompat.dispatchApplyWindowInsets(view, WindowInsetsCompat.Builder()
                    .setInsets(ime, Insets.of(0, 0, 0, 152))
                    .setVisible(ime, true).build())
            }
            compose.runOnUiThread { Snapshot.sendApplyNotifications() }
            compose.mainClock.advanceTimeBy(550)
            val keyboardStopBottom = assertVisibleProgress()
            assertTrue("Stop must move above the simulated keyboard: $keyboardStopBottom vs $fullStopBottom",
                keyboardStopBottom <= fullStopBottom - 220)
            compose.runOnIdle { reduced.value = true }
            compose.runOnUiThread { Snapshot.sendApplyNotifications() }
            compose.mainClock.advanceTimeBy(550)
            compose.mainClock.autoAdvance = true
            stop.performKeyInput { pressKey(Key.Enter) }
            compose.waitUntil(5_000) { stopped.get() && !model.uiState.value.isSending && model.uiState.value.photoReading == null }
            caption.assertDoesNotExist()
            ring.assertDoesNotExist()
            assertEquals("Stopping must not send a later batch or final request", 1, requests.get())
        } finally {
            compose.mainClock.autoAdvance = true
            model.viewModelScope.cancel()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun SemanticsNodeInteraction.activateByKeyboard() {
        performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        performKeyInput { pressKey(Key.Enter) }
    }

    private fun SemanticsNodeInteraction.getUnclippedHeight() =
        getUnclippedBoundsInRoot().let { it.bottom.value - it.top.value }

    private fun samplePhotos(): List<AttachmentManifestItem> {
        val root = File(RuntimeEnvironment.getApplication().filesDir, "hydrogen_attachments").apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        try {
            return (1..200).map { number ->
                val file = File(root, "item-$number.png")
                bitmap.eraseColor(Color.rgb(number, 240, 220))
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                AttachmentManifestItem("item-$number", file.name, "image/png", file.length(), file.toURI().toString())
            }
        } finally {
            bitmap.recycle()
        }
    }
}
