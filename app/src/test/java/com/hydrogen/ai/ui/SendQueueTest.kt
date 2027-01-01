package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Messages written while a reply is on its way. */
@OptIn(ExperimentalCoroutinesApi::class)
class SendQueueTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<ChatViewModel>()
    private val replies = mutableListOf<CompletableDeferred<ChatDispatchResult>>()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { models.forEach { it.viewModelScope.cancel() }; dispatcher.scheduler.advanceUntilIdle(); Dispatchers.resetMain() }

    private fun model(root: File): ChatViewModel {
        val config = RelayConfig(baseUrl = "http://127.0.0.1:1", modelId = "synthetic")
        val store = object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) { }
        }
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "synthetic")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit) =
                CompletableDeferred<ChatDispatchResult>().also { replies += it }.await()
        }
        return ChatViewModel(FileConversationStore(root, dispatcher), store,
            InMemoryRelayCredentialStore(mapOf(config.route to "synthetic-key")), backend,
            draftStore = FileChatDraftStore(root, dispatcher)) { 1000L }.also { models += it }
    }
    private suspend fun started(root: File = folder.newFolder()): ChatViewModel {
        FileConversationStore(root, dispatcher).saveConversations(listOf(Conversation("a", "A", 1L, 20L), Conversation("b", "B", 1L, 10L)))
        return model(root).also { dispatcher.scheduler.advanceUntilIdle(); it.updateDraft("first"); it.sendMessage(); dispatcher.scheduler.advanceUntilIdle() }
    }
    private fun ChatViewModel.queue(text: String): String { updateDraft(text); return checkNotNull(queueDraft()) }
    private fun ChatViewModel.waiting() = uiState.value.queued.map { it.text }
    private fun ChatViewModel.asked() = uiState.value.conversations.first { it.id == "a" }.messages.filter { it.role == MessageRole.USER }.map { it.content }
    private fun answer() { replies.last().complete(ChatDispatchResult.Success("ok", "synthetic")); dispatcher.scheduler.advanceUntilIdle() }

    @Test fun eachWaitingMessageGoesAfterAFinishedReplyAndTheMessageBoxIsLeftAlone() = runTest(dispatcher) {
        val vm = started()
        vm.queue("second"); vm.queue("third")
        assertEquals("", vm.uiState.value.draftText)
        vm.updateDraft("still writing")
        answer()
        assertEquals(listOf("first", "second"), vm.asked()); assertEquals(listOf("third"), vm.waiting())
        assertEquals("still writing", vm.uiState.value.draftText)
        answer()
        assertEquals(listOf("first", "second", "third"), vm.asked()); assertTrue(vm.waiting().isEmpty())
        assertEquals(3, replies.size)
    }

    @Test fun afterStopOrAFailureNothingGoesByItself() = runTest(dispatcher) {
        val vm = started()
        val id = vm.queue("second")
        vm.cancelActiveSend(); advanceUntilIdle()
        assertEquals(listOf("first"), vm.asked()); assertEquals(listOf("second"), vm.waiting())
        vm.sendQueuedNow(id); advanceUntilIdle()
        assertEquals(listOf("first", "second"), vm.asked()); assertTrue(vm.waiting().isEmpty())
        vm.queue("third")
        replies.last().complete(ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.BAD_REQUEST_400, 400, "Not accepted.", "no", sourceLayer = "relay"))); advanceUntilIdle()
        assertEquals(listOf("third"), vm.waiting())
    }

    @Test fun sendNowStopsTheReplyAndGoesBeforeTheOthers() = runTest(dispatcher) {
        val vm = started()
        vm.queue("second"); val third = vm.queue("third")
        vm.sendQueuedNow(third); advanceUntilIdle()
        assertEquals(listOf("first", "third"), vm.asked()); assertEquals(listOf("second"), vm.waiting())
        assertTrue(vm.uiState.value.isSending)
    }

    @Test fun sendNowForARemovedMessageDoesNotStopTheCurrentReply() = runTest(dispatcher) {
        val vm = started()
        val removed = vm.queue("obsolete")
        vm.removeQueued(removed)
        vm.sendQueuedNow(removed)
        advanceUntilIdle()
        assertTrue("The active reply must still be running", vm.uiState.value.isSending)
        assertTrue(vm.waiting().isEmpty())
        answer()
        assertEquals(listOf("first"), vm.asked())
        assertEquals(MessageStatus.COMPLETED, vm.uiState.value.activeConversation!!.messages.last().status)
    }

    @Test fun sendNowForAnotherChatsRowCannotInterruptTheActiveReply() = runTest(dispatcher) {
        val vm = started()
        val queuedInA = vm.queue("wait in A")
        vm.selectConversation("b")
        advanceUntilIdle()
        vm.sendQueuedNow(queuedInA)
        advanceUntilIdle()
        assertTrue("Changing chats must not grant a stale action control of the reply", vm.uiState.value.isSending)
        assertEquals(listOf("wait in A"), vm.waiting())
        answer()
        assertEquals(listOf("first"), vm.asked())
        assertEquals(listOf("wait in A"), vm.waiting())
    }

    @Test fun editPutsItBackBeforeWhatIsWrittenAndRemoveDropsIt() = runTest(dispatcher) {
        val vm = started()
        val second = vm.queue("second"); val third = vm.queue("third")
        vm.updateDraft("more"); vm.editQueued(second)
        assertEquals("second\n\nmore", vm.uiState.value.draftText)
        vm.removeQueued(third)
        assertTrue(vm.waiting().isEmpty())
    }

    @Test fun waitingMessagesStayInTheirOwnChat() = runTest(dispatcher) {
        val vm = started()
        vm.queue("second"); vm.selectConversation("b"); advanceUntilIdle()
        answer()
        assertEquals(listOf("first"), vm.asked()); assertEquals(listOf("second"), vm.waiting())
        assertTrue(vm.uiState.value.conversations.first { it.id == "b" }.messages.isEmpty())
        vm.deleteConversation("a"); advanceUntilIdle()
        assertTrue(vm.waiting().isEmpty())
    }

    @Test fun aNoteToRememberDoesNotHoldUpTheRest() = runTest(dispatcher) {
        val vm = started()
        vm.queue("Remember that I like tea"); vm.queue("third")
        answer()
        assertEquals(listOf("first", "third"), vm.asked()); assertTrue(vm.waiting().isEmpty())
    }

    @Test fun theTwentyFirstMessageStaysInTheBox() = runTest(dispatcher) {
        val vm = started()
        repeat(20) { vm.queue("message $it") }
        vm.updateDraft("one more")
        assertNull(vm.queueDraft())
        assertEquals("one more", vm.uiState.value.draftText); assertEquals(QUEUE_FULL, vm.uiState.value.notice)
    }

    @Test fun waitingMessagesAreKeptWhenOrbitClosesAndThenWaitForATap() = runTest(dispatcher) {
        val root = folder.newFolder(); val vm = started(root)
        vm.queue("second"); vm.queue("third"); advanceUntilIdle()
        vm.viewModelScope.cancel(); advanceUntilIdle()
        val again = model(root); advanceUntilIdle()
        assertEquals(listOf("second", "third"), again.waiting()); assertEquals(1, replies.size)
        again.sendQueuedNow(again.uiState.value.queued.first().id); advanceUntilIdle()
        assertEquals(listOf("first", "second"), again.asked())
    }
}
