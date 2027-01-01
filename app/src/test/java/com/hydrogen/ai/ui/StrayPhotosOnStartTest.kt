package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.PendingDraftMessage
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.StoredChatDraft
import com.hydrogen.ai.data.StoredEdit
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The cleanup as the app runs it: real files, a real start, and every place a photo can be waiting in. */
@OptIn(ExperimentalCoroutinesApi::class)
class StrayPhotosOnStartTest {
    @get:Rule val folder = TemporaryFolder()
    private val root: File by lazy { folder.newFolder() }
    private val photos by lazy { File(root, "hydrogen_attachments").apply { mkdirs() } }
    private val chats by lazy { File(root, FileConversationStore.FOLDER) }

    @Before fun before() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun after() = Dispatchers.resetMain()

    private fun photo(name: String): AttachmentManifestItem {
        val id = UUID.randomUUID().toString()
        val file = File(photos, "${id}_$name").apply { writeText(name); setLastModified(System.currentTimeMillis() - 2 * 3_600_000L) }
        return AttachmentManifestItem(id, name, "image/png", 3, file.toURI().toString())
    }
    private fun message(id: String, vararg photos: AttachmentManifestItem) =
        ChatMessage(id, id, MessageRole.USER, id, 1L, attachments = photos.toList())

    private fun start() {
        val vm = ChatViewModel(
            FileConversationStore(chats, Dispatchers.Unconfined),
            object : RelayConfigStore { override fun loadConfig() = RelayConfig(); override fun saveConfig(config: RelayConfig) = Unit },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "ok")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit) = ChatDispatchResult.Success("", config.modelId)
            },
            draftStore = FileChatDraftStore(root, Dispatchers.Unconfined),
            pictureStore = LocalAttachmentStorage(photos)
        )
        runBlocking {
            withTimeout(15_000) {
                // The cleanup is the only work left once the start is done, besides the two lasting observers.
                while (vm.uiState.value.isLoading || vm.viewModelScope.coroutineContext.job.children.count() > 2) kotlinx.coroutines.delay(10)
            }
        }
        vm.viewModelScope.coroutineContext.job.cancel()
    }

    private fun left() = photos.list().orEmpty().map { it.substringAfter('_') }.toSet()

    private fun saveEverything() = runBlocking {
        photo("stray.png")
        val archived = Conversation("archived", "Old", 1L, 1L, messages = listOf(message("m2", photo("archived.png"))), archived = true)
        val chat = Conversation("chat", "Chat", 1L, 2L, messages = listOf(
            message("m1", photo("shown.png")).copy(otherVersions = listOf(MessageBranch(listOf(message("v1", photo("version.png"))))))))
        FileConversationStore(chats).saveConversations(listOf(chat, archived))
        FileChatDraftStore(root).save(mapOf(
            "chat" to StoredChatDraft("hi", listOf(photo("draft.png")), listOf(PendingDraftMessage("p1", "wait", listOf(photo("unsent.png")))),
                listOf(StoredEdit("m1", "new words", listOf(photo("edit.png")), open = true)), listOf("queued words")),
            "archived" to StoredChatDraft("", listOf(photo("parked.png"))),
            "chat-that-is-gone" to StoredChatDraft("", listOf(photo("orphan-draft.png")))))
    }

    private val wanted = setOf("archived.png", "shown.png", "version.png", "draft.png", "unsent.png", "edit.png", "parked.png", "orphan-draft.png")

    @Test fun onlyThePhotoNothingPointsToIsDeleted() {
        saveEverything()
        start()
        assertEquals(wanted, left())
    }

    @Test fun aStartWithDamagedChatsDeletesNothing() {
        saveEverything()
        val file = File(chats, "conversations.json")
        file.writeText(file.readText().dropLast(300))
        start()
        assertEquals(wanted + "stray.png", left())
    }

    @Test fun aStartWithDamagedDraftsDeletesNothing() {
        saveEverything()
        val file = File(root, "orbit_drafts.json")
        file.writeText(file.readText().dropLast(30))
        start()
        assertEquals(wanted + "stray.png", left())
    }

    @Test fun aStartWithoutAChatsFileDeletesNothing() {
        saveEverything()
        File(chats, "conversations.json").delete()
        start()
        assertEquals(wanted + "stray.png", left())
    }
}
