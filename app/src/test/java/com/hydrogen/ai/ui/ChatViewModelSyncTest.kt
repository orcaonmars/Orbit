package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatConnectionPreference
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
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What a synced version from a paired PC may and may not do to the chats on this phone. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelSyncTest {
    private val testDispatcher = StandardTestDispatcher()
    @Before fun setUp() = Dispatchers.setMain(testDispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class Store(private val initial: List<Conversation>) : ConversationStore {
        var saved = initial
        var fail = false
        var duringSave: () -> Unit = {}
        override suspend fun loadConversations() = initial
        override suspend fun saveConversations(conversations: List<Conversation>) {
            if (fail) throw IOException("No space left on device")
            duringSave()
            saved = conversations
        }
    }

    private val reply = CompletableDeferred<Unit>()
    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "ok")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            reply.await()
            return ChatDispatchResult.Success("Done", config.modelId, wasStreamed = false, usedVision = false)
        }
    }

    private fun message(id: String, text: String) = ChatMessage(id, id, MessageRole.USER, text, 1L)
    private val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")
    private val garden = Conversation("garden", "Garden", 1L, 1L, messages = listOf(message("u1", "Beans?")),
        preferredConnection = ChatConnectionPreference.capture(config))
    private val other = Conversation("other", "Other", 1L, 2L, messages = listOf(message("o1", "Hi")))

    private fun vm(store: Store) = ChatViewModel(store, object : RelayConfigStore {
        override fun loadConfig() = config
        override fun saveConfig(config: RelayConfig) = Unit
    }, InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key")), backend) { 500L }

    private fun Conversation.plus(id: String, text: String) = copy(messages = messages + message(id, text), updatedAtEpochMs = 500L)
    private fun ChatViewModel.chat(id: String) = uiState.value.conversations.firstOrNull { it.id == id }

    @Test fun savesAndShowsAVersionWithoutChangingTheOpenChatOrDraft() = runTest(testDispatcher) {
        val store = Store(listOf(garden, other))
        val model = vm(store)
        assertNull(model.syncChats.all())
        advanceUntilIdle()
        model.selectConversation("other")
        model.updateDraft("Half a thought")
        val seen = model.chat("garden")!!
        assertTrue(model.syncChats.save(seen, seen.plus("u2", "Peas?")))
        assertTrue(model.syncChats.save(null, garden.copy(id = "new")))
        assertEquals("Peas?", store.saved.first { it.id == "garden" }.messages.last().content)
        assertEquals("Peas?", model.chat("garden")!!.messages.last().content)
        assertEquals(3, model.uiState.value.conversations.size)
        assertEquals("other", model.uiState.value.activeConversationId)
        assertEquals("Half a thought", model.uiState.value.draftText)
    }

    @Test fun refusesAVersionBuiltOnAnOlderChat() = runTest(testDispatcher) {
        val model = vm(Store(listOf(garden, other)))
        advanceUntilIdle()
        val seen = model.chat("garden")!!
        model.renameConversation("garden", "Renamed")
        advanceUntilIdle()
        assertFalse(model.syncChats.save(seen, seen.plus("u2", "Peas?")))
        assertFalse(model.syncChats.save(null, garden))
        assertEquals("Renamed", model.chat("garden")!!.title)
        assertEquals(1, model.chat("garden")!!.messages.size)
    }

    @Test fun waitsForARunningReplyAndAnOpenEdit() = runTest(testDispatcher) {
        val model = vm(Store(listOf(garden, other)))
        advanceUntilIdle()
        model.selectConversation("garden")
        model.updateDraft("Next")
        model.sendMessage()
        testScheduler.runCurrent()
        assertTrue(model.syncChats.busy("garden"))
        assertFalse(model.syncChats.busy("other"))
        val seen = model.chat("garden")!!
        assertFalse(model.syncChats.save(seen, seen.plus("u9", "Late")))
        reply.complete(Unit)
        advanceUntilIdle()
        assertFalse(model.syncChats.busy("garden"))
        model.startEditingMessage("u1")
        assertTrue(model.syncChats.busy("garden"))
    }

    @Test fun aMessageSentDuringTheWriteWins() = runTest(testDispatcher) {
        val store = Store(listOf(garden, other))
        val model = vm(store)
        advanceUntilIdle()
        model.selectConversation("garden")
        model.updateDraft("Sent meanwhile")
        val seen = model.chat("garden")!!
        store.duringSave = { store.duringSave = {}; model.sendMessage() }
        assertFalse(model.syncChats.save(seen, seen.plus("u9", "From the PC")))
        reply.complete(Unit)
        advanceUntilIdle()
        for (chat in listOf(model.chat("garden")!!, store.saved.first { it.id == "garden" })) {
            assertTrue(chat.messages.any { it.content == "Sent meanwhile" })
            assertFalse(chat.messages.any { it.content == "From the PC" })
        }
    }

    /** A chat held with a local model on the PC must not reach another service unasked. */
    @Test fun aChatFromThePcAsksForAModelBeforeAnythingIsSent() = runTest(testDispatcher) {
        val model = vm(Store(listOf(other)))
        advanceUntilIdle()
        assertTrue(model.syncChats.save(null, garden.copy(preferredConnection = null)))
        model.selectConversation("garden")
        model.updateDraft("Next")
        model.sendMessage()
        advanceUntilIdle()
        assertFalse(model.uiState.value.isSending)
        assertEquals(1, model.chat("garden")!!.messages.size)
        assertEquals("Next", model.uiState.value.draftText)
    }

    @Test fun aConflictAndTheSyncedVersionAreSavedTogetherAndRenameClearsTheLabel() = runTest(testDispatcher) {
        val store = Store(listOf(garden, other))
        val model = vm(store)
        advanceUntilIdle()
        val seen = model.chat("garden")!!
        val remote = seen.copy(title = "Balcony")
        val local = seen.copy(id = "copy", syncConflict = true)
        store.fail = true
        assertFalse(model.syncChats.save(seen, remote, local))
        assertEquals("Garden", model.chat("garden")!!.title)
        assertNull(model.chat("copy"))
        store.fail = false
        assertFalse(model.syncChats.save(seen, remote, local.copy(id = "other")))
        assertTrue(model.syncChats.save(seen, remote, local))
        assertEquals(store.saved, model.uiState.value.conversations)
        assertTrue(store.saved.single { it.id == "copy" }.syncConflict)
        assertEquals("Balcony", model.chat("garden")!!.title)
        model.renameConversation(local.id, "My plan")
        advanceUntilIdle()
        assertFalse(model.chat("copy")!!.syncConflict)
        assertFalse(store.saved.single { it.id == "copy" }.syncConflict)
    }

    @Test fun aFailedWriteChangesNothing() = runTest(testDispatcher) {
        val store = Store(listOf(garden, other))
        val model = vm(store)
        advanceUntilIdle()
        store.fail = true
        val seen = model.chat("garden")!!
        assertFalse(model.syncChats.save(seen, seen.plus("u2", "Peas?")))
        assertEquals(1, model.chat("garden")!!.messages.size)
    }
}
