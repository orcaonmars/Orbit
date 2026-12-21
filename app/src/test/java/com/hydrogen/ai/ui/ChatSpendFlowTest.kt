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
import com.hydrogen.ai.network.ImageSheetComposer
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
    private var busyAt = IntRange.EMPTY
    private var streamAt = 0

    @Before fun start() { Dispatchers.setMain(dispatcher) }
    @After fun stop() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun model(cap: Int = 1, composer: ImageSheetComposer? = null) = ChatViewModel(
        object : ConversationStore {
            override suspend fun loadConversations() = saved
            override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
        },
        object : RelayConfigStore {
            override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local", maxImagesPerRequest = cap)
            override fun saveConfig(config: RelayConfig) = Unit
        },
        InMemoryRelayCredentialStore(),
        object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                requests += request
                if (requests.size == streamAt) onStreamDelta(StreamDelta(textDelta = "Partial answer"))
                if (requests.size in busyAt) {
                    return ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.OVERLOADED, userMessage = "Busy"))
                }
                if (requests.size == holdAt) awaitCancellation()
                if (requests.size == failAt) return ChatDispatchResult.Failure(
                    ProviderError(ProviderErrorCategory.UNKNOWN_PROTOCOL, userMessage = "No answer"))
                return ChatDispatchResult.Success("Answer " + requests.size, config.modelId,
                    usedVision = request.attachments.isNotEmpty(),
                    usage = TokenUsage(100, requests.size, cachedInputTokens = 50))
            }
        },
        imageSheetComposer = composer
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

    private class Grids(val missing: String? = null) : ImageSheetComposer {
        override suspend fun compose(
            items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
        ): AttachmentManifestItem {
            if (missing != null && items.any { it.id == missing }) onUnreadable(missing)
            return items.first().copy(id = "sheet-$firstNumber")
        }
        override fun discard(item: AttachmentManifestItem) = Unit
    }

    private fun sendReceipts(vm: ChatViewModel) {
        busyAt = 3..4
        vm.updateDraft("Which receipt has the highest total?")
        for (i in 1..60) {
            assertTrue(vm.addStagedAttachment(AttachmentManifestItem("p$i", "photo", "image/jpeg", 100, "local$i")))
        }
        vm.sendMessage()
        assertEquals(4, vm.uiState.value.photoJobPrompt!!.requests)
        vm.confirmPhotoJob()
    }

    @Test fun oneGridWithAMissingTileAlsoAsksBeforeResendingPhotos() = runTest(dispatcher) {
        val vm = model(1, Grids(missing = "p2"))
        advanceUntilIdle()
        for (i in 1..2) {
            assertTrue(vm.addStagedAttachment(AttachmentManifestItem("p$i", "photo", "image/jpeg", 100, "local$i")))
        }
        vm.sendMessage()
        advanceUntilIdle()
        val reply = active(vm).messages.last()
        assertEquals(listOf(2), reply.photoCoverage!!.missing)
        assertTrue(reply.photoCoverage.overviewOnly.isEmpty())
        vm.retryMessage(reply.id)
        assertEquals(1, vm.uiState.value.photoJobPrompt!!.requests)
        vm.dismissPhotoJob()
        assertEquals(1, requests.size)
    }

    @Test fun stoppedAndFailedStreamsKeepTheWholeUnconfirmedRangeWithTheText() = runTest(dispatcher) {
        for (stop in listOf(true, false)) {
            saved = emptyList()
            requests.clear()
            val vm = model(5, Grids())
            advanceUntilIdle()
            streamAt = 5
            holdAt = if (stop) 5 else 0
            failAt = if (stop) 0 else 5
            sendReceipts(vm)
            advanceUntilIdle()
            if (stop) vm.cancelActiveSend()
            advanceUntilIdle()
            val reply = saved.single().messages.last()
            assertEquals(if (stop) MessageStatus.CANCELLED else MessageStatus.FAILED, reply.status)
            assertEquals("Partial answer", reply.content)
            assertEquals((41..60).toList(), reply.photoCoverage!!.missing)
            assertTrue(reply.photoCoverage.overviewOnly.isEmpty())
        }
    }

    @Test fun silentAnswerKeepsCoverageAndRetryReusesSuccessfulBatchesAfterConfirmation() = runTest(dispatcher) {
        val vm = model(5, Grids())
        advanceUntilIdle()
        sendReceipts(vm)
        advanceUntilIdle()
        val reply = saved.single().messages.last()
        assertEquals(MessageStatus.COMPLETED, reply.status)
        assertEquals("Answer 5", reply.content)
        assertEquals((46..60).toList(), reply.photoCoverage!!.missing)
        assertEquals((41..45).toList(), reply.photoCoverage.overviewOnly)

        vm.retryMessage(reply.id)
        assertEquals(reply.id, vm.uiState.value.photoJobPrompt!!.retryMessageId)
        vm.dismissPhotoJob()
        advanceUntilIdle()
        assertEquals(5, requests.size)
        assertEquals(reply, active(vm).messages.last())
        vm.retryMessage(reply.id)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals(7, requests.size)
        assertTrue(requests[5].correlationId.endsWith("-photos-3-try-1"))
        assertEquals("Answer 7", active(vm).messages.last().content)
        assertNull(active(vm).messages.last().photoCoverage)
        vm.showVersion(active(vm).messages.last().id, 0)
        advanceUntilIdle()
        assertEquals(reply.photoCoverage, active(vm).messages.last().photoCoverage)
        vm.updateDraft("Next")
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(8, requests.size)
        assertTrue(requests.last().messages.all { it.photoCoverage == null })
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

    @Test fun theCapAsksBeforeTryAgainAndCompareAndCountsRepliesHiddenByARetry() = runTest(dispatcher) {
        val first = model()
        advanceUntilIdle()
        first.updateDraft("Plan a trip")
        first.sendMessage()
        advanceUntilIdle()
        // The reply cost US$2 and the chat asks from US$1.
        saved = saved.map { chat ->
            chat.copy(costCapNanoUsd = 1_000_000_000, messages = chat.messages.map { message ->
                message.copy(spend = message.spend.map { it.copy(estimatedNanoUsd = 2_000_000_000) })
            })
        }
        val vm = model()
        advanceUntilIdle()

        val reply = active(vm).messages.last().id
        vm.retryMessage(reply)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.photoJobPrompt!!.reachesCap)
        vm.dismissPhotoJob()
        advanceUntilIdle()
        assertEquals(1, requests.size)
        vm.retryMessage(reply)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals(2, requests.size)

        // The US$2 reply is now an earlier version. It still counts.
        vm.compareWith("another")
        advanceUntilIdle()
        assertEquals("another", vm.uiState.value.photoJobPrompt!!.compareModel)
        assertEquals(2_000_000_000, vm.uiState.value.photoJobPrompt!!.spentNanoUsd)
        assertEquals(2, requests.size)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertNull(vm.uiState.value.photoJobPrompt)
        assertEquals(listOf("local", "local", "another"), requests.map { it.modelId })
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
