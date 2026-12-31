package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelBranchTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setup() = Dispatchers.setMain(dispatcher)
    @After fun finish() = Dispatchers.resetMain()

    @Test fun branchNavigationRestoresDraftsAndDeletesOnlyTheLastAttachmentReference() = runTest(dispatcher) {
        val file = AttachmentManifestItem("file", "image.png", "image/png", 5L, "file:///private/image.png")
        val parent = Conversation("root", "Root", 1L, 2L, messages = listOf(
            ChatMessage("q", "turn", MessageRole.USER, "First question", 1L, attachments = listOf(file)),
            ChatMessage("a", "turn", MessageRole.ASSISTANT, "First answer", 2L)))
        var saved = listOf(parent, Conversation("outside", "Unrelated", 1L, 1L))
        val store = object : ConversationStore {
            override suspend fun loadConversations() = saved
            override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
        }
        val config = object : RelayConfigStore {
            override fun loadConfig() = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "fixture")
            override fun saveConfig(config: RelayConfig) = Unit
        }
        var sends = 0
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "fixture")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                sends++
                error("Switching a branch must not dispatch")
            }
        }
        val deleted = mutableListOf<String>()
        val creds = InMemoryRelayCredentialStore()
        val vm = ChatViewModel(store, config, creds, backend, onDeleteLocalAttachment = { deleted += it }) { 20L }
        try {
            advanceUntilIdle()
            vm.selectConversation(parent.id)
            vm.updateDraft("Root draft")
            vm.branchFrom("q")
            advanceUntilIdle()
            val branch = vm.uiState.value.activeConversation!!
            assertNotEquals(parent.id, branch.id)
            assertEquals(ConversationForkOrigin("root", "q"), branch.forkOrigin)
            assertEquals(listOf("First question"), branch.messages.map { it.content })
            vm.updateDraft("Branch draft")
            vm.switchBranch(parent.id)
            assertEquals("Root draft", vm.uiState.value.draftText)
            vm.switchBranch("outside")
            assertEquals(parent.id, vm.uiState.value.activeConversationId)
            vm.switchBranch(branch.id)
            assertEquals("Branch draft", vm.uiState.value.draftText)
            assertEquals(0, sends)
            assertEquals(parent.messages, saved.single { it.id == parent.id }.messages)
            vm.deleteConversation(parent.id)
            advanceUntilIdle()
            assertTrue(deleted.isEmpty())
            assertEquals(listOf(branch.id), ConversationBranchTree.rows(saved, branch.id).map { it.chatId })
            vm.deleteConversation(branch.id)
            advanceUntilIdle()
            assertEquals(listOf(file.localUri), deleted)
            assertEquals(0, sends)
        } finally { vm.viewModelScope.cancel() }
    }
}
