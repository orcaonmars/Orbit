package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatSpend
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.RequestStep
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RequestSteps
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.TokenUsage
import com.hydrogen.ai.network.at
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A hosted request that went out and then failed is kept as one with an unknown cost. Nothing here opens a connection. */
@OptIn(ExperimentalCoroutinesApi::class)
class FailedRequestSpendTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<ChatViewModel>()
    private val keys = InMemoryRelayCredentialStore()

    /** What each request gets, in order; then full replies. */
    private val answers = ArrayDeque<ChatDispatchResult.Failure>()
    private val requests = mutableListOf<ChatDispatchRequest>()
    private var partial = false

    private val openAi = RelayConfig(baseUrl = "https://api.openai.com", modelId = "gpt-4o-mini", maxImagesPerRequest = 1)
    private val own = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local", maxImagesPerRequest = 1)

    @Before fun start() { Dispatchers.setMain(dispatcher) }
    @After fun stop() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    /** The router's own notice before the answer, as after a busy refusal. */
    private var waited = false
    private var hold: CompletableDeferred<Unit>? = null

    /** Opens the app on the chats saved in the test folder. */
    private fun TestScope.open(config: RelayConfig = openAi): ChatViewModel {
        val vm = ChatViewModel(
            FileConversationStore(folder.root, dispatcher),
            object : RelayConfigStore {
                override fun loadConfig() = config
                override fun saveConfig(config: RelayConfig) = Unit
            },
            keys,
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    requests += request
                    val failure = answers.removeFirstOrNull() ?: return ChatDispatchResult.Success("Answer", config.modelId,
                        usedVision = request.attachments.isNotEmpty(), usage = TokenUsage(100, 10, cachedInputTokens = 0))
                    if (partial) onStreamDelta(StreamDelta(textDelta = "Half an ans"))
                    if (waited) onStreamDelta(StreamDelta(notice = "The service is busy. Trying again in 2 seconds."))
                    // Like a socket that only reports after Stop: the late answer still arrives here.
                    hold?.let { withContext(NonCancellable) { it.await() } }
                    return failure
                }
            }
        ).also { models += it }
        advanceUntilIdle()
        return vm
    }

    /** A failure with the facts a real request would have recorded, passed through the same code. */
    private fun failure(
        step: RequestStep?, status: Int? = null, hosted: Boolean = true,
        category: ProviderErrorCategory = ProviderErrorCategory.NETWORK_TIMEOUT
    ): ChatDispatchResult.Failure {
        val steps = RequestSteps()
        steps.record(step)
        steps.hosted = hosted
        steps.status = status
        return ChatDispatchResult.Failure(
            ProviderError(category, httpStatus = status, userMessage = "No answer")).at(steps) as ChatDispatchResult.Failure
    }

    private val lost get() = failure(RequestStep.SENT)

    private fun messages(vm: ChatViewModel) = vm.uiState.value.activeConversation!!.messages
    private fun unpriced(vm: ChatViewModel) = PhotoJobCost.unpricedRequests(messages(vm))
    private fun withoutCost(vm: ChatViewModel) = ChatSpend(messages(vm)).let { it.rows.size - it.priced }

    private fun TestScope.ask(vm: ChatViewModel, text: String = "Hello") {
        vm.updateDraft(text)
        vm.sendMessage()
        advanceUntilIdle()
    }

    private fun TestScope.tryAgain(vm: ChatViewModel) {
        vm.retryMessage(messages(vm).last().id)
        vm.uiState.value.photoJobPrompt?.let { vm.confirmPhotoJob(it) }
        advanceUntilIdle()
    }

    @Test fun onlyAHostedRequestThatWentOutAndWasNotRefusedIsCounted() = runTest(dispatcher) {
        val busy = ProviderErrorCategory.OVERLOADED
        val broken = ProviderErrorCategory.SERVER_5XX
        val cases = listOf(
            "no step recorded" to failure(null) to 0,
            "never connected" to failure(RequestStep.CONNECTING) to 0,
            "not known to be sent in full" to failure(RequestStep.CONNECTED) to 0,
            "sent" to failure(RequestStep.SENT) to 1,
            "reply started" to failure(RequestStep.REPLY_STARTED, 200) to 1,
            "busy inside a reply" to failure(RequestStep.REPLY_STARTED, 200, category = busy) to 1,
            "server error" to failure(RequestStep.REPLY_STARTED, 500, category = broken) to 1,
            "bad request" to failure(RequestStep.REPLY_STARTED, 400, category = ProviderErrorCategory.BAD_REQUEST_400) to 0,
            "key refused" to failure(RequestStep.REPLY_STARTED, 401, category = ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401) to 0,
            "too many requests" to failure(RequestStep.REPLY_STARTED, 429, category = busy) to 0,
            "too busy" to failure(RequestStep.REPLY_STARTED, 503, category = busy) to 0,
            // The status was fine, but the service said the key has no credits and wrote nothing.
            "no credits, said inside a reply" to
                failure(RequestStep.REPLY_STARTED, 200, category = ProviderErrorCategory.OUT_OF_CREDITS) to 0,
            "own server, sent" to failure(RequestStep.SENT, hosted = false) to 0,
            "own server, reply started" to failure(RequestStep.REPLY_STARTED, 200, hosted = false) to 0
        )
        for ((case, count) in cases) {
            val (name, answer) = case
            val vm = open(if (name.startsWith("own")) own else openAi)
            vm.createNewConversation()
            advanceUntilIdle()
            answers += answer
            ask(vm, name)
            assertEquals(name, MessageStatus.FAILED, messages(vm).last().status)
            assertEquals(name, count, unpriced(vm))
            assertEquals(name, count, withoutCost(vm))
            assertEquals("$name: no amount is made up", 0L, PhotoJobCost.spentNanoUsd(messages(vm)))
        }
    }

    @Test fun aCompleteReplyIsCountedOnceWithItsPrice() = runTest(dispatcher) {
        val vm = open()
        ask(vm)
        assertEquals(1, ChatSpend(messages(vm)).rows.size)
        assertEquals(0, unpriced(vm))
    }

    @Test fun tryAgainKeepsTheFailedRequestAndAddsOnlyItsOwn() = runTest(dispatcher) {
        val vm = open()
        answers += listOf(lost, failure(RequestStep.CONNECTING), lost)
        ask(vm)
        assertEquals(1, unpriced(vm))
        tryAgain(vm)
        assertEquals("Nothing went out this time", 1, unpriced(vm))
        tryAgain(vm)
        assertEquals(2, unpriced(vm))
        tryAgain(vm)
        assertEquals(MessageStatus.COMPLETED, messages(vm).last().status)
        assertEquals(4, requests.size)
        assertEquals(2, unpriced(vm))
        assertEquals("Two failed, one with a price", 3, ChatSpend(messages(vm)).rows.size)
    }

    @Test fun aReplyCutOffAfterSomeTextStillCountsAfterTryAgain() = runTest(dispatcher) {
        val vm = open()
        partial = true
        answers += failure(RequestStep.REPLY_STARTED, 200)
        ask(vm)
        assertEquals("Half an ans", messages(vm).last().content)
        assertEquals(1, withoutCost(vm))
        tryAgain(vm)
        // The cut-off text is now an earlier version. The cap counts those, as it does for paid answers.
        assertEquals(1, unpriced(vm))
        assertEquals(0, withoutCost(vm))
    }

    @Test fun eachPhotoPartThatWentOutCountsOnce() = runTest(dispatcher) {
        val vm = open()
        vm.updateDraft("Compare these")
        repeat(3) { vm.addStagedAttachment(AttachmentManifestItem("id$it", "image", "image/jpeg", 100, "local$it")) }
        // Part 1 is lost, parts 2 and 3 are read, and the answer request is lost.
        answers += lost
        vm.sendMessage()
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals("Three parts and the answer", 4, requests.size)
        assertEquals(1, unpriced(vm))
        assertEquals(3, ChatSpend(messages(vm)).rows.count { it.receipt.photoRead })

        // Asked again, only the lost part and the answer go out. This time both are lost.
        answers += listOf(lost, lost)
        tryAgain(vm)
        assertEquals(6, requests.size)
        assertEquals("Lost part twice, each a request of its own, and the lost answer", 3, unpriced(vm))
        assertEquals(MessageStatus.FAILED, messages(vm).last().status)

        // The lost answer is asked again in place: nothing that was already counted is added again.
        tryAgain(vm)
        assertEquals(8, requests.size)
        assertEquals(MessageStatus.COMPLETED, messages(vm).last().status)
        assertEquals(3, unpriced(vm))
    }

    @Test fun itIsStillCountedAfterTheAppIsClosed() = runTest(dispatcher) {
        val vm = open()
        answers += lost
        ask(vm)
        val chat = vm.uiState.value.activeConversation!!.id
        vm.viewModelScope.cancel()
        val reopened = open()
        reopened.selectConversation(chat)
        advanceUntilIdle()
        assertEquals(1, requests.size)
        assertEquals(1, unpriced(reopened))
        assertEquals(1, withoutCost(reopened))
    }

    @Test fun aLostPhotoPartIsSavedBeforeTheAnswerArrives() = runTest(dispatcher) {
        val vm = open()
        vm.updateDraft("Compare these")
        repeat(2) { vm.addStagedAttachment(AttachmentManifestItem("id$it", "image", "image/jpeg", 100, "local$it")) }
        answers += listOf(lost, failure(RequestStep.CONNECTING), failure(RequestStep.CONNECTING))
        vm.sendMessage()
        vm.confirmPhotoJob()
        advanceUntilIdle()
        val saved = FileConversationStore(folder.root, dispatcher).loadConversations().single { it.messages.isNotEmpty() }
        assertEquals(1, PhotoJobCost.unpricedRequests(saved.messages))
    }

    @Test fun theCapNamesItButNeverAsksBecauseOfIt() = runTest(dispatcher) {
        val vm = open()
        answers += lost
        ask(vm)
        vm.setSpendCap(vm.uiState.value.activeConversation!!.id, 1_000_000_000L)
        advanceUntilIdle()
        vm.updateDraft("Next")
        vm.sendMessage()
        assertNull("Far below the cap", vm.uiState.value.photoJobPrompt)
        advanceUntilIdle()
        assertEquals(2, requests.size)

        vm.setSpendCap(vm.uiState.value.activeConversation!!.id, 1L)
        advanceUntilIdle()
        vm.updateDraft("Another")
        vm.sendMessage()
        val prompt = vm.uiState.value.photoJobPrompt
        assertNotNull("The known costs reach this one", prompt)
        assertEquals(1, prompt!!.review.unpricedRequests)
        assertTrue(prompt.review.spentNanoUsd > 0)
    }

    @Test fun aKeyThatWasTurnedDownIsNotCountedWhenTheNextKeyAnswers() = runTest(dispatcher) {
        keys.setToken(openAi, "main-key")
        keys.setBackupTokens(openAi, listOf("next-key"))
        keys.setBackupKeysEnabled(openAi, true)
        val vm = open()
        answers += failure(RequestStep.REPLY_STARTED, 200, category = ProviderErrorCategory.OUT_OF_CREDITS)
        ask(vm)
        assertEquals(2, requests.size)
        assertEquals(1, ChatSpend(messages(vm)).rows.size)
        assertEquals(0, unpriced(vm))
    }

    private fun inReply(category: ProviderErrorCategory) = failure(RequestStep.REPLY_STARTED, 200, category = category)

    private fun useBackupKey(on: Boolean = true) {
        keys.setToken(openAi, "main-key")
        keys.setBackupTokens(openAi, listOf("next-key"))
        keys.setBackupKeysEnabled(openAi, on)
    }

    @Test fun afterABusyWaitAKeyWithNoCreditsIsNotCountedAndTheNextOneIsTried() = runTest(dispatcher) {
        useBackupKey()
        waited = true
        val vm = open()
        answers += inReply(ProviderErrorCategory.OUT_OF_CREDITS)
        ask(vm)
        assertEquals(2, requests.size)
        assertEquals(MessageStatus.COMPLETED, messages(vm).last().status)
        assertEquals(1, ChatSpend(messages(vm)).rows.size)
        assertEquals(0, unpriced(vm))
    }

    @Test fun afterABusyWaitNoOtherKeyIsUsedWhenBackupKeysAreOff() = runTest(dispatcher) {
        useBackupKey(on = false)
        waited = true
        val vm = open()
        answers += inReply(ProviderErrorCategory.OUT_OF_CREDITS)
        ask(vm)
        assertEquals(1, requests.size)
        assertEquals(MessageStatus.FAILED, messages(vm).last().status)
        assertEquals(0, unpriced(vm))
    }

    @Test fun noOtherKeyIsUsedAfterARequestTheServiceMayChargeFor() = runTest(dispatcher) {
        useBackupKey()
        val vm = open()
        // The category alone says "no credits", but the service had begun some work.
        for (answer in listOf(lost, inReply(ProviderErrorCategory.OVERLOADED),
            inReply(ProviderErrorCategory.OUT_OF_CREDITS).copy(mayBeCharged = true))) {
            vm.createNewConversation()
            advanceUntilIdle()
            requests.clear()
            answers += answer
            ask(vm)
            assertEquals(1, requests.size)
            assertEquals(1, unpriced(vm))
        }
    }

    @Test fun aBackupKeyThatIsLostCountsOnceAndTheRefusedOneDoesNot() = runTest(dispatcher) {
        useBackupKey()
        val vm = open()
        answers += listOf(inReply(ProviderErrorCategory.OUT_OF_CREDITS), lost)
        ask(vm)
        assertEquals(2, requests.size)
        assertEquals(1, unpriced(vm))
    }

    @Test fun aComparisonAndItsRetryCountOnTheComparison() = runTest(dispatcher) {
        val vm = open()
        ask(vm)
        answers += listOf(lost, lost)
        vm.compareWith("gpt-5-mini")
        advanceUntilIdle()
        tryAgain(vm)
        assertEquals(3, requests.size)
        assertTrue(messages(vm).last().comparison)
        assertEquals(2, messages(vm).last().spend.count { it.unfinished })
        assertEquals(2, unpriced(vm))
    }

    @Test fun aNewVersionThatFailsCountsOnce() = runTest(dispatcher) {
        val vm = open()
        ask(vm)
        answers += lost
        tryAgain(vm)
        assertEquals(2, requests.size)
        assertEquals(1, messages(vm).last().spend.size)
        assertEquals(1, unpriced(vm))
    }

    @Test fun aLateFailureAfterStopLandsNowhere() = runTest(dispatcher) {
        val vm = open()
        val late = CompletableDeferred<Unit>()
        hold = late
        answers += lost
        ask(vm)
        vm.cancelActiveSend()
        advanceUntilIdle()
        hold = null
        ask(vm, "Second")
        late.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, requests.size)
        assertEquals(MessageStatus.COMPLETED, messages(vm).last().status)
        assertEquals(0, unpriced(vm))
    }

    @Test fun openingAnotherChatMeanwhileDoesNotMoveIt() = runTest(dispatcher) {
        val vm = open()
        val late = CompletableDeferred<Unit>()
        hold = late
        answers += lost
        ask(vm)
        val asked = vm.uiState.value.activeConversationId
        vm.createNewConversation()
        late.complete(Unit)
        advanceUntilIdle()
        val (sent, others) = vm.uiState.value.conversations.partition { it.id == asked }
        assertEquals(1, sent.single().messages.sumOf { it.spend.size })
        assertEquals(0, others.sumOf { chat -> chat.messages.sumOf { it.spend.size } })
    }

    @Test fun aTemporaryChatCountsItButSavesNothing() = runTest(dispatcher) {
        val vm = open()
        vm.startTemporaryChat()
        advanceUntilIdle()
        answers += lost
        ask(vm)
        assertTrue(vm.uiState.value.activeConversation!!.temporary)
        assertEquals(1, unpriced(vm))
        assertTrue(FileConversationStore(folder.root, dispatcher).loadConversations().none { chat ->
            chat.messages.any { it.spend.isNotEmpty() }
        })
    }
}
