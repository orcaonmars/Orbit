package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

/** Counts work in the production startup and draft observer, not host scheduling time. */
@OptIn(ExperimentalCoroutinesApi::class)
class StartupPerformanceBudgetTest {
    @Test fun coldRestoreVisitsEachDurableMessageOnceAndTypingDoesNotRevisitHistory() = runTest {
        val chatCount = 2_000
        val rows = 50
        var reads = 0
        val history = List(chatCount) { chat ->
            val messages = List(rows) { row ->
                val id = "$chat-$row"
                val role = if (row % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
                ChatMessage(id, id, role, "Row $id", row.toLong())
            }
            val measured = object : AbstractList<ChatMessage>() {
                override val size = messages.size
                override fun get(index: Int): ChatMessage {
                    reads++
                    return messages[index]
                }
            }
            Conversation("chat-$chat", "Chat $chat", 1, 2, messages = measured, archived = chat % 2 == 1)
        }
        val drafts = history.associate { it.id to StoredChatDraft(it.title) } +
            ("missing" to StoredChatDraft("Keep for recovery"))
        val storage = InMemoryChatDraftStore(drafts)
        var historyLoads = 0
        val conversations = object : ConversationStore {
            override suspend fun loadConversations() = history.also { historyLoads++ }
            override suspend fun saveConversations(conversations: List<Conversation>) =
                error("Intact history must not be rewritten")
        }
        val config = object : RelayConfigStore {
            override fun loadConfig() = RelayConfig()
            override fun saveConfig(config: RelayConfig) = Unit
        }
        val offline = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Unexpected check")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig,
                bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit) = error("Unexpected send")
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = ChatViewModel(conversations, config, InMemoryRelayCredentialStore(), offline, draftStore = storage)
            try {
                advanceUntilIdle()
                val state = vm.uiState.value
                val startupReads = reads
                assertFalse(state.isLoading)
                assertEquals(1, historyLoads)
                assertEquals(chatCount, state.conversations.size)
                assertEquals("Chat 0", state.draftText)
                assertEquals(chatCount - 1, state.parkedDrafts.size)
                assertEquals("Chat 1999", state.parkedDrafts["chat-1999"]?.text)
                assertFalse("Unmatched drafts stay private", "missing" in state.parkedDrafts)
                repeat(3) { vm.updateDraft("Edit $it"); advanceUntilIdle() }
                val typingReads = reads - startupReads
                assertEquals(drafts + ("chat-0" to StoredChatDraft("Edit 2")), storage.load())
                println("ORBIT_STARTUP chats=$chatCount rows=$rows startupReads=$startupReads typingReads=$typingReads")
                assertTrue("Cold restore visited $startupReads messages", startupReads <= chatCount * rows)
                assertEquals("Typing revisited saved rows", 0, typingReads)
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
