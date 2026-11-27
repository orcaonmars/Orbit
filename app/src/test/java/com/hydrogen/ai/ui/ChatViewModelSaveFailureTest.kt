package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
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

    private class FailingStore(var failSaves: Boolean = true) : ConversationStore {
        var attempts = 0
        override suspend fun loadConversations(): List<Conversation> = emptyList()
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

    private fun vm(store: ConversationStore) = ChatViewModel(
        store,
        FakeConfigStore(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")),
        InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key")),
        backend
    ) { 500L }

    @Test
    fun startupFinishesLoadingEvenWhenFirstSaveFails() = runTest(testDispatcher) {
        val model = vm(FailingStore())
        advanceUntilIdle()
        val state = model.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.conversations.isNotEmpty())
        assertNotNull(state.notice)
        assertTrue(state.notice!!.contains("save"))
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
        assertNotNull(state.notice)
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
        assertNotNull(model.uiState.value.notice)
    }
}
