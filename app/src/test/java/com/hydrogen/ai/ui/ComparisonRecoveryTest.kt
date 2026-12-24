package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ComparisonRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private val config = RelayConfig(baseUrl = "http://127.0.0.1:1234", modelId = "primary")
    private var saved = emptyList<Conversation>()
    private val calls = mutableListOf<ChatDispatchRequest>()
    private var interrupt = true
    private var partial = ""

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun open(connection: RelayConfig = config) = ChatViewModel(
        object : ConversationStore {
            override suspend fun loadConversations() = saved
            override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
        },
        object : RelayConfigStore {
            override fun loadConfig() = connection
            override fun saveConfig(config: RelayConfig) = Unit
        },
        InMemoryRelayCredentialStore(),
        object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                RelayHealthResult.Reachable(true, "ok")

            override suspend fun sendChat(
                request: ChatDispatchRequest,
                config: RelayConfig,
                bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit
            ): ChatDispatchResult {
                calls += request
                assertEquals(request.modelId, config.modelId)
                if (config.modelId == "alternative" && interrupt) {
                    interrupt = false
                    if (partial.isNotEmpty()) onStreamDelta(StreamDelta(partial))
                    return ChatDispatchResult.Failure(ProviderError(
                        ProviderErrorCategory.NETWORK_TIMEOUT, userMessage = "Connection lost."
                    ))
                }
                return ChatDispatchResult.Success("Reply ${calls.size}", config.modelId)
            }
        }
    )

    private fun shown(vm: ChatViewModel): List<ChatMessage> = vm.uiState.value.activeConversation!!.messages

    @Test fun retryAnEarlierComparisonUsesItsOwnQuestionAndKeepsTheFollowingTurn() = runTest(dispatcher) {
        val vm = open()
        advanceUntilIdle()
        vm.updateDraft("First question")
        vm.sendMessage()
        advanceUntilIdle()
        vm.compareWith("alternative")
        advanceUntilIdle()
        val interrupted = shown(vm).last()
        assertEquals(MessageStatus.FAILED, interrupted.status)
        vm.updateDraft("Later question")
        vm.sendMessage()
        advanceUntilIdle()
        val before = shown(vm)
        vm.retryMessage(interrupted.id)
        advanceUntilIdle()

        val retry = calls.last()
        assertEquals(listOf("First question"), retry.messages.filterNot { it.role == MessageRole.SYSTEM }.map { it.content })
        assertEquals("alternative", retry.modelId)
        assertEquals(interrupted.correlationId, retry.correlationId)
        assertEquals(before.drop(3), shown(vm).drop(3))
        assertEquals("Reply 4", shown(vm)[2].content)
        assertTrue(shown(vm)[2].comparison)
        assertEquals(config.modelId, saved.single().modelId)
        assertEquals(shown(vm), saved.single().messages)
    }

    @Test fun restoredPartialComparisonAndRegenerationRemainAvailableAsVersions() = runTest(dispatcher) {
        partial = "Part of the answer"
        val vm = open()
        advanceUntilIdle()
        vm.updateDraft("Only question")
        vm.sendMessage()
        advanceUntilIdle()
        vm.compareWith("alternative")
        advanceUntilIdle()
        val interrupted = shown(vm).last()
        saved = listOf(saved.single().copy(messages = shown(vm).dropLast(1) + interrupted.copy(
            status = MessageStatus.STREAMING, error = null
        )))
        val restored = open()
        advanceUntilIdle()
        assertEquals(MessageStatus.FAILED, shown(restored).last().status)
        restored.retryMessage(interrupted.id)
        advanceUntilIdle()
        val retried = shown(restored).last()
        assertEquals(interrupted.correlationId, retried.correlationId)
        assertEquals(partial, retried.otherVersions.single().messages.single().content)
        assertEquals("Reply 3", retried.content)
        restored.retryMessage(retried.id)
        advanceUntilIdle()
        val regenerated = shown(restored).last()
        assertNotEquals(retried.correlationId, regenerated.correlationId)
        assertEquals("alternative", regenerated.modelId)
        assertEquals(listOf(partial, retried.content), regenerated.otherVersions.map { it.messages.single().content })
        assertEquals(config.modelId, restored.uiState.value.relayConfig.modelId)
        assertEquals(shown(restored), saved.single().messages)
    }

    @Test fun changedServiceNeverReceivesTheComparisonOnRetry() = runTest(dispatcher) {
        val vm = open()
        advanceUntilIdle()
        vm.updateDraft("Question for the first server")
        vm.sendMessage()
        advanceUntilIdle()
        vm.compareWith("alternative")
        advanceUntilIdle()
        val before = shown(vm)
        saved = listOf(saved.single().copy(preferredConnection = null))
        val restored = open(config.copy(baseUrl = "http://127.0.0.1:9876"))
        advanceUntilIdle()
        restored.retryMessage(before.last().id)
        advanceUntilIdle()

        assertEquals(2, calls.size)
        assertEquals(before, shown(restored))
        assertTrue(restored.uiState.value.notice.orEmpty().contains("provider"))
        assertFalse(restored.uiState.value.isSending)
    }
}
