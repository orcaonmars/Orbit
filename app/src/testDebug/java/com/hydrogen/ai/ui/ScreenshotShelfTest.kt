package com.hydrogen.ai.ui

import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.R
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.SCREENSHOT_LIMIT
import com.hydrogen.ai.data.ScreenshotNotice
import com.hydrogen.ai.data.ShelfPictures
import com.hydrogen.ai.data.picked
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ScreenshotShelfTest {
    @get:Rule val compose = createComposeRule()

    private val chat = Conversation("chat", "My chat", 1, 99, messages = listOf(
        ChatMessage("q", "turn", MessageRole.USER, "A message", 2),
        ChatMessage("a", "turn", MessageRole.ASSISTANT, "A reply", 4)
    ))
    private val state = ChatUiState(isLoading = false, conversations = listOf(chat), activeConversationId = chat.id)

    @Test fun cutoffIgnoresBlankChatsMaintenanceFutureDatesAndOtherTemporaryChats() {
        val blank = chat.copy(id = "blank", messages = emptyList())
        val newer = chat.copy(id = "newer", messages = listOf(chat.messages.first().copy(createdAtEpochMs = 8)))
        val temporary = newer.copy(id = "private", temporary = true)
        val fresh = state.copy(activeConversationId = blank.id, conversations = listOf(blank, chat, temporary))
        assertEquals(2L, fresh.lastMessageTime(100))
        assertEquals(8L, fresh.copy(conversations = fresh.conversations + newer).lastMessageTime(100))
        assertEquals(8L, fresh.copy(activeConversationId = temporary.id).lastMessageTime(100))
        assertNull(fresh.copy(conversations = listOf(blank, newer)).lastMessageTime(7))
        val outOfOrder = chat.copy(messages = newer.messages + chat.messages)
        assertEquals(8L, fresh.copy(conversations = listOf(blank, outOfOrder)).lastMessageTime(100))
    }

    @Test fun delayedDismissedRecreatedAndAlreadyUsedSelectionsCannotBeReplayed() {
        val session = ScreenshotSession()
        val switched = state.copy(activeConversationId = "other")
        val selected = listOf(picked(4))
        session.choose(state) {}
        session.receive(switched, selected)
        assertNull(session.request)
        session.choose(state) {}
        session.receive(state, emptyList())
        assertNull(session.request)
        session.choose(state) {}
        session.receive(state, selected)
        val first = requireNotNull(session.request)
        session.reset()
        assertFalse(session.consume(first, state))
        session.choose(state) {}
        session.receive(state, selected)
        val next = requireNotNull(session.request)
        assertFalse(session.consume(first, state))
        assertFalse(session.consume(next, state.copy(editingMessageId = "q")))
        val restored = ScreenshotSession()
        restored.receive(state, selected)
        assertNull(restored.request)
        restored.choose(state) {}
        restored.receive(state, selected)
        val current = requireNotNull(restored.request)
        assertTrue(restored.consume(current, state))
        assertFalse(restored.consume(current, state))
    }

    @Test fun unavailablePickerDoesNotLaunchOnItsOwnAndRepeatPicksSkipCurrentDraftCopies() {
        val session = ScreenshotSession()
        session.choose(state.copy(isSending = true)) { error("Not available during a reply") }
        assertNull(session.request)
        session.choose(state) { throw SecurityException("private detail") }
        assertEquals(ScreenshotNotice.PICKER_UNAVAILABLE, session.request?.error)
        val draft = state.copy(stagedAttachments = listOf(
            AttachmentManifestItem("copy", "Screenshot.png", "image/png", 12L, "file:///draft")
        ))
        session.copied("copy", picked(3))
        session.choose(draft) {}
        session.receive(draft, listOf(picked(3), picked(4)))
        assertEquals(listOf(picked(4)), session.request?.choices)
        session.choose(draft) {}
        session.receive(draft, listOf(picked(3)))
        assertEquals(ScreenshotNotice.ALREADY_IN_DRAFT, session.request?.error)
        session.choose(state) {}
        session.receive(state, listOf(picked(3)))
        assertEquals(listOf(picked(3)), session.request?.choices)
    }

    @Test fun actualRecreationKeepsTheSelectedItemsButNotAcrossDestruction() {
        val host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        fun session() = ViewModelProvider(host.get())[ScreenshotSession::class.java]
        val before = session()
        before.choose(state) {}
        host.recreate()
        session().receive(state, listOf(picked(4)))
        assertEquals(before, session())
        val offered = requireNotNull(session().request)
        host.recreate()
        assertEquals(offered, session().request)
        assertEquals(listOf(picked(4)), session().request?.choices)
        host.pause().stop().destroy()
        val fresh = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val next = ViewModelProvider(fresh.get())[ScreenshotSession::class.java]
        assertFalse(next.consume(offered, state))
        fresh.pause().stop().destroy()
    }

    @Test fun composerOnlyStagesAfterAddAllAndPreservesTheDraftAtDoubleTextSize() {
        val app = RuntimeEnvironment.getApplication()
        val images = (2..4).associateWith { n ->
            val bitmap = Bitmap.createBitmap(8, n, Bitmap.Config.ARGB_8888)
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            bitmap.recycle()
            shadowOf(app.contentResolver).registerInputStreamSupplier(picked(n)) { bytes.inputStream() }
            bytes
        }
        withShelf(listOf(4, 2, 4, 3), 2) { model, _, _ ->
            val main = shadowOf(Looper.getMainLooper())
            compose.onNodeWithText("Add all 2").assertHeightIsAtLeast(48.dp).performScrollTo().performClick()
            compose.waitUntil(10_000) { main.idle(); !model.uiState.value.importingPhotos }
            compose.onNodeWithText("Add all 2").assertDoesNotExist()
            val staged = model.uiState.value.stagedAttachments
            assertEquals(2, staged.size)
            staged.forEachIndexed { i, item ->
                val file = File(URI(item.localUri))
                assertEquals(File(app.filesDir, "hydrogen_attachments"), file.parentFile)
                assertTrue(file.readBytes().contentEquals(images.getValue(i + 3)))
            }
        }
    }

    @Test fun aLargeShelfIsLazyAndCanBeDismissedWithoutCopying() {
        val app = RuntimeEnvironment.getApplication()
        withShelf((100..599).toList(), 500) { model, _, _ ->
            compose.onNodeWithContentDescription("Screenshot 250,", substring = true).assertDoesNotExist()
            compose.onNodeWithContentDescription("Screenshot 500,", substring = true).assertDoesNotExist()
            compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription("Screenshot 1,", substring = true)))
                .performScrollToIndex(499)
            compose.onNodeWithContentDescription("Screenshot 500,", substring = true).assertIsDisplayed()
            compose.onNodeWithContentDescription("Screenshot 1,", substring = true).assertDoesNotExist()
            compose.onNodeWithContentDescription("Dismiss screenshots").performScrollTo().performClick()
            compose.onNodeWithText("Add all 500").assertDoesNotExist()
            assertTrue(model.uiState.value.stagedAttachments.isEmpty())
            assertTrue(File(app.filesDir, "hydrogen_attachments").listFiles().isNullOrEmpty())
        }
    }

    @Test fun pauseEvictsPreviewsAndResumeRechecksRevokedGrants() {
        withShelf(listOf(100, 101, 102), 3) { model, provider, lifecycle ->
            val main = shadowOf(Looper.getMainLooper())
            val inspections = provider.reads.size
            compose.runOnIdle { lifecycle.currentState = Lifecycle.State.STARTED }
            compose.waitForIdle()
            compose.onNodeWithText("Add all 3").assertDoesNotExist()
            compose.onNodeWithContentDescription("Screenshot 1,", substring = true).assertDoesNotExist()
            assertEquals(inspections, provider.reads.size)
            compose.runOnIdle {
                provider.denied = true
                lifecycle.currentState = Lifecycle.State.RESUMED
            }
            compose.waitUntil(10_000) {
                main.idle()
                compose.onAllNodesWithText("Choose again").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Add all 3").assertDoesNotExist()
            compose.onNodeWithText("Some picks couldn’t be checked.", substring = true).performScrollTo().assertTextFits()
            compose.onNodeWithText("Choose again").performScrollTo().assertIsDisplayed()
            assertEquals(inspections + 3, provider.reads.size)
            assertTrue(model.uiState.value.stagedAttachments.isEmpty())
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun chineseOversizedSelectionShowsTheLimitWithoutReadingOrStagingAnItem() {
        withShelf((1..(SCREENSHOT_LIMIT + 1)).toList(), notice = "每次最多可选择 $SCREENSHOT_LIMIT 张截图。") { model, provider, _ ->
            assertTrue(provider.reads.isEmpty())
            assertTrue(model.uiState.value.stagedAttachments.isEmpty())
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun chineseEmptyRecentSelectionKeepsChooseAgainWithoutAddingFiles() {
        withShelf(listOf(2), notice = "这次没有选到近期截图。") { model, provider, _ ->
            assertEquals(listOf(picked(2)), provider.reads)
            assertTrue(model.uiState.value.stagedAttachments.isEmpty())
        }
    }

    private fun withShelf(
        ids: List<Int>,
        count: Int? = null,
        notice: String? = null,
        inspect: (ChatViewModel, ShelfPictures, LifecycleRegistry) -> Unit
    ) {
        require((count == null) != (notice == null))
        val app = RuntimeEnvironment.getApplication()
        val addAll = count?.let { app.getString(R.string.ui_add_all, it) }
        val resultText = addAll ?: requireNotNull(notice)
        val provider = Robolectric.setupContentProvider(ShelfPictures::class.java, "orbit.test.shelf")
        var launches = 0
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    assertTrue(contract is ActivityResultContracts.PickMultipleVisualMedia)
                    val intent = contract.createIntent(app, input)
                    assertEquals("image/*", intent.type)
                    assertTrue(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
                    launches++
                    dispatchResult(requestCode, ids.map(::picked))
                }
            }
        }
        var sent = 0
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(chat)
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig,
                    bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit): Nothing {
                    sent++
                    error("Screenshots cannot send")
                }
            }
        )
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        try {
            compose.atLargeType {
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides picker,
                    LocalLifecycleOwner provides owner
                ) { ChatScreen(model) }
            }
            compose.waitForIdle()
            if (model.uiState.value.whatsNew) compose.onNodeWithText(app.getString(R.string.ui_start_chatting)).performClick()
            compose.runOnIdle { model.updateDraft("Stay in my draft") }
            compose.onNodeWithContentDescription(app.getString(R.string.ui_add_photos_and_files)).performScrollTo().performClick()
            val recent = app.getString(R.string.ui_recent_screenshots)
            compose.onNodeWithText(recent, useUnmergedTree = true).performScrollTo().assertTextFits()
            assertEquals(0, launches)
            assertTrue(provider.reads.isEmpty())
            compose.onNodeWithText(recent).performScrollTo().performClick()
            val main = shadowOf(Looper.getMainLooper())
            compose.waitUntil(10_000) {
                main.idle()
                compose.onAllNodesWithText(resultText).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(model.uiState.value.stagedAttachments.isEmpty())
            assertTrue(File(app.filesDir, "hydrogen_attachments").listFiles().isNullOrEmpty())
            compose.onNodeWithText(app.getString(R.string.ui_screenshots_since_your_last_message)).performScrollTo().assertTextFits()
            if (addAll != null) {
                compose.onNodeWithContentDescription("Screenshot 1,", substring = true).performScrollTo().assertIsDisplayed()
                compose.onNodeWithText(addAll, useUnmergedTree = true).performScrollTo().assertTextFits()
                compose.onNodeWithText(addAll).performScrollTo().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
            } else {
                compose.onNodeWithText(resultText).performScrollTo().assertIsDisplayed().assertTextFits()
                compose.onNodeWithText(app.getString(R.string.ui_choose_again)).performScrollTo().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
            }
            inspect(model, provider, owner.lifecycle)
            assertEquals(1, launches)
            assertEquals("Stay in my draft", model.uiState.value.draftText)
            assertEquals(0, sent)
        } finally {
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            model.viewModelScope.cancel()
        }
    }
}
