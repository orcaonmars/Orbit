package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatSpend
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.TokenUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSpendFlowTest {
    private val dispatcher = StandardTestDispatcher()
    private var saved = emptyList<Conversation>()
    private val requests = mutableListOf<ChatDispatchRequest>()
    private val models = mutableListOf<ChatViewModel>()
    private var failAt = 0
    private var holdAt = 0

    @Before fun start() { Dispatchers.setMain(dispatcher) }
    @After fun stop() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun model() = ChatViewModel(
        object : ConversationStore {
            override suspend fun loadConversations() = saved
            override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
        },
        object : RelayConfigStore {
            override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local", maxImagesPerRequest = 1)
            override fun saveConfig(config: RelayConfig) = Unit
        },
        InMemoryRelayCredentialStore(),
        object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                requests += request
                if (requests.size == holdAt) awaitCancellation()
                if (requests.size == failAt) return ChatDispatchResult.Failure(
                    ProviderError(ProviderErrorCategory.UNKNOWN_PROTOCOL, userMessage = "No answer"))
                return ChatDispatchResult.Success("Answer " + requests.size, config.modelId,
                    usage = TokenUsage(100, requests.size, cachedInputTokens = 50))
            }
        }
    ).also { models += it }

    private fun active(vm: ChatViewModel) = vm.uiState.value.activeConversation!!
    private fun receipt(vm: ChatViewModel) = ChatSpend(active(vm).messages).rows

    @Test fun regenerateAndCompareFollowTheVisibleReplyAcrossReopenWithoutSendingReceipts() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("Plan a trip")
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(1, receipt(vm).single().receipt.output)
        vm.retryMessage(active(vm).messages.last().id)
        advanceUntilIdle()
        assertEquals(2, receipt(vm).single().receipt.output)
        vm.showVersion(active(vm).messages.last().id, 0)
        advanceUntilIdle()
        assertEquals(1, receipt(vm).single().receipt.output)
        vm.compareWith("another")
        advanceUntilIdle()
        assertEquals("Comparison 2", receipt(vm).first().label)
        vm.updateDraft("Where?")
        vm.sendMessage()
        advanceUntilIdle()
        val reopened = model()
        advanceUntilIdle()
        assertEquals(listOf(4, 3, 1), receipt(reopened).map { it.receipt.output })
        assertTrue(receipt(reopened).all { it.receipt.service == "Local server" && it.receipt.estimatedNanoUsd == null })
        assertTrue(requests.flatMap { it.messages }.all { it.spend.isEmpty() && it.otherVersions.isEmpty() })
    }

    @Test fun successfulPhotoReadsSurviveFailedFinalRequestAndCachedRetryWithoutCountingTwice() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("Compare these")
        repeat(2) { index ->
            vm.addStagedAttachment(AttachmentManifestItem("id" + index, "image", "image/jpeg", 100, "local" + index))
        }
        failAt = 3
        vm.sendMessage()
        advanceUntilIdle()
        val failed = active(vm).messages.last()
        assertEquals(MessageStatus.FAILED, failed.status)
        assertEquals(listOf(1, 2), failed.spend.map { it.output })
        assertTrue(failed.spend.all { it.photoRead })
        vm.retryMessage(failed.id)
        advanceUntilIdle()
        assertEquals(4, requests.size)
        assertEquals(listOf(4, 2, 1), receipt(vm).map { it.receipt.output })
        assertFalse(receipt(vm).first().receipt.photoRead)
    }

    @Test fun stopDuringTheNextPhotoReadKeepsOnlyTheFinishedReadForCachedRetry() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("Read both")
        repeat(2) { index ->
            vm.addStagedAttachment(AttachmentManifestItem("id" + index, "image", "image/jpeg", 100, "local" + index))
        }
        holdAt = 2
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(2, requests.size)
        vm.cancelActiveSend()
        advanceUntilIdle()
        val cancelled = active(vm).messages.last()
        assertEquals(MessageStatus.CANCELLED, cancelled.status)
        assertEquals(listOf(1), cancelled.spend.map { it.output })
        assertEquals(cancelled.spend, saved.single().messages.last().spend)
        vm.retryMessage(cancelled.id)
        advanceUntilIdle()
        assertEquals(4, requests.size)
        assertEquals(listOf(4, 3, 1), receipt(vm).map { it.receipt.output })
    }

    @Test fun temporaryRequestsAreViewableOnlyUntilTheChatCloses() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.startTemporaryChat()
        vm.updateDraft("What is a line?")
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(1, receipt(vm).single().receipt.output)
        assertFalse(saved.any { it.temporary || it.messages.any { message -> message.spend.isNotEmpty() } })
        vm.leaveTemporaryChat()
        advanceUntilIdle()
        assertTrue(receipt(vm).isEmpty())
    }
}
