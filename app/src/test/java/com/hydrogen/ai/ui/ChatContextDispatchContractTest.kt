package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatContextDispatchContractTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    private fun msg(id: String, text: String, role: MessageRole = MessageRole.USER) = ChatMessage(id, id, role, text, 1L)
    private fun vm(config: RelayConfig, messages: List<ChatMessage>, system: String = "", captured: MutableList<ChatDispatchRequest> = mutableListOf()): ChatViewModel {
        var chats = listOf(Conversation("contract", "Synthetic context", 1L, 2L, route = config.route, modelId = config.modelId, messages = messages, systemPrompt = system,
            preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(config)))
        val store = object : ConversationStore {
            override suspend fun loadConversations() = chats
            override suspend fun saveConversations(conversations: List<Conversation>) { chats = conversations }
        }
        val cfg = object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) { }
        }
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "synthetic")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                captured += request
                return ChatDispatchResult.Success("reply", config.modelId)
            }
        }
        return ChatViewModel(store, cfg, InMemoryRelayCredentialStore(mapOf(config.route to "synthetic-key")), backend) { 1000L }
    }

    @Test fun previewDroppedCountMatchesConfiguredTokenLimitOnActualSend() = runTest(dispatcher) {
        val config = RelayConfig(baseUrl = "http://localhost:1234", modelId = "synthetic", maxContextTokensBudget = HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS)
        val captures = mutableListOf<ChatDispatchRequest>()
        val vm = vm(config, listOf(msg("old", "x".repeat(16_000)), msg("answer", "y".repeat(16_000), MessageRole.ASSISTANT)), captured = captures)
        advanceUntilIdle()
        vm.updateDraft("Latest")
        val preview = vm.contextUsage()
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(1, captures.size)
        assertEquals(1, captures.single().messages.count { it.role != MessageRole.SYSTEM })
        assertEquals(2, preview.droppedMessages)
        assertEquals(HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS.toLong(), preview.budgetTokens)
    }

    @Test fun previewAccountsForComposedInstructionsAndBlocksOversizedCurrentTurn() = runTest(dispatcher) {
        val config = RelayConfig(baseUrl = "http://localhost:1234", modelId = "synthetic", maxContextTokensBudget = 100)
        val captures = mutableListOf<ChatDispatchRequest>()
        val vm = vm(config, emptyList(), system = "Instructions " + "x".repeat(1000), captured = captures)
        advanceUntilIdle()
        vm.updateDraft("Latest")
        val preview = vm.contextUsage()
        vm.sendMessage()
        advanceUntilIdle()
        assertTrue(captures.isEmpty())
        assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, vm.uiState.value.activeConversation!!.messages.last().error?.category)
        assertTrue("The composer must show the same over-limit state as Send", preview.overLimit)
    }

    @Test fun previewRecomputesOmittedPhotoMarksForTheNextSend() = runTest(dispatcher) {
        val photo = AttachmentManifestItem("photo", "synthetic.png", "image/png", 42L, "file:/synthetic", omittedFromRemote = true)
        val config = RelayConfig(baseUrl = "http://localhost:1234", modelId = "synthetic", maxContextTokensBudget = 100000)
        val captures = mutableListOf<ChatDispatchRequest>()
        val vm = vm(config, listOf(msg("old", "x".repeat(1000)).copy(attachments = listOf(photo)), msg("answer", "y".repeat(21000), MessageRole.ASSISTANT)), captured = captures)
        advanceUntilIdle()
        vm.updateDraft("Latest")
        val preview = vm.contextUsage()
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(1, captures.single().messages.count { it.role != MessageRole.SYSTEM })
        assertEquals(2, preview.droppedMessages)
    }

    @Test fun previewCountsTheNoteAboutFilesABackupCouldNotBringBack() = runTest(dispatcher) {
        val file = AttachmentManifestItem("photo", "synthetic.png", "image/png", 42L, "")
        val captures = mutableListOf<ChatDispatchRequest>()
        val vm = vm(RelayConfig(baseUrl = "http://localhost:1234", modelId = "synthetic"), listOf(
            msg("old", "First").copy(missingFiles = listOf(file)), msg("answer", "Reply", MessageRole.ASSISTANT)), captured = captures)
        advanceUntilIdle()
        vm.updateDraft("Latest")
        val preview = vm.contextUsage()
        vm.sendMessage()
        advanceUntilIdle()
        val sent = captures.single().messages
        assertTrue(sent.any { it.content.startsWith("First\n\n[Pagoda note:") })
        assertEquals(sent.sumOf { ContextWindowPolicy.estimatedCharsLong(it.content) }, preview.usedChars)
        assertEquals(0, preview.droppedMessages)
    }

    @Test fun sameLengthDraftEditsRecomputeWeightedCost() = runTest(dispatcher) {
        val vm = vm(RelayConfig(baseUrl = "http://localhost:1234", modelId = "synthetic"), emptyList())
        advanceUntilIdle()
        vm.updateDraft("hello")
        val ascii = vm.contextUsage()
        vm.updateDraft("你好世界你")
        assertEquals(ascii.usedChars + 15L, vm.contextUsage().usedChars)
    }

    @Test fun editingEarlierTurnPreviewsOnlyThePathThatWillBeSent() = runTest(dispatcher) {
        val captures = mutableListOf<ChatDispatchRequest>()
        val vm = vm(RelayConfig(baseUrl = "http://localhost:1234", modelId = "synthetic"),
            listOf(msg("question", "First"), msg("answer", "x".repeat(50000), MessageRole.ASSISTANT)), captured = captures)
        advanceUntilIdle()
        vm.startEditingMessage("question")
        vm.updateDraft("Edited question")
        assertEquals(0, vm.contextUsage().droppedMessages)
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("Edited question"), captures.single().messages.filter { it.role != MessageRole.SYSTEM }.map { it.content })
    }
}
