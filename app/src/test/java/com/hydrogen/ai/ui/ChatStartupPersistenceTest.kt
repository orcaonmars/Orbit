package com.hydrogen.ai.ui

import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatStartupPersistenceTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    private suspend fun TestScope.exercise(expectNewChat: Boolean = false, trigger: (ChatViewModel) -> Unit) {
        val original = listOf(Conversation("existing", "Existing history", 1L, 2L,
            messages = listOf(ChatMessage("u", "u", MessageRole.USER, "Saved before startup", 1L))))
        val root = java.nio.file.Files.createTempDirectory("orbit-startup-store").toFile()
        val backing = FileConversationStore(root, dispatcher)
        backing.saveConversations(original)
        var writes = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val store = object : ConversationStore by backing {
            override suspend fun loadConversations(): List<Conversation> {
                val snapshot = backing.loadConversations()
                entered.complete(Unit)
                release.await()
                return snapshot
            }
            override suspend fun saveConversations(conversations: List<Conversation>) { backing.saveConversations(conversations); writes++ }
        }
        val config = RelayConfig(baseUrl = "http://127.0.0.1:1", modelId = "synthetic")
        val cfg = object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) { }
        }
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "synthetic")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit) = ChatDispatchResult.Success("reply", config.modelId)
        }
        val vm = ChatViewModel(store, cfg, InMemoryRelayCredentialStore(mapOf(config.route to "synthetic-key")), backend) { 1000L }
        try {
            runCurrent()
            assertTrue(entered.isCompleted)
            assertTrue(vm.uiState.value.isLoading)
            trigger(vm)
            runCurrent()
            assertEquals("A pre-load action must not replace all saved history", original, backing.loadConversations())
            assertEquals(0, writes)
            release.complete(Unit)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isLoading)
            val saved = backing.loadConversations()
            assertTrue(saved.contains(original.single()))
            assertEquals(if (expectNewChat) 2 else 1, saved.size)
            if (expectNewChat) assertNotEquals("existing", vm.uiState.value.activeConversationId)
            else assertEquals("existing", vm.uiState.value.activeConversationId)
        } finally { release.complete(Unit); advanceUntilIdle(); root.deleteRecursively() }
    }
    @Test fun newChatCannotOverwriteHistoryBeforeStartupLoadCompletes() = runTest(dispatcher) { exercise(expectNewChat = true) { it.createNewConversation() } }
    @Test fun sendCannotOverwriteHistoryBeforeStartupLoadCompletes() = runTest(dispatcher) { exercise { it.updateDraft("Early draft"); it.sendMessage() } }
}
