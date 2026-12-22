package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.encode
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A chat with messages and no saved service sends nothing until the person picks a model or keeps the current one. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatWithoutSavedModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val current = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "current")
    private val other = current.copy(modelId = "other")
    private val sentTo = mutableListOf<String>()
    private val models = mutableListOf<ChatViewModel>()

    @Before fun start() { Dispatchers.setMain(dispatcher) }
    @After fun stop() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun model(root: File, config: RelayConfig = current) = ChatViewModel(
        FileConversationStore(root, dispatcher),
        object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) = Unit
        },
        InMemoryRelayCredentialStore(),
        object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("unused")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                sentTo += config.modelId
                return ChatDispatchResult.Success("Answer", config.modelId)
            }
        }
    ).also { models += it }

    private fun chat(id: String, saved: RelayConfig? = null) = Conversation(id, id, 1, if (saved == null) 1 else 9, messages = listOf(
        ChatMessage("$id-q", "c", MessageRole.USER, "Question", 1),
        ChatMessage("$id-a", "c", MessageRole.ASSISTANT, "Reply", 2)
    ), preferredConnection = saved?.let { ChatConnectionPreference.capture(it) })

    private fun open(vm: ChatViewModel) = vm.uiState.value.activeConversation!!

    @Test fun anOldChatWaitsForAChoiceAndKeepsItAfterReopening() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(chat("old"), chat("elsewhere", other)))
        val vm = model(root)
        advanceUntilIdle()
        // The chat opened first uses another model, which is what an old chat would silently inherit.
        vm.selectConversation("elsewhere")
        vm.selectConversation("old")
        assertTrue(vm.uiState.value.needsConnectionChoice)
        assertEquals("other", vm.uiState.value.relayConfig.modelId)

        vm.updateDraft("Follow-up")
        vm.sendMessage()
        vm.retryMessage("old-a")
        vm.compareWith("third")
        advanceUntilIdle()
        assertTrue(sentTo.isEmpty())
        assertEquals("Follow-up", vm.uiState.value.draftText)
        assertEquals(listOf("old-q", "old-a"), open(vm).messages.map { it.id })
        assertEquals("Choose a model for this chat first. Nothing was sent.", vm.uiState.value.notice)

        vm.keepCurrentConnection()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.needsConnectionChoice)
        assertTrue("Choosing sends nothing by itself", sentTo.isEmpty())
        assertEquals("Follow-up", vm.uiState.value.draftText)

        val reopened = model(root)
        advanceUntilIdle()
        reopened.selectConversation("old")
        assertFalse(reopened.uiState.value.needsConnectionChoice)
        assertEquals("other", reopened.uiState.value.relayConfig.modelId)
        reopened.updateDraft("Follow-up")
        reopened.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("other"), sentTo)
    }

    @Test fun aRestoredBackupWaitsForAChoiceToo() = runTest(dispatcher) {
        val root = folder.newFolder()
        val backup = ChatBackupCodec.encode(listOf(chat("restored", other)), 1L)
        val vm = model(root)
        advanceUntilIdle()
        vm.importBackup({ backup.byteInputStream() }, review = { RestoreChoice() }) {}.join()
        vm.selectConversation("restored")
        assertTrue(vm.uiState.value.needsConnectionChoice)
        vm.updateDraft("Hello")
        vm.sendMessage()
        advanceUntilIdle()
        assertTrue(sentTo.isEmpty())
        vm.keepCurrentConnection()
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("current"), sentTo)
        assertEquals(MessageStatus.COMPLETED, open(vm).messages.last().status)
    }

    @Test fun pickingAnotherModelIsAChoiceButSearchAndReasoningAreNot() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(chat("old")))
        val vm = model(root)
        advanceUntilIdle()
        vm.setWebSearch(false)
        vm.setReasoningMode(vm.uiState.value.relayConfig.reasoningMode)
        assertTrue(vm.uiState.value.needsConnectionChoice)
        assertNull(open(vm).preferredConnection)
        vm.saveRelaySettings(current.route, current.baseUrl, "picked", null, 4000, 4, true, true, false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.needsConnectionChoice)
        assertEquals("picked", open(vm).preferredConnection?.modelId)
    }

    /** What the saved connections in provider settings do with the model already in use. */
    @Test fun savingTheSameModelAgainInSettingsIsAChoiceToo() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(chat("old")))
        val vm = model(root)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.needsConnectionChoice)
        vm.saveRelaySettings(current.route, current.baseUrl, current.modelId, null, 4000, 4, true, true, false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.needsConnectionChoice)
        assertTrue(sentTo.isEmpty())
    }

    @Test fun aNewChatNeverAsksEvenIfItWasMadeBeforeAServiceWasSetUp() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(
            Conversation("empty", "New chat", 1, 2)))
        val vm = model(root)
        advanceUntilIdle()
        for (id in listOf("empty", null)) {
            if (id == null) vm.createNewConversation() else vm.selectConversation(id)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.needsConnectionChoice)
            sentTo.clear()
            repeat(2) {
                vm.updateDraft("Message $it")
                vm.sendMessage()
                advanceUntilIdle()
                assertFalse(vm.uiState.value.needsConnectionChoice)
            }
            assertEquals(listOf("current", "current"), sentTo)
        }
    }
}
