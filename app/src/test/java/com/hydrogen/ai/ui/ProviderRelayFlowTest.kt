package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.InMemoryRelayOrderStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.RelayOrder
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.RequestStep
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.RequestSteps
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.TokenUsage
import com.hydrogen.ai.network.at
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Backup services: a busy service offers the next one, and nothing goes there until the person says Send. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProviderRelayFlowTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private class Store : ConversationStore {
        var saved: List<Conversation> = emptyList()
        override suspend fun loadConversations() = saved
        override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
    }

    private class Config(private var config: RelayConfig) : RelayConfigStore {
        override fun loadConfig() = config
        override fun saveConfig(config: RelayConfig) { this.config = config }
    }

    private data class Call(val host: String, val key: String?, val request: ChatDispatchRequest)

    private class Backend : ChatBackend {
        val calls = mutableListOf<Call>()
        /** The first service's error comes inside a reply that had begun, after this text. */
        var begun: String? = null
        var finish = "stop"
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
            RelayHealthResult.Reachable(authenticated = true, detail = "ok")

        override suspend fun sendChat(
            request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult {
            val host = java.net.URI(config.effectiveBaseUrl).host
            calls += Call(host, bearerToken, request)
            begun?.let { text ->
                if (!host.contains("googleapis")) return ChatDispatchResult.Success("The rest of the answer", config.modelId,
                    wasStreamed = true, turnMetadata = GeminiTurnMetadata(finishReason = finish),
                    usage = TokenUsage(100, 10, cachedInputTokens = 0))
                if (text.isNotEmpty()) onStreamDelta(StreamDelta(textDelta = text))
                val steps = RequestSteps().apply { record(RequestStep.REPLY_STARTED); hosted = true; status = 200 }
                return ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.QUOTA_DAILY_429, httpStatus = 429,
                    userMessage = "Daily quota reached.")).at(steps)
            }
            if (host.contains("googleapis")) return ChatDispatchResult.Failure(ProviderError(
                category = ProviderErrorCategory.QUOTA_DAILY_429, httpStatus = 429,
                userMessage = "Daily quota reached.", sourceLayer = "upstream_google"))
            onStreamDelta(StreamDelta(textDelta = "Answer from $host"))
            return ChatDispatchResult.Success(assistantText = "Answer from $host", modelId = config.modelId, wasStreamed = true)
        }
    }

    /** The handoff text is prepared on a background thread, outside the test scheduler. */
    private fun kotlinx.coroutines.test.TestScope.settle(done: () -> Boolean) {
        repeat(200) {
            advanceUntilIdle()
            if (done()) return
            Thread.sleep(10)
        }
        advanceUntilIdle()
    }

    private val google = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")
    private val backup = ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://openrouter.ai/api/v1", "openai/gpt-5-mini")

    private fun model(order: RelayOrder, backend: ChatBackend, store: Store = Store(), initial: RelayConfig = google): ChatViewModel {
        val keys = InMemoryRelayCredentialStore().apply {
            setToken(google, "google-key")
            setToken(backup.applyTo(RelayConfig())!!, "router-key")
        }
        return ChatViewModel(store, Config(initial), keys, backend,
            relayOrderStore = InMemoryRelayOrderStore(order), elapsedMillis = { 0L }) { 5_000L }
    }

    @Test fun deletingAllLocalDataForgetsTheBackupProviders() = runTest(dispatcher) {
        val order = InMemoryRelayOrderStore(RelayOrder(enabled = true, backups = listOf(backup)))
        val vm = ChatViewModel(Store(), Config(google), InMemoryRelayCredentialStore(), Backend(), relayOrderStore = order) { 5_000L }
        advanceUntilIdle()
        var complete = false
        vm.deleteAllLocalData(onFinished = { complete = it })
        advanceUntilIdle()
        assertTrue(complete)
        assertEquals(RelayOrder(), order.load())
        assertEquals(RelayOrder(), vm.uiState.value.relayOrder)
    }

    @Test fun offlineFailureNeverOffersOrCallsAnEnabledHostedBackup() = runTest(dispatcher) {
        val hosted = Backend()
        var localCalls = 0
        val backend = object : ChatBackend by hosted {
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                if (config.route != ProviderRoute.LOCAL_OFFLINE) return hosted.sendChat(request, config, bearerToken, onStreamDelta)
                localCalls++
                assertNull(bearerToken)
                return ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.QUOTA_DAILY_429, userMessage = "Local limit"))
            }
        }
        val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend,
            initial = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "nano"))
        advanceUntilIdle()
        vm.updateDraft("Keep this on the phone")
        vm.sendMessage()
        settle { localCalls > 0 && !vm.uiState.value.isSending }
        assertEquals(1, localCalls)
        assertNull(vm.uiState.value.relayReview)
        assertTrue(hosted.calls.isEmpty())
        assertEquals("Keep this on the phone", vm.uiState.value.activeConversation?.messages?.first()?.content)
    }

    @Test
    fun aBusyServiceAsksFirstThenSendsTheChatToTheNextOneWithItsOwnKey() = runTest(dispatcher) {
        val backend = Backend()
        val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend)
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        settle { vm.uiState.value.relayReview != null }

        val prompt = vm.uiState.value.relayReview
        val last = vm.uiState.value.activeConversation?.messages?.lastOrNull()
        assertNotNull("calls=${backend.calls.map { it.host }} status=${last?.status} error=${last?.error} text=${last?.content}", prompt)
        prompt!!
        assertEquals(1, backend.calls.size)
        assertEquals("Daily quota reached", prompt.reason)
        assertTrue(prompt.messages.any { it.second.contains("Plan my week") })

        vm.answerRelayReview(true)
        settle { vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status == MessageStatus.COMPLETED }
        assertEquals(listOf("generativelanguage.googleapis.com", "openrouter.ai"), backend.calls.map { it.host })
        assertEquals("router-key", backend.calls[1].key)
        assertTrue(backend.calls[1].request.attachments.isEmpty())
        val reply = vm.uiState.value.activeConversation?.messages?.lastOrNull()
        assertEquals(MessageStatus.COMPLETED, reply?.status)
        assertEquals("Answer from openrouter.ai", reply?.content)
        assertNull(vm.uiState.value.relayReview)
        // The person's chosen model stays selected for the next message.
        assertEquals(google.modelId, vm.uiState.value.relayConfig.modelId)
    }

    @Test
    fun aBackupServiceIsToldAboutFilesABackupCouldNotBringBack() = runTest(dispatcher) {
        val file = AttachmentManifestItem("p", "receipt.jpg", "image/jpeg", 100, "")
        val store = Store().apply {
            saved = listOf(Conversation("chat", "Restored", 1, 2, modelId = google.modelId, route = google.route,
                preferredConnection = ChatConnectionPreference.capture(google), messages = listOf(
                    ChatMessage("q", "c", MessageRole.USER, "What is the total?", 1, missingFiles = listOf(file)),
                    ChatMessage("a", "c", MessageRole.ASSISTANT, "It says 12 euros.", 2))))
        }
        val backend = Backend()
        val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend, store)
        advanceUntilIdle()
        vm.updateDraft("Thanks")
        vm.sendMessage()
        settle { vm.uiState.value.relayReview != null }
        val shown = vm.uiState.value.relayReview!!.messages.map { it.second }
        vm.answerRelayReview(true)
        settle { vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status == MessageStatus.COMPLETED }
        assertEquals(2, backend.calls.size)
        for (call in backend.calls) {
            val text = call.request.messages.joinToString("\n") { it.content }
            assertTrue(call.host, text.contains("What is the total?\n\n[Orbit note:"))
            assertEquals(call.host, 1, text.split("[Orbit note:").size - 1)
            assertTrue(call.host, !text.contains("receipt.jpg"))
        }
        assertEquals("The review shows exactly what is sent", backend.calls[1].request.messages.map { it.content }, shown)
    }

    @Test
    fun backupReviewShowsTheDestinationPriceBeforeItCanReachTheChatCap() = runTest(dispatcher) {
        val backend = Backend()
        val target = ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://api.openai.com", "gpt-5.5")
        val vm = model(RelayOrder(enabled = true, backups = listOf(target)), backend)
        advanceUntilIdle()
        vm.setSpendCap(vm.uiState.value.activeConversationId!!, 10_000_000L)
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        settle { vm.uiState.value.relayReview != null }
        val review = vm.uiState.value.relayReview!!.spendReview!!
        assertEquals(31_500_000L, review.nanoUsd)
        assertTrue(review.reachesCap)
        assertEquals(0, review.photos)
        vm.answerRelayReview(false)
        advanceUntilIdle()
        assertEquals(listOf("generativelanguage.googleapis.com"), backend.calls.map { it.host })
    }

    @Test
    fun aBusyServiceStillAsksAfterThePersonOpensAnotherChat() = runTest(dispatcher) {
        val backend = Backend()
        val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend)
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        val sending = vm.uiState.value.activeConversationId!!
        vm.createNewConversation()
        settle { vm.uiState.value.relayReview != null }
        assertTrue(vm.uiState.value.activeConversationId != sending)
        assertEquals(sending, vm.uiState.value.relayReview!!.chatId)
        vm.answerRelayReview(true)
        settle { backend.calls.size == 2 }
        assertEquals(listOf("generativelanguage.googleapis.com", "openrouter.ai"), backend.calls.map { it.host })
    }

    /** One request each for the service that failed and for its backup, whether or not the two parts can be joined. */
    @Test
    fun theFailedServiceAndItsBackupAreEachCountedOnce() = runTest(dispatcher) {
        for ((text, finish, status) in listOf(
            Triple("", "stop", MessageStatus.COMPLETED),
            Triple("Half of the first answer ", "stop", MessageStatus.COMPLETED),
            // The backup's reply is full and paid for, but it can't be joined to the first part.
            Triple("Half of the first answer ", "length", MessageStatus.FAILED)
        )) {
            val backend = Backend().apply { begun = text; this.finish = finish }
            val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend)
            advanceUntilIdle()
            // Reaching the cap asks in the same review, and the request that was just lost doesn't get in its way.
            vm.setSpendCap(vm.uiState.value.activeConversationId!!, 1L)
            advanceUntilIdle()
            vm.updateDraft("Plan my week")
            vm.sendMessage()
            settle { vm.uiState.value.relayReview != null }
            vm.answerRelayReview(true)
            settle { vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status == status }
            val reply = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals("$text$finish", status, reply.status)
            assertEquals(2, backend.calls.size)
            assertEquals("$text$finish", listOf("Google Gemini" to true, "OpenRouter" to false), reply.spend.map { it.service to it.unfinished })
            assertEquals(100L, reply.spend.last().input?.toLong())
        }
    }

    @Test
    fun declineSendsNothingElsewhere() = runTest(dispatcher) {
        val backend = Backend()
        val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend)
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        settle { vm.uiState.value.relayReview != null }
        vm.answerRelayReview(false)
        settle { vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status == MessageStatus.FAILED }
        assertEquals(1, backend.calls.size)
        assertEquals(MessageStatus.FAILED, vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status)
        assertNull(vm.uiState.value.relayReview)
    }

    @Test
    fun turnedOffOrWithoutBackupsNoReviewAppears() = runTest(dispatcher) {
        for (order in listOf(RelayOrder(enabled = false, backups = listOf(backup)), RelayOrder(enabled = true))) {
            val backend = Backend()
            val vm = model(order, backend)
            advanceUntilIdle()
            vm.updateDraft("Plan my week")
            vm.sendMessage()
            settle { vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status == MessageStatus.FAILED }
            assertNull(vm.uiState.value.relayReview)
            assertEquals(1, backend.calls.size)
        }
    }

    @Test
    fun stopWhileReviewingClosesItAndSendsNothing() = runTest(dispatcher) {
        val backend = Backend()
        val vm = model(RelayOrder(enabled = true, backups = listOf(backup)), backend)
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        settle { vm.uiState.value.relayReview != null }
        assertNotNull(vm.uiState.value.relayReview)
        vm.cancelActiveSend()
        advanceUntilIdle()
        vm.answerRelayReview(true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.relayReview)
        assertEquals(1, backend.calls.size)
    }
}
