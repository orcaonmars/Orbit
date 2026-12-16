package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationWriteOrderingTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<ChatViewModel>()
    private val entered = CompletableDeferred<Unit>()
    private val release = CompletableDeferred<Unit>()
    private val removed = mutableListOf<String>()
    private val photo = AttachmentManifestItem("photo", "draft.png", "image/png", 1L, "file:///fixture/draft.png")
    private val history by lazy { FileConversationStore(folder.root, dispatcher) }
    private val drafts by lazy { FileChatDraftStore(folder.root, dispatcher) }

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() {
        models.forEach { it.viewModelScope.cancel() }
        dispatcher.scheduler.advanceUntilIdle()
        Dispatchers.resetMain()
    }

    private fun open(store: ConversationStore): ChatViewModel = ChatViewModel(
        store,
        object : RelayConfigStore {
            override fun loadConfig() = RelayConfig()
            override fun saveConfig(config: RelayConfig) = Unit
        },
        InMemoryRelayCredentialStore(),
        object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                RelayHealthResult.Reachable(true, "offline fixture")

            override suspend fun sendChat(
                request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit
            ): ChatDispatchResult = error("No send expected")
        },
        onDeleteLocalAttachment = { removed += it },
        draftStore = drafts
    ).also { models += it }

    private suspend fun TestScope.start(fail: Boolean = false): ChatViewModel {
        history.saveConversations(listOf(
            Conversation("a", "A", 1, 30), Conversation("b", "B", 1, 20), Conversation("c", "C", 1, 10)
        ))
        val delayed = object : ConversationStore by history {
            override suspend fun saveConversations(conversations: List<Conversation>) {
                if (entered.complete(Unit)) {
                    release.await()
                    if (fail) throw IOException("Full")
                }
                history.saveConversations(conversations)
            }
        }
        return open(delayed).also { advanceUntilIdle() }
    }

    private fun TestScope.holdDelete(model: ChatViewModel, id: String = "c") {
        model.deleteConversation(id)
        runCurrent()
        assertTrue(entered.isCompleted)
    }

    @Test fun unrelatedDeleteKeepsTheLaterSelectionAndBothDraftsAcrossReopen() = runTest(dispatcher) {
        val model = start()
        model.updateDraft("First")
        holdDelete(model)
        model.selectConversation("b")
        model.updateDraft("Second")
        assertTrue(model.addStagedAttachment(photo))
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()

        assertEquals("b", model.uiState.value.activeConversationId)
        assertEquals("Second", model.uiState.value.draftText)
        assertEquals(listOf(photo), model.uiState.value.stagedAttachments)
        assertEquals("First", model.uiState.value.parkedDrafts["a"]?.text)
        assertEquals(setOf("a", "b"), drafts.load().keys)
        model.viewModelScope.cancel()
        val reopened = open(FileConversationStore(folder.root, dispatcher))
        advanceUntilIdle()
        assertEquals(listOf("a", "b"), reopened.uiState.value.conversations.map { it.id })
        assertEquals("First", reopened.uiState.value.draftText)
        reopened.selectConversation("b")
        assertEquals("Second", reopened.uiState.value.draftText)
        assertEquals(listOf(photo), reopened.uiState.value.stagedAttachments)
    }

    @Test fun openingThePendingDeleteRestoresTheSurvivingDraftNotTheDeletedText() = runTest(dispatcher) {
        val model = start()
        model.updateDraft("Keep")
        holdDelete(model)
        model.selectConversation("c")
        model.updateDraft("Remove")
        assertTrue(model.addStagedAttachment(photo))
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()

        assertEquals("a", model.uiState.value.activeConversationId)
        assertEquals("Keep", model.uiState.value.draftText)
        assertTrue(model.uiState.value.stagedAttachments.isEmpty())
        assertEquals(listOf(photo.localUri), removed)
        assertEquals(mapOf("a" to "Keep"), drafts.load().mapValues { it.value.text })
    }

    @Test fun switchingToTemporaryDuringDeleteNeverMovesItsDraftIntoASavedChat() = runTest(dispatcher) {
        val model = start()
        model.updateDraft("Saved")
        holdDelete(model)
        model.startTemporaryChat()
        model.updateDraft("Not stored")
        assertTrue(model.addStagedAttachment(photo))
        release.complete(Unit)
        advanceUntilIdle()

        assertTrue(model.uiState.value.isTemporaryChat)
        assertEquals("Not stored", model.uiState.value.draftText)
        assertEquals(mapOf("a" to "Saved"), drafts.load().mapValues { it.value.text })
        assertTrue(drafts.load().values.all { it.attachments.isEmpty() })
        model.leaveTemporaryChat()
        assertEquals("Saved", model.uiState.value.draftText)
        assertEquals(listOf(photo.localUri), removed)
    }

    @Test fun failedDeleteRetainsTheOriginalFilesAndTheNewlySelectedDraft() = runTest(dispatcher) {
        val model = start(fail = true)
        model.updateDraft("First")
        assertTrue(model.addStagedAttachment(photo))
        holdDelete(model, "a")
        model.selectConversation("b")
        model.updateDraft("Second")
        release.complete(Unit)
        advanceUntilIdle()

        assertEquals("b", model.uiState.value.activeConversationId)
        assertEquals("Second", model.uiState.value.draftText)
        assertTrue(model.uiState.value.notice.orEmpty().contains("save"))
        assertTrue(removed.isEmpty())
        assertEquals(listOf(photo), drafts.load()["a"]?.attachments)
        assertEquals(listOf("a", "b", "c"), history.loadConversations().map { it.id })
    }

    @Test fun aFailedDeleteKeepsThePhotosStillBeingAdded() = runTest(dispatcher) {
        val model = start(fail = true)
        val gate = CompletableDeferred<Unit>()
        val import = model.importPhotos("a", 1) {
            gate.await()
            AttachmentImportResult.Success(photo)
        }
        runCurrent()
        holdDelete(model, "a")
        release.complete(Unit)
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(import.isCompleted && !import.isCancelled)
        assertEquals(listOf(photo), model.uiState.value.stagedAttachments)
        assertTrue(removed.isEmpty())
    }

    @Test fun deletingTheOriginalSelectionDoesNotSwitchAwayFromTheNewerOne() = runTest(dispatcher) {
        val model = start()
        holdDelete(model, "a")
        model.selectConversation("c")
        model.updateDraft("Third")
        release.complete(Unit)
        advanceUntilIdle()

        assertEquals("c", model.uiState.value.activeConversationId)
        assertEquals(mapOf("c" to "Third"), drafts.load().mapValues { it.value.text })
    }

    @Test fun archivingEveryOtherChatDuringTheDeleteOpensANewChat() = runTest(dispatcher) {
        val model = start()
        model.selectConversation("c")
        holdDelete(model)
        model.setArchived("a", true)
        model.setArchived("b", true)
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()

        val state = model.uiState.value
        val open = state.conversations.single { it.id == state.activeConversationId }
        assertTrue(!open.archived && !open.temporary && open.id !in setOf("a", "b", "c"))
        assertEquals(setOf("a", "b"), state.conversations.filter { it.archived }.map { it.id }.toSet())
    }

    @Test fun twoQueuedDeletesDoNotBringBackTheFirstChat() = runTest(dispatcher) {
        val model = start()
        model.updateDraft("First")
        holdDelete(model)
        model.deleteConversation("b")
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("a"), history.loadConversations().map { it.id })
        assertEquals(listOf("a"), model.uiState.value.conversations.map { it.id })
        assertEquals("First", model.uiState.value.draftText)
    }
}
