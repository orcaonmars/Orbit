package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelSaveFailureTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(testDispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class FailingStore(
        var failSaves: Boolean = true,
        private val initial: List<Conversation> = emptyList()
    ) : ConversationStore {
        var attempts = 0
        override suspend fun loadConversations(): List<Conversation> = initial
        override suspend fun saveConversations(conversations: List<Conversation>) {
            attempts++
            if (failSaves) throw IOException("No space left on device")
        }
    }

    private class FakeConfigStore(private var config: RelayConfig) : RelayConfigStore {
        override fun loadConfig() = config
        override fun saveConfig(config: RelayConfig) { this.config = config }
    }

    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
            RelayHealthResult.Reachable(authenticated = true, detail = "ok")

        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ) = ChatDispatchResult.Success(
            assistantText = "Finished reply", modelId = config.modelId, wasStreamed = false, usedVision = false
        )
    }

    private val deletedFiles = mutableListOf<String>()

    private fun vm(store: ConversationStore) = ChatViewModel(
        store,
        FakeConfigStore(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")),
        InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key")),
        backend,
        onDeleteLocalAttachment = { deletedFiles += it }
    ) { 500L }

    @Test
    fun startupFinishesLoadingEvenWhenFirstSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore())
        advanceUntilIdle()
        val state = model.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.conversations.isNotEmpty())
        assertNotNull(state.notice)
        assertEquals(SAVE_NOTICE, state.notice)
    }

    @Test
    fun launchedSaveSiteDoesNotCrashAndKeepsInMemoryChats() = runTest(testDispatcher) {
        val store = FailingStore()
        val model = vm(store)
        advanceUntilIdle()
        model.clearNotice()
        val before = model.uiState.value.conversations.size
        model.createNewConversation()
        advanceUntilIdle()
        val state = model.uiState.value
        assertEquals(before + 1, state.conversations.size)
        assertEquals(SAVE_NOTICE, state.notice)
    }

    @Test
    fun finishedReplyStaysVisibleAndUserIsToldWhenSaveFails() = runTest(testDispatcher) {
        val store = FailingStore()
        val model = vm(store)
        advanceUntilIdle()
        model.clearNotice()
        model.updateDraft("hello")
        model.sendMessage()
        advanceUntilIdle()
        val texts = model.uiState.value.activeConversation!!.messages.map { it.content }
        assertTrue(texts.contains("Finished reply"))
        assertEquals(SAVE_NOTICE, model.uiState.value.notice)
    }

    private fun chatWithPhoto(id: String) = Conversation(
        id = id, title = "Chat $id", createdAtEpochMs = 1L, updatedAtEpochMs = 2L,
        messages = listOf(
            ChatMessage(
                id = "m-$id", correlationId = "c-$id", role = MessageRole.USER, content = "look",
                createdAtEpochMs = 2L,
                attachments = listOf(AttachmentManifestItem("a-$id", "p.png", "image/png", 1L, "file:/tmp/$id.png"))
            )
        )
    )

    @Test
    fun deleteOneChatKeepsChatAndFilesWhenSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore(initial = listOf(chatWithPhoto("one"))))
        advanceUntilIdle()
        model.clearNotice()
        model.deleteConversation("one")
        advanceUntilIdle()
        assertTrue(deletedFiles.isEmpty())
        assertTrue(model.uiState.value.conversations.any { it.id == "one" })
        assertEquals(SAVE_NOTICE, model.uiState.value.notice)
    }

    @Test
    fun deleteOneChatPreservesInProgressEditWhenSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore(initial = listOf(chatWithPhoto("one"))))
        advanceUntilIdle()
        model.updateDraft("pre-edit draft")
        model.startEditingMessage("m-one")
        model.updateDraft("edited message")
        model.clearNotice()
        model.deleteConversation("one")
        advanceUntilIdle()
        val state = model.uiState.value
        assertTrue(deletedFiles.isEmpty())
        assertTrue(state.conversations.any { it.id == "one" })
        assertEquals("m-one", state.editingMessageId)
        assertEquals("edited message", state.draftText)
        assertEquals("pre-edit draft", state.draftBeforeEdit?.text)
        assertEquals(SAVE_NOTICE, state.notice)
    }

    @Test
    fun deleteOneChatClearsEditAndDeletesFilesWhenSaveWorks() = runTest(testDispatcher) {
        val model = vm(FailingStore(failSaves = false, initial = listOf(chatWithPhoto("one"))))
        advanceUntilIdle()
        model.updateDraft("pre-edit draft")
        model.startEditingMessage("m-one")
        model.updateDraft("edited message")
        model.deleteConversation("one")
        advanceUntilIdle()
        val state = model.uiState.value
        assertEquals(null, state.editingMessageId)
        assertEquals(null, state.draftBeforeEdit)
        assertTrue(state.conversations.none { it.id == "one" })
        assertEquals(listOf("file:/tmp/one.png"), deletedFiles)
    }

    @Test
    fun deleteAllReportsNotClearedAndKeepsFilesWhenSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore(initial = listOf(chatWithPhoto("one"))))
        advanceUntilIdle()
        var result: Boolean? = null
        var cleanupAttempted = false
        model.deleteAllLocalData(onDeleteScreenData = { cleanupAttempted = true }) { result = it }
        advanceUntilIdle()
        assertEquals(false, result)
        assertFalse(cleanupAttempted)
        assertTrue(deletedFiles.isEmpty())
        assertTrue(model.uiState.value.conversations.any { it.id == "one" })
        assertEquals(
            "Couldn't delete your chats because they couldn't be saved. " +
                "Saved keys and connection settings were cleared.",
            model.uiState.value.notice
        )
        assertFalse(model.uiState.value.hasToken)
        assertFalse(model.uiState.value.readiness.configured)
    }

    @Test
    fun deleteAllReportsClearedWhenSaveWorks() = runTest(testDispatcher) {
        val model = vm(FailingStore(failSaves = false, initial = listOf(chatWithPhoto("one"))))
        advanceUntilIdle()
        var result: Boolean? = null
        model.deleteAllLocalData { result = it }
        advanceUntilIdle()
        assertEquals(true, result)
        assertEquals("All local data deleted.", model.uiState.value.notice)
    }

    @Test
    fun deleteAllReportsPartialFailureButStillAttemptsOtherCleanup() = runTest(testDispatcher) {
        val model = vm(FailingStore(failSaves = false, initial = listOf(chatWithPhoto("one"))))
        advanceUntilIdle()
        var result: Boolean? = null
        var screenCleanupAttempted = false
        model.deleteAllLocalData(onDeleteScreenData = {
            screenCleanupAttempted = true
            throw IOException("Cannot remove cache")
        }) { result = it }
        advanceUntilIdle()
        assertEquals(false, result)
        assertTrue(screenCleanupAttempted)
        assertTrue(deletedFiles.isNotEmpty())
        assertTrue(model.uiState.value.conversations.single().messages.isEmpty())
        assertTrue(model.uiState.value.notice.orEmpty().contains("Some local data couldn't be deleted"))
    }

    @Test
    fun archiveAndMoveKeepSaveNoticeWhenSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore(initial = listOf(chatWithPhoto("one").copy(pinned = true), chatWithPhoto("two"))))
        advanceUntilIdle()
        model.updateDraft("keep this draft")
        model.setArchived("one", true)
        advanceUntilIdle()
        val state = model.uiState.value
        val one = state.conversations.first { it.id == "one" }
        assertEquals(SAVE_NOTICE, state.notice)
        assertEquals("one", state.activeConversationId)
        assertEquals("keep this draft", state.draftText)
        assertEquals(2, state.conversations.size)
        assertFalse(one.archived)
        assertTrue(one.pinned)
        assertEquals(listOf("look"), one.messages.map { it.content })
    }

    @Test
    fun archiveUpdatesStateAndOpensNewChatWhenSaveWorks() = runTest(testDispatcher) {
        val model = vm(FailingStore(failSaves = false, initial = listOf(chatWithPhoto("one").copy(pinned = true), chatWithPhoto("two"))))
        advanceUntilIdle()
        model.setArchived("one", true)
        advanceUntilIdle()
        val state = model.uiState.value
        val one = state.conversations.first { it.id == "one" }
        assertTrue(one.archived)
        assertFalse(one.pinned)
        assertTrue(state.activeConversationId != "one")
        assertEquals("Chat archived. Find it under Archived chats.", state.notice)
    }

    @Test
    fun moveToProjectKeepsStateWhenSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore(initial = listOf(chatWithPhoto("one"), chatWithPhoto("two"))))
        advanceUntilIdle()
        val projectId = model.createProject("Work")!!
        advanceUntilIdle()
        model.clearNotice()
        model.updateDraft("keep this draft")
        model.moveToProject("one", projectId)
        advanceUntilIdle()
        val state = model.uiState.value
        val one = state.conversations.first { it.id == "one" }
        assertEquals(SAVE_NOTICE, state.notice)
        assertEquals("one", state.activeConversationId)
        assertEquals("keep this draft", state.draftText)
        assertEquals(null, one.projectId)
        assertEquals(listOf("look"), one.messages.map { it.content })
    }

    @Test
    fun moveToProjectUpdatesStateWhenSaveWorks() = runTest(testDispatcher) {
        val model = vm(FailingStore(failSaves = false, initial = listOf(chatWithPhoto("one"), chatWithPhoto("two"))))
        advanceUntilIdle()
        val projectId = model.createProject("Work")!!
        advanceUntilIdle()
        model.moveToProject("one", projectId)
        advanceUntilIdle()
        val state = model.uiState.value
        val one = state.conversations.first { it.id == "one" }
        assertEquals(projectId, one.projectId)
        assertEquals("Moved to Work.", state.notice)
    }

    private companion object {
        const val SAVE_NOTICE = "Couldn't save your chats. Free up storage and try again."
    }
}
