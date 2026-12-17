package com.hydrogen.ai.ui

import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.ShelfPictures
import com.hydrogen.ai.data.picked
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WhatsNew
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
        assertEquals("Couldn’t open the picker. Try Photos instead.", session.request?.error)
        val draft = state.copy(stagedAttachments = listOf(
            AttachmentManifestItem("copy", "Screenshot.png", "image/png", 12L, "file:///draft")
        ))
        session.copied("copy", picked(3))
        session.choose(draft) {}
        session.receive(draft, listOf(picked(3), picked(4)))
        assertEquals(listOf(picked(4)), session.request?.choices)
        session.choose(draft) {}
        session.receive(draft, listOf(picked(3)))
        assertEquals("Those screenshots are already in this draft.", session.request?.error)
        session.choose(state) {}
        session.receive(state, listOf(picked(3)))
        assertEquals(listOf(picked(3)), session.request?.choices)
    }

    @Test fun composerOnlyStagesAfterAddAllAndPreservesTheDraftAtDoubleTextSize() {
        val app = RuntimeEnvironment.getApplication()
        val provider = Robolectric.setupContentProvider(ShelfPictures::class.java, "orbit.test.shelf")
        val images = (2..4).associateWith { n ->
            val bitmap = Bitmap.createBitmap(8, n, Bitmap.Config.ARGB_8888)
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            bitmap.recycle()
            shadowOf(app.contentResolver).registerInputStreamSupplier(picked(n)) { bytes.inputStream() }
            bytes
        }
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
                    dispatchResult(requestCode, listOf(4, 2, 4, 3).map(::picked))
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
        try {
            compose.atLargeType {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { ChatScreen(model) }
            }
            compose.waitForIdle()
            if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
            compose.runOnIdle { model.updateDraft("Stay in my draft") }
            compose.onNodeWithContentDescription("Add photos and files").performScrollTo().performClick()
            compose.onNodeWithText("Recent screenshots", useUnmergedTree = true).performScrollTo().assertTextFits()
            assertEquals(0, launches)
            assertTrue(provider.reads.isEmpty())
            compose.onNodeWithText("Recent screenshots").performScrollTo().performClick()
            val main = shadowOf(Looper.getMainLooper())
            compose.waitUntil(10_000) {
                main.idle()
                compose.onAllNodesWithText("Add all 2").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, launches)
            assertTrue(model.uiState.value.stagedAttachments.isEmpty())
            assertTrue(File(app.filesDir, "hydrogen_attachments").listFiles().isNullOrEmpty())
            compose.onNodeWithText("Screenshots since your last message").performScrollTo().assertTextFits()
            compose.onNodeWithContentDescription("Screenshot 1,", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Add all 2", useUnmergedTree = true).performScrollTo().assertTextFits()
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
            assertEquals("Stay in my draft", model.uiState.value.draftText)
            assertEquals(0, sent)
        } finally {
            model.viewModelScope.cancel()
        }
    }
}
