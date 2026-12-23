package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.FilePhotoNotesStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.PhotoNotesStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ChatSpend
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SpendReceipt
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSpendFlowTest {
    @get:Rule val folder = TemporaryFolder()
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

    private fun model(
        cap: Int = 1,
        composer: ImageSheetComposer? = null,
        notes: PhotoNotesStore? = null,
        config: RelayConfig = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local", maxImagesPerRequest = cap)
    ) = belongingTo(config).let { ChatViewModel(
        object : ConversationStore {
            override suspend fun loadConversations() = saved
            override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
        },
        object : RelayConfigStore {
            override fun loadConfig() = config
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
        imageSheetComposer = composer,
        photoNotes = notes
    ).also { models += it } }

    /** These chats already use the model under test, so nothing asks which one to use. */
    private fun belongingTo(config: RelayConfig) {
        saved = saved.map {
            if (it.preferredConnection != null) it
            else it.copy(preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(config))
        }
    }

    private fun active(vm: ChatViewModel) = vm.uiState.value.activeConversation!!
    private fun receipt(vm: ChatViewModel) = ChatSpend(active(vm).messages).rows

    private fun loadQuestion(count: Int = 0, cap: Long? = 10_000_000L) {
        val photos = (1..count).map { AttachmentManifestItem("p$it", "photo", "image/jpeg", 100, "local$it") }
        val question = ChatMessage("q", "c", MessageRole.USER, "Compare", 1, modelId = "local", attachments = photos)
        val reply = ChatMessage("a", "c", MessageRole.ASSISTANT, "Original answer", 2, modelId = "local",
            spend = listOf(SpendReceipt("Synthetic", estimatedNanoUsd = 20_000_000L)))
        saved = listOf(Conversation("chat", "Receipts", 1, 2, modelId = "local",
            messages = listOf(question, reply), costCapNanoUsd = cap))
    }

    @Test fun unknownPriceAtCapAsksBeforeEveryActionAndDismissalChangesNothing() = runTest(dispatcher) {
        loadQuestion()
        val vm = model()
        advanceUntilIdle()
        val original = active(vm)
        vm.updateDraft("Unsent follow-up")
        val actions = listOf<() -> Unit>({ vm.sendMessage() }, { vm.retryMessage("a") }, { vm.compareWith("other") })
        for (action in actions) {
            action()
            advanceUntilIdle()
            val prompt = vm.uiState.value.photoJobPrompt!!.review
            assertTrue(prompt.reachesCap)
            assertNull(prompt.nanoUsd)
            assertEquals(20_000_000L, prompt.spentNanoUsd)
            assertFalse(vm.uiState.value.isSending)
            vm.dismissPhotoJob()
            vm.confirmPhotoJob()
            advanceUntilIdle()
            assertTrue(requests.isEmpty())
            assertEquals(original, active(vm))
            assertEquals(original, saved.single())
            assertEquals("Unsent follow-up", vm.uiState.value.draftText)
        }
        vm.sendMessage()
        vm.confirmPhotoJob()
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals("Unsent follow-up", requests.single().messages.last().content)
    }

    @Test fun aCapCountsReportedCostAndSaysHowManyRequestsHaveNone() = runTest(dispatcher) {
        loadQuestion()
        val chat = saved.single()
        saved = listOf(chat.copy(messages = listOf(chat.messages.first(), chat.messages.last().copy(
            spend = listOf(SpendReceipt("OpenRouter", reportedNanoCredits = 30_000_000L), SpendReceipt("Synthetic"))))))
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("Follow-up")
        vm.sendMessage()
        val review = vm.uiState.value.photoJobPrompt!!.review
        assertTrue(review.reachesCap)
        assertEquals(30_000_000L, review.spentNanoUsd)
        assertEquals(1, review.unpricedRequests)
        assertTrue(requests.isEmpty())
    }

    @Test fun aCapDoesNotCountRepliesCopiedFromAnotherChatOrApp() = runTest(dispatcher) {
        val hosted = RelayConfig(baseUrl = "https://api.example.com/v1", modelId = "local")
        loadQuestion()
        val source = saved.single()
        val branch = ConversationBranch.branchAt(source, "a", "branch", 5_000L) { java.util.UUID.randomUUID().toString() }!!
        // As ChatHistoryFile imports it: no request details and the other app's name as the model.
        val imported = Conversation("import", "Imported", 1, 2, modelId = "ChatGPT", messages = listOf(
            ChatMessage("q", "q", MessageRole.USER, "Hi", 1, modelId = "ChatGPT"),
            ChatMessage("a", "q", MessageRole.ASSISTANT, "Hello", 2, modelId = "ChatGPT")))
        for (copy in listOf(branch, imported)) {
            requests.clear()
            // One priced reply asked here, so the cap is reached.
            val own = ChatMessage("own", "own", MessageRole.ASSISTANT, "Priced", 6_000L, modelId = "local",
                spend = listOf(SpendReceipt("Synthetic", estimatedNanoUsd = 10L)))
            saved = listOf(copy.copy(costCapNanoUsd = 1L, preferredConnection = null, messages = copy.messages + own))
            val vm = model(config = hosted)
            advanceUntilIdle()
            vm.updateDraft("Follow-up")
            vm.sendMessage()
            assertEquals(copy.title, 0, vm.uiState.value.photoJobPrompt!!.review.unpricedRequests)
            // The new answer does belong to this chat, and its price is unknown.
            vm.confirmPhotoJob()
            advanceUntilIdle()
            assertEquals(1, requests.size)
            vm.updateDraft("Another")
            vm.sendMessage()
            assertEquals(copy.title, 1, vm.uiState.value.photoJobPrompt!!.review.unpricedRequests)
        }
    }

    @Test fun comparisonUsesItsOwnPriceAndRetryKeepsThatModel() = runTest(dispatcher) {
        loadQuestion(cap = 25_000_000L)
        val vm = model(config = RelayConfig(baseUrl = "https://api.openai.com", modelId = "gpt-4o-mini"))
        advanceUntilIdle()
        vm.compareWith("gpt-5.5")
        val review = vm.uiState.value.photoJobPrompt!!.review
        assertTrue(review.reachesCap)
        assertEquals(31_500_000L, review.nanoUsd)
        assertEquals("OpenAI" to "gpt-5.5", review.destination to review.modelId)
        assertFalse(review.unencrypted)
        assertTrue(requests.isEmpty())
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals("gpt-5.5", requests.single().modelId)
        val compared = active(vm).messages.last()
        assertTrue(compared.comparison)
        vm.retryMessage(compared.id)
        assertEquals(review.nanoUsd, vm.uiState.value.photoJobPrompt!!.review.nanoUsd)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals(listOf("gpt-5.5", "gpt-5.5"), requests.map { it.modelId })
        assertEquals("gpt-4o-mini", vm.uiState.value.relayConfig.modelId)
    }

    @Test fun retryAndEditCountTheCostOfTheAnswersTheyReplace() = runTest(dispatcher) {
        loadQuestion(cap = 30_000_000L)
        val question = saved.single().messages.first()
        val vm = model(config = RelayConfig(baseUrl = "https://api.openai.com", modelId = "gpt-4o-mini"))
        advanceUntilIdle()
        vm.retryMessage("a")
        advanceUntilIdle()
        assertEquals("The first retry stays under the cap", 1, requests.size)
        // The original answer cost US$0.02 and is now a hidden version. It still counts.
        vm.setSpendCap("chat", 20_000_000L)
        advanceUntilIdle()
        vm.retryMessage(active(vm).messages.last().id)
        val spent = vm.uiState.value.photoJobPrompt!!.review.spentNanoUsd
        assertTrue("Spent $spent", spent >= 20_000_000L)
        vm.dismissPhotoJob()
        vm.startEditingMessage(question.id)
        vm.updateDraft("Compare again")
        vm.sendMessage()
        assertTrue(vm.uiState.value.photoJobPrompt!!.review.reachesCap)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals(2, requests.size)
        vm.updateDraft("Follow-up")
        vm.sendMessage()
        assertTrue(vm.uiState.value.photoJobPrompt!!.review.spentNanoUsd >= spent)
    }

    @Test fun aDismissedDialogCannotApproveOrCancelALaterAction() = runTest(dispatcher) {
        loadQuestion()
        val vm = model()
        advanceUntilIdle()
        vm.retryMessage("a")
        val first = vm.uiState.value.photoJobPrompt!!
        vm.dismissPhotoJob(first)
        vm.compareWith("other")
        val second = vm.uiState.value.photoJobPrompt!!
        vm.confirmPhotoJob(first)
        vm.dismissPhotoJob(first)
        advanceUntilIdle()
        assertTrue(requests.isEmpty())
        assertSame(second, vm.uiState.value.photoJobPrompt)
        vm.confirmPhotoJob(second)
        advanceUntilIdle()
        assertEquals("other", requests.single().modelId)
    }

    @Test fun retryAndCompareReviewTheQuestionPhotosAndKeepTheUnrelatedDraft() = runTest(dispatcher) {
        for (compare in listOf(false, true)) {
            requests.clear()
            loadQuestion(11, cap = null)
            val vm = model(2, Grids())
            advanceUntilIdle()
            vm.updateDraft("Later")
            val original = active(vm)
            fun ask() = if (compare) vm.compareWith("other") else vm.retryMessage("a")
            ask()
            val prompt = vm.uiState.value.photoJobPrompt!!.review
            assertEquals(11, prompt.photos)
            assertEquals(3, prompt.requests)
            assertNull(prompt.nanoUsd)
            vm.dismissPhotoJob()
            advanceUntilIdle()
            assertEquals(original, active(vm))
            assertTrue(requests.isEmpty())
            ask()
            vm.confirmPhotoJob()
            advanceUntilIdle()
            assertEquals(3, requests.size)
            assertTrue(requests.all { it.modelId == if (compare) "other" else "local" })
            assertEquals(compare, active(vm).messages.last().comparison)
            assertEquals("Later", vm.uiState.value.draftText)
            vm.viewModelScope.cancel()
        }
    }

    @Test fun aChangedDraftConnectionOrChatCannotReuseApproval() = runTest(dispatcher) {
        loadQuestion()
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("Initial")
        vm.sendMessage()
        vm.updateDraft("Changed")
        vm.confirmPhotoJob()
        assertEquals("Changed", vm.uiState.value.draftText)
        assertTrue(requests.isEmpty())
        vm.retryMessage("a")
        val config = vm.uiState.value.relayConfig
        vm.saveRelaySettings(config.route, config.baseUrl, "changed", null, config.maxContextTokensBudget,
            config.maxImagesPerRequest, config.streamingEnabled, false, false)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals("Original answer", active(vm).messages.last().content)
        assertTrue(requests.isEmpty())
        vm.compareWith("another")
        assertNotNull(vm.uiState.value.photoJobPrompt)
        vm.createNewConversation()
        assertNull(vm.uiState.value.photoJobPrompt)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertTrue(requests.isEmpty())
        assertNull(vm.uiState.value.photoJobPrompt)
    }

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

    @Test fun askingAgainWithoutPhotosARestoreCouldNotBringBackAsksFirst() = runTest(dispatcher) {
        val file = AttachmentManifestItem("p", "receipt.jpg", "image/jpeg", 100, "")
        for (text in listOf("What is the total?", "")) for (compare in listOf(false, true)) {
            requests.clear()
            saved = listOf(Conversation("chat", "Restored", 1, 2, modelId = "local", messages = listOf(
                ChatMessage("q", "c", MessageRole.USER, text, 1, missingFiles = listOf(file)),
                ChatMessage("a", "c", MessageRole.ASSISTANT, "It says 12 euros.", 2, modelId = "local"))))
            val vm = model()
            advanceUntilIdle()
            val before = active(vm)
            fun ask() = if (compare) vm.compareWith("other") else vm.retryMessage("a")
            ask()
            advanceUntilIdle()
            assertEquals("compare=$compare text=$text", 0, requests.size)
            assertEquals(before, active(vm))
            if (text.isEmpty()) {
                assertNull(vm.uiState.value.photoJobPrompt)
                assertTrue(vm.uiState.value.notice!!.contains("nothing to send"))
            } else {
                assertEquals(1, vm.uiState.value.photoJobPrompt!!.review.missingFiles)
                vm.dismissPhotoJob()
                advanceUntilIdle()
                assertEquals(0, requests.size)
                assertEquals(before, active(vm))
                ask()
                vm.confirmPhotoJob()
                advanceUntilIdle()
                assertEquals(1, requests.size)
            }
            // A new question in the same chat still goes out without asking.
            requests.clear()
            vm.updateDraft("Thanks")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(1, requests.size)
        }
    }

    @Test fun everyKindOfSendSaysWhichEarlierMessageLostItsFilesAndNothingSavedChanges() = runTest(dispatcher) {
        val note = "[Orbit note: one or more photos or files from this message are not available. " +
            "Do not guess what they contained.]"
        val file = AttachmentManifestItem("p", "receipt.jpg", "image/jpeg", 100, "")
        val restored = listOf(
            ChatMessage("q", "c", MessageRole.USER, "What is the total?", 1, missingFiles = listOf(file)),
            ChatMessage("a", "c", MessageRole.ASSISTANT, "It says 12 euros.", 2, modelId = "local"))
        val actions = mapOf<String, (ChatViewModel) -> Unit>(
            "new version" to { vm: ChatViewModel -> vm.retryMessage(active(vm).messages.last().id) },
            "compare" to { vm: ChatViewModel -> vm.compareWith("other") },
            "try again" to { vm: ChatViewModel -> failAt = 2; vm.updateDraft("Sure?"); vm.sendMessage() })
        fun asked() = requests.last().messages.filter { it.role == MessageRole.USER }.map { it.content }
        for ((name, action) in actions) {
            requests.clear()
            failAt = 0
            saved = listOf(Conversation("chat", "Restored", 1, 2, modelId = "local", messages = restored))
            val vm = model()
            advanceUntilIdle()
            vm.updateDraft("Thanks")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(listOf("What is the total?\n\n$note", "Thanks"), asked())
            action(vm)
            advanceUntilIdle()
            if (name == "try again") {
                assertEquals(MessageStatus.FAILED, active(vm).messages.last().status)
                vm.retryMessage(active(vm).messages.last().id)
                advanceUntilIdle()
            }
            assertNull("$name asks nothing new", vm.uiState.value.photoJobPrompt)
            assertEquals(name, if (name == "try again") 3 else 2, requests.size)
            assertEquals(name, listOf("What is the total?\n\n$note", "Thanks") +
                (if (name == "try again") listOf("Sure?") else emptyList()), asked())
            assertTrue(requests.all { it.attachments.isEmpty() })
            for (messages in listOf(active(vm).messages, saved.single().messages)) {
                assertEquals(name, restored, messages.take(2))
                assertTrue(name, messages.none { it.content.contains("Orbit note") })
            }
        }
    }

    @Test fun askingARestoredQuestionAgainAlsoSaysItsFilesAreMissing() = runTest(dispatcher) {
        val file = AttachmentManifestItem("p", "receipt.jpg", "image/jpeg", 100, "")
        for (compare in listOf(false, true)) {
            requests.clear()
            val question = ChatMessage("q", "c", MessageRole.USER, "What is the total?", 1, missingFiles = listOf(file))
            saved = listOf(Conversation("chat", "Restored", 1, 2, modelId = "local", messages = listOf(question,
                ChatMessage("a", "c", MessageRole.ASSISTANT, "It says 12 euros.", 2, modelId = "local"))))
            val vm = model()
            advanceUntilIdle()
            if (compare) vm.compareWith("other") else vm.retryMessage("a")
            vm.confirmPhotoJob()
            advanceUntilIdle()
            val sent = requests.single().messages.last()
            assertTrue(sent.content.startsWith("What is the total?\n\n[Orbit note:"))
            assertEquals(1, sent.content.split("[Orbit note:").size - 1)
            assertEquals(question, active(vm).messages.first())
        }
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
        assertEquals(4, vm.uiState.value.photoJobPrompt!!.review.requests)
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
        assertEquals(1, vm.uiState.value.photoJobPrompt!!.review.requests)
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

    @Test fun aHostedPhotoPartWithAnUnknownOutcomeIsNotSentAgainUntilThePersonRetries() = runTest(dispatcher) {
        for (hosted in listOf(true, false)) {
            requests.clear()
            saved = emptyList()
            val url = if (hosted) "https://api.example.com/v1" else "http://127.0.0.1:11434"
            val vm = model(5, Grids(), config = RelayConfig(baseUrl = url, modelId = "local", maxImagesPerRequest = 5))
            advanceUntilIdle()
            busyAt = IntRange.EMPTY
            failAt = 2
            vm.updateDraft("Which receipt has the highest total?")
            for (i in 1..60) vm.addStagedAttachment(AttachmentManifestItem("p$i", "photo", "image/jpeg", 100, "local$i"))
            vm.sendMessage()
            vm.confirmPhotoJob()
            advanceUntilIdle()
            val reply = active(vm).messages.last()
            assertEquals(MessageStatus.COMPLETED, reply.status)
            if (!hosted) {
                // Three parts, one repeated, and the answer.
                assertEquals(5, requests.size)
                assertNull(reply.photoCoverage)
                continue
            }
            assertEquals(4, requests.size)
            assertTrue(reply.photoCoverage!!.maybeCounted)
            assertEquals((21..40).toList(), (reply.photoCoverage.missing + reply.photoCoverage.overviewOnly).sorted())
            vm.retryMessage(reply.id)
            vm.confirmPhotoJob()
            advanceUntilIdle()
            assertEquals(6, requests.size)
            assertTrue(requests[4].correlationId.endsWith("-photos-2-try-1"))
            assertNull(active(vm).messages.last().photoCoverage)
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
        assertEquals(ChatSend.Retry(reply.id), vm.uiState.value.photoJobPrompt!!.action)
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
        assertEquals(3, vm.uiState.value.photoJobPrompt!!.review.requests)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        val failed = active(vm).messages.last()
        assertEquals(MessageStatus.FAILED, failed.status)
        assertEquals(listOf(1, 2), failed.spend.map { it.output })
        assertTrue(failed.spend.all { it.photoRead })
        vm.retryMessage(failed.id)
        vm.confirmPhotoJob()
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
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals(2, requests.size)
        vm.cancelActiveSend()
        advanceUntilIdle()
        val cancelled = active(vm).messages.last()
        assertEquals(MessageStatus.CANCELLED, cancelled.status)
        assertEquals(listOf(1), cancelled.spend.map { it.output })
        assertEquals(cancelled.spend, saved.single().messages.last().spend)
        vm.retryMessage(cancelled.id)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals(4, requests.size)
        assertEquals(listOf(4, 3, 1), receipt(vm).map { it.receipt.output })
    }

    private val notesFile get() = java.io.File(folder.root, "orbit_photo_notes.json")
    private fun notes() = FilePhotoNotesStore(folder.root, dispatcher)

    /** Stages two photos on a one-photo limit: two reads, then the answer. */
    private fun askAboutTwo(vm: ChatViewModel, question: String = "Read both") {
        vm.updateDraft(question)
        repeat(2) { index ->
            vm.addStagedAttachment(AttachmentManifestItem("id" + index, "image", "image/jpeg", 100, "local" + index))
        }
        vm.sendMessage()
        vm.confirmPhotoJob()
    }

    @Test fun finishedReadsAndTheirCostSurviveTheAppBeingKilled() = runTest(dispatcher) {
        val vm = model(notes = notes())
        advanceUntilIdle()
        holdAt = 2
        askAboutTwo(vm)
        advanceUntilIdle()
        assertEquals(2, requests.size)
        // What is on disk while the second read is still on its way is all a killed app leaves behind.
        val onDisk = saved
        val notesOnDisk = notesFile.readBytes()
        assertEquals(listOf(1), onDisk.single { it.messages.isNotEmpty() }.messages.last().spend.map { it.output })
        vm.viewModelScope.cancel()
        advanceUntilIdle()
        saved = onDisk
        notesFile.writeBytes(notesOnDisk)

        val reopened = model(notes = notes())
        advanceUntilIdle()
        assertEquals("Reopening must not send anything", 2, requests.size)
        reopened.selectConversation(onDisk.single { it.messages.isNotEmpty() }.id)
        val failed = active(reopened).messages.last()
        assertEquals(MessageStatus.FAILED, failed.status)
        reopened.retryMessage(failed.id)
        reopened.confirmPhotoJob()
        advanceUntilIdle()
        // Only the unfinished read and the answer go out again.
        assertEquals(4, requests.size)
        assertTrue(requests[2].correlationId, requests[2].correlationId.contains("-photos-2-"))
        assertEquals("Answer 4", active(reopened).messages.last().content)
        assertEquals(listOf(4, 3, 1), receipt(reopened).map { it.receipt.output })
        assertFalse("Notes go once the question is answered", notesFile.exists())
    }

    @Test fun savedReadsAreRemovedWithTheirChatAndNeverKeptForTemporaryChats() = runTest(dispatcher) {
        val vm = model(notes = notes())
        advanceUntilIdle()
        holdAt = 2
        askAboutTwo(vm)
        advanceUntilIdle()
        vm.cancelActiveSend()
        advanceUntilIdle()
        assertTrue(notesFile.exists())
        vm.deleteConversation(active(vm).id)
        advanceUntilIdle()
        assertFalse(notesFile.exists())

        requests.clear()
        vm.startTemporaryChat()
        askAboutTwo(vm, "Private")
        advanceUntilIdle()
        assertEquals(2, requests.size)
        assertFalse(notesFile.exists())
        vm.cancelActiveSend()
        advanceUntilIdle()
        vm.leaveTemporaryChat()
        advanceUntilIdle()

        requests.clear()
        askAboutTwo(vm, "Again")
        advanceUntilIdle()
        assertTrue(notesFile.exists())
        vm.deleteAllLocalData()
        advanceUntilIdle()
        assertFalse(notesFile.exists())
    }

    @Test fun damagedSavedReadsOnlyCostAnotherRead() = runTest(dispatcher) {
        notesFile.writeText("{\"notes\":[{")
        val vm = model(notes = notes())
        advanceUntilIdle()
        askAboutTwo(vm)
        advanceUntilIdle()
        assertEquals("Answer 3", active(vm).messages.last().content)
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
