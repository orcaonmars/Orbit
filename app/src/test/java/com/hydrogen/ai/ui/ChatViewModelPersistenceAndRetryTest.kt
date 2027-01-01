package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
class ChatViewModelPersistenceAndRetryTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeConfigStore(initial: RelayConfig) : RelayConfigStore {
        private var config = initial
        override fun loadConfig(): RelayConfig = config
        override fun saveConfig(config: RelayConfig) {
            this.config = config
        }
    }

    private fun testConfig() = RelayConfig(
        route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
        modelId = "gemini-2.5-flash"
    )

    @Test
    fun restartReconcilesInterruptedMessagesWithoutFabricationAndAllowsRetry() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-restart").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val interrupted = Conversation(
                id = "conv-1",
                title = "Interrupted chat",
                createdAtEpochMs = 100L,
                updatedAtEpochMs = 200L,
                route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
                modelId = "gemini-2.5-flash",
                preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(testConfig()),
                messages = listOf(
                    ChatMessage(
                        id = "u1",
                        correlationId = "corr-1",
                        role = MessageRole.USER,
                        content = "Describe image",
                        createdAtEpochMs = 150L,
                        attachments = listOf(
                            AttachmentManifestItem("att-1", "snap.png", "image/png", 42L, "file:/tmp/snap.png")
                        )
                    ),
                    ChatMessage(
                        id = "a1",
                        correlationId = "corr-1",
                        role = MessageRole.ASSISTANT,
                        content = "Partial answer",
                        createdAtEpochMs = 160L,
                        status = MessageStatus.STREAMING
                    )
                )
            )
            store.saveConversations(listOf(interrupted))

            var capturedAttachments: List<AttachmentManifestItem> = emptyList()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    capturedAttachments = request.attachments
                    return ChatDispatchResult.Success(
                        assistantText = "Recovered full reply",
                        modelId = config.modelId,
                        wasStreamed = false,
                        usedVision = true
                    )
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 500L }
            advanceUntilIdle()

            val loadedMsg = vm.uiState.value.activeConversation!!.messages[1]
            assertEquals(MessageStatus.FAILED, loadedMsg.status)
            assertEquals("Partial answer", loadedMsg.content)
            assertNotNull(loadedMsg.error)
            assertEquals("local_lifecycle", loadedMsg.error?.sourceLayer)
            assertEquals(MessageStatus.FAILED, store.loadConversations().first().messages[1].status)

            vm.retryMessage("a1")
            advanceUntilIdle()

            val retriedMsg = vm.uiState.value.activeConversation!!.messages[1]
            assertEquals(MessageStatus.COMPLETED, retriedMsg.status)
            assertEquals("Recovered full reply", retriedMsg.content)
            assertEquals("corr-1", retriedMsg.correlationId)
            assertEquals("Partial answer", retriedMsg.otherVersions.single().messages.single().content)
            assertEquals("Partial answer", store.loadConversations().first().messages[1].otherVersions.single().messages.single().content)
            vm.showVersion(retriedMsg.id, 0)
            advanceUntilIdle()
            assertEquals("Partial answer", vm.uiState.value.activeConversation!!.messages[1].content)
            assertEquals(1, capturedAttachments.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cancelAcrossConversationSwitchPreservesPartialOutputAndPersistsAcrossRestart() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-cancel").toFile()
        val holdForever = CompletableDeferred<Unit>()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val streamStarted = CompletableDeferred<Unit>()

            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    onStreamDelta(StreamDelta(textDelta = "Hello partial"))
                    streamStarted.complete(Unit)
                    holdForever.await()
                    return ChatDispatchResult.Success(
                        assistantText = "Never reached",
                        modelId = config.modelId,
                        wasStreamed = true
                    )
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 1_000L }
            advanceUntilIdle()

            val firstConvId = vm.uiState.value.activeConversationId!!
            vm.updateDraft("Stream something")
            vm.sendMessage()
            runCurrent()
            streamStarted.await()

            vm.createNewConversation()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.isSending)

            vm.cancelActiveSend()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isSending)

            val restartedVm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 2_000L }
            advanceUntilIdle()

            val assistantMsg = restartedVm.uiState.value.conversations.first { it.id == firstConvId }.messages.last()
            assertEquals(MessageStatus.CANCELLED, assistantMsg.status)
            assertEquals("Hello partial", assistantMsg.content)
        } finally {
            holdForever.cancel()
            runCurrent()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun unexpectedBackendExceptionFailsCleanlyAndAttachmentCleanupRespectsReferences() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-cleanup").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val deletedUris = mutableListOf<String>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    throw IllegalStateException("Boom")
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(
                conversationStore = store,
                configStore = FakeConfigStore(testConfig()),
                credentialStore = creds,
                backend = backend,
                onDeleteLocalAttachment = { deletedUris += it }
            ) { 1_000L }
            advanceUntilIdle()

            val att = AttachmentManifestItem("att-del", "img.png", "image/png", 10L, "file:/tmp/img.png")
            vm.addStagedAttachment(att)
            vm.updateDraft("Hi")
            vm.sendMessage()
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isSending)
            val failedMsg = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.FAILED, failedMsg.status)
            assertEquals(ProviderErrorCategory.UNKNOWN_PROTOCOL, failedMsg.error?.category)
            assertEquals(CLIENT_FAILURE_MESSAGE, failedMsg.error?.userMessage)
            assertEquals("IllegalStateException: Boom", failedMsg.error?.technicalDetail)

            val convId = vm.uiState.value.activeConversationId!!
            vm.deleteConversation(convId)
            advanceUntilIdle()
            assertEquals(listOf("file:/tmp/img.png"), deletedUris)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun persistedMessageAttachmentsAndConfiguredModelSurviveRestartAndNewChat() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-att-persist").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val customConfig = RelayConfig(
                route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
                modelId = "gemini-2.5-pro"
            )
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult = ChatDispatchResult.Success(
                    assistantText = "Image noted",
                    modelId = config.modelId,
                    wasStreamed = false,
                    usedVision = true
                )
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(customConfig), creds, backend) { 1_000L }
            advanceUntilIdle()

            val att = AttachmentManifestItem("att-keep", "chart.png", "image/png", 128L, "file:/tmp/chart.png")
            vm.addStagedAttachment(att)
            vm.updateDraft("Analyze chart")
            vm.sendMessage()
            advanceUntilIdle()

            vm.createNewConversation()
            advanceUntilIdle()
            assertEquals("gemini-2.5-pro", vm.uiState.value.activeConversation?.modelId)

            val restartedVm = ChatViewModel(store, FakeConfigStore(customConfig), creds, backend) { 2_000L }
            advanceUntilIdle()

            val savedWithAttachment = restartedVm.uiState.value.conversations.first { conv ->
                conv.messages.any { it.attachments.isNotEmpty() }
            }
            assertEquals("Analyze chart", savedWithAttachment.messages.first().content)
            assertEquals("file:/tmp/chart.png", savedWithAttachment.messages.first().attachments.single().localUri)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun deletingStreamingConversationCancelsSendAndAllowsSubsequentChat() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-del-stream").toFile()
        val holdForever = CompletableDeferred<Unit>()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val streamStarted = CompletableDeferred<Unit>()
            var callCount = 0

            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    callCount += 1
                    if (callCount == 1) {
                        onStreamDelta(StreamDelta(textDelta = "Partial"))
                        streamStarted.complete(Unit)
                        holdForever.await()
                    }
                    return ChatDispatchResult.Success(
                        assistantText = "Follow-up reply",
                        modelId = config.modelId,
                        wasStreamed = false
                    )
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 1_000L }
            advanceUntilIdle()

            val streamingConvId = vm.uiState.value.activeConversationId!!
            vm.updateDraft("First prompt")
            vm.sendMessage()
            runCurrent()
            streamStarted.await()
            assertTrue(vm.uiState.value.isSending)

            vm.deleteConversation(streamingConvId)
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isSending)
            assertFalse(vm.uiState.value.conversations.any { it.id == streamingConvId })

            vm.updateDraft("Second prompt")
            vm.sendMessage()
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isSending)
            val reply = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.COMPLETED, reply.status)
            assertEquals("Follow-up reply", reply.content)
        } finally {
            holdForever.cancel()
            runCurrent()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun preflightOmittedAttachmentsAreMarkedPreservedLocallyAndRemovedAttachmentRecalculatesWarnings() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-omit").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val config = RelayConfig(
                route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
                modelId = "gemini-2.5-flash",
                maxImagesPerRequest = 2
            )
            var dispatchedAttachmentIds: List<String> = emptyList()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    dispatchedAttachmentIds = request.attachments.map { it.id }
                    return ChatDispatchResult.Success(
                        assistantText = "Handled 2 newest",
                        modelId = config.modelId,
                        wasStreamed = false,
                        usedVision = true
                    )
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(config), creds, backend) { 1_000L }
            advanceUntilIdle()

            val a1 = AttachmentManifestItem("a1", "1.png", "image/png", 10L, "file:/tmp/1.png")
            val a2 = AttachmentManifestItem("a2", "2.png", "image/png", 10L, "file:/tmp/2.png")
            val a3 = AttachmentManifestItem("a3", "3.png", "image/png", 10L, "file:/tmp/3.png")
            val a4 = AttachmentManifestItem("a4", "4.png", "image/png", 10L, "file:/tmp/4.png")

            vm.addStagedAttachment(a1)
            vm.addStagedAttachment(a2)
            assertTrue(vm.uiState.value.preflightWarnings.isEmpty())

            // Over the limit while staged: the tray explains it next to the photos, so no top notice repeats it.
            vm.addStagedAttachment(a3)
            vm.addStagedAttachment(a4)
            assertTrue(vm.uiState.value.preflightWarnings.isEmpty())

            vm.removeStagedAttachment("a4")
            assertEquals(3, vm.uiState.value.stagedAttachments.size)
            assertTrue(vm.uiState.value.preflightWarnings.isEmpty())

            vm.updateDraft("Check three images")
            vm.sendMessage()
            assertEquals(3, vm.uiState.value.photoJobPrompt!!.review.requests)
            vm.confirmPhotoJob()
            advanceUntilIdle()
            // Once sent, the tray is gone and the notice says what happened to the photos.
            assertEquals(1, vm.uiState.value.preflightWarnings.size)

            // Without a grid composer only what fits is sent, but the chat keeps all three unmarked originals.
            assertEquals(listOf("a1", "a2"), dispatchedAttachmentIds)
            val userAttachments = vm.uiState.value.activeConversation!!.messages.first().attachments
            assertEquals(3, userAttachments.size)
            assertFalse(userAttachments.any { it.omittedFromRemote })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun newChatParksAttachmentsAndClearDeletesUnreferencedLocalFiles() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-clear-staged").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val deletedUris = mutableListOf<String>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult = error("unused")
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(
                conversationStore = store,
                configStore = FakeConfigStore(testConfig()),
                credentialStore = creds,
                backend = backend,
                onDeleteLocalAttachment = { deletedUris += it }
            ) { 1_000L }
            advanceUntilIdle()

            vm.addStagedAttachment(AttachmentManifestItem("s1", "one.png", "image/png", 10L, "file:/tmp/one.png"))
            vm.clearStagedAttachments()
            assertTrue(vm.uiState.value.stagedAttachments.isEmpty())
            assertEquals(listOf("file:/tmp/one.png"), deletedUris)

            val first = vm.uiState.value.activeConversationId!!
            vm.addStagedAttachment(AttachmentManifestItem("s2", "two.png", "image/png", 10L, "file:/tmp/two.png"))
            vm.createNewConversation()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.stagedAttachments.isEmpty())
            assertEquals(listOf("file:/tmp/one.png"), deletedUris)
            vm.selectConversation(first)
            assertEquals(listOf("s2"), vm.uiState.value.stagedAttachments.map { it.id })
            vm.clearStagedAttachments()
            assertEquals(listOf("file:/tmp/one.png", "file:/tmp/two.png"), deletedUris)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun unsentDraftStaysWithItsOwnChat() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-drafts").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
                    error("unused")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult = error("unused")
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 1_000L }
            advanceUntilIdle()

            val first = vm.uiState.value.activeConversationId!!
            vm.updateDraft("half-written question")
            vm.createNewConversation()
            advanceUntilIdle()
            val second = vm.uiState.value.activeConversationId!!
            assertTrue(first != second)
            assertEquals("a new chat starts with an empty composer", "", vm.uiState.value.draftText)

            vm.updateDraft("other idea")
            vm.selectConversation(first)
            assertEquals("half-written question", vm.uiState.value.draftText)
            vm.selectConversation(second)
            assertEquals("other idea", vm.uiState.value.draftText)
            vm.selectConversation(second)
            assertEquals("re-selecting the open chat keeps its draft", "other idea", vm.uiState.value.draftText)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun firstPromptGivesACleanTitleAndRenamesAreKept() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-titles").toFile()
        try {
            val store: ConversationStore = FileConversationStore(tempDir, testDispatcher)
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
                    error("unused")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult = ChatDispatchResult.Success(
                    assistantText = "ok",
                    modelId = config.modelId,
                    wasStreamed = false
                )
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 1_000L }
            advanceUntilIdle()
            fun activeTitle() = vm.uiState.value.activeConversation!!.title

            assertEquals("New chat", activeTitle())
            vm.updateDraft("## **explain** how `git rebase` works. Then compare it to merge.")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals("Explain how git rebase works.", activeTitle())

            vm.updateDraft("Something else entirely")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals("the title is set once", "Explain how git rebase works.", activeTitle())

            vm.renameConversation(vm.uiState.value.activeConversationId!!, "My rebase notes")
            vm.updateDraft("one more")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals("My rebase notes", activeTitle())
        } finally {
            tempDir.deleteRecursively()
        }
    }
    @Test fun longChatDispatchKeepsLatestQuestionAndSystemWithoutSendingOldHistory() = runTest(testDispatcher) {
        val root = Files.createTempDirectory("orbit-context-budget").toFile()
        try {
            val store = FileConversationStore(root, testDispatcher)
            val config = testConfig().copy(maxContextTokensBudget = 4000)
            val old = ChatMessage(id = "old-user", correlationId = "old", role = MessageRole.USER,
                content = "x".repeat(20000), createdAtEpochMs = 1L)
            val answer = ChatMessage(id = "old-answer", correlationId = "old", role = MessageRole.ASSISTANT,
                content = "y".repeat(20000), createdAtEpochMs = 2L, status = MessageStatus.COMPLETED)
            store.saveConversations(listOf(Conversation(id = "long", title = "Long", createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L, route = config.route, modelId = config.modelId, messages = listOf(old, answer),
                preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(config))))
            val captured = mutableListOf<ChatDispatchRequest>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    captured += request
                    return ChatDispatchResult.Success(assistantText = "Reply", modelId = config.modelId, wasStreamed = false)
                }
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "fixture-key"))
            val vm = ChatViewModel(store, FakeConfigStore(config), creds, backend) { 1000L }
            advanceUntilIdle()
            vm.updateDraft("Latest follow-up")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(1, captured.size)
            assertEquals("Latest follow-up", captured.single().messages.last().content)
            assertTrue(captured.single().messages.any { it.role == MessageRole.SYSTEM })
            assertFalse(captured.single().messages.any { it.id == old.id || it.id == answer.id })
            assertTrue(vm.uiState.value.activeConversation!!.messages.any { it.id == old.id })
            vm.updateDraft("z".repeat(20000))
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(1, captured.size)
            assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED, vm.uiState.value.activeConversation!!.messages.last().error?.category)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun firstAndOnlyVisibleStreamChunkSurvivesRestartWhileProviderPauses() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-first-stream-checkpoint").toFile()
        val hold = CompletableDeferred<Unit>()
        try {
            val store = FileConversationStore(tempDir, testDispatcher)
            val firstChunk = CompletableDeferred<Unit>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    onStreamDelta(StreamDelta(textDelta = "Visible partial reply"))
                    firstChunk.complete(Unit)
                    hold.await()
                    return ChatDispatchResult.Success("Never reached", config.modelId, wasStreamed = true)
                }
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 1_000L }
            advanceUntilIdle()
            vm.updateDraft("Wait for the first chunk")
            vm.sendMessage()
            runCurrent()
            firstChunk.await()

            val visible = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.STREAMING, visible.status)
            assertEquals("Visible partial reply", visible.content)
            val persisted = store.loadConversations().single().messages.last()
            assertEquals("Visible partial reply", persisted.content)

            val restartedVm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 5_000L }
            advanceUntilIdle()
            val recovered = restartedVm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.FAILED, recovered.status)
            assertEquals("Visible partial reply", recovered.content)
            assertEquals("local_lifecycle", recovered.error?.sourceLayer)
        } finally {
            hold.cancel()
            runCurrent()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun streamingCheckpointsPersistBoundedPartialOutputForRestartRecovery() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-stream-checkpoint").toFile()
        val holdForever = CompletableDeferred<Unit>()
        try {
            val backingStore = FileConversationStore(tempDir, testDispatcher)
            var saveCount = 0
            val countingStore = object : ConversationStore by backingStore {
                override suspend fun saveConversations(conversations: List<Conversation>) {
                    saveCount += 1
                    backingStore.saveConversations(conversations)
                }
            }
            var now = 1_000L
            val checkpointed = CompletableDeferred<Unit>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    repeat(10) { onStreamDelta(StreamDelta(textDelta = "a".repeat(10))) }
                    onStreamDelta(StreamDelta(textDelta = "b".repeat(200)))
                    now = 1_500L
                    repeat(5) { onStreamDelta(StreamDelta(textDelta = "c".repeat(10))) }
                    now = 3_500L
                    onStreamDelta(StreamDelta(textDelta = "d".repeat(10)))
                    checkpointed.complete(Unit)
                    holdForever.await()
                    return ChatDispatchResult.Success(
                        assistantText = "Never reached",
                        modelId = config.modelId,
                        wasStreamed = true
                    )
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(countingStore, FakeConfigStore(testConfig()), creds, backend) { now }
            advanceUntilIdle()
            val savesBeforeSend = saveCount

            vm.updateDraft("Stream long answer")
            vm.sendMessage()
            runCurrent()
            checkpointed.await()

            // One staged save, one first-chunk save and one timed checkpoint; fast deltas do not trigger per-chunk writes.
            assertEquals(3, saveCount - savesBeforeSend)

            val restartedVm = ChatViewModel(backingStore, FakeConfigStore(testConfig()), creds, backend) { 5_000L }
            advanceUntilIdle()

            val recovered = restartedVm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.FAILED, recovered.status)
            assertEquals("a".repeat(100) + "b".repeat(200) + "c".repeat(50) + "d".repeat(10), recovered.content)
        } finally {
            holdForever.cancel()
            runCurrent()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun aSlowDiskNeverHoldsUpTheWordsOfAReplyInALongHistory() = runTest(testDispatcher) {
        val root = Files.createTempDirectory("hydrogen-vm-slow-disk").toFile()
        try {
            val text = "Words about the harbour and the early ferry. ".repeat(23_000)
            val old = (0 until 20).map { i -> Conversation("old$i", "Old $i", 1L, 2L + i, modelId = "gemini-2.5-flash",
                route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(testConfig()),
                messages = listOf(ChatMessage("m$i", "m$i", MessageRole.USER, text, 1L))) }
            assertTrue(old.sumOf { it.messages.single().content.length } > 20_000_000)
            val files = FileConversationStore(root, testDispatcher)
            files.saveConversations(old)
            val saves = mutableListOf<Long>()
            var writing = 0
            val slow = object : ConversationStore by files {
                override suspend fun saveConversations(conversations: List<Conversation>) {
                    assertEquals("Saves never overlap", 1, ++writing)
                    saves += testScheduler.currentTime
                    kotlinx.coroutines.delay(1_500)
                    files.saveConversations(conversations)
                    writing--
                }
            }
            var streamed = 0L
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "ok")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    val start = testScheduler.currentTime
                    repeat(200) { i ->
                        kotlinx.coroutines.delay(50)
                        onStreamDelta(StreamDelta(textDelta = "$i "))
                    }
                    streamed = testScheduler.currentTime - start
                    return ChatDispatchResult.Success((0 until 200).joinToString("") { "$it " }, config.modelId, wasStreamed = true)
                }
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(slow, FakeConfigStore(testConfig()), creds, backend) { testScheduler.currentTime }
            advanceUntilIdle()
            saves.clear()
            vm.updateDraft("Tell me more")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals("Only the 200 waits of 50 ms, none for the disk", 10_000L, streamed)
            // The question, one save about every 2 s of the 10 s, and the finished reply.
            assertTrue("${saves.size} saves", saves.size in 6..8)
            saves.drop(1).dropLast(1).zipWithNext { a, b -> assertTrue("$saves", b - a >= 1_900) }
            val stored = files.loadConversations()
            assertEquals(20, stored.size)
            assertEquals(vm.uiState.value.activeConversation!!.messages.last().content, stored.first().messages.last().content)
            assertEquals(MessageStatus.COMPLETED, stored.first().messages.last().status)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun temporaryChatStreamingNeverCheckpointsToStorage() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-temp-checkpoint").toFile()
        val holdForever = CompletableDeferred<Unit>()
        try {
            val backingStore = FileConversationStore(tempDir, testDispatcher)
            var saveCount = 0
            val countingStore = object : ConversationStore by backingStore {
                override suspend fun saveConversations(conversations: List<Conversation>) {
                    saveCount += 1
                    backingStore.saveConversations(conversations)
                }
            }
            var now = 1_000L
            val streamed = CompletableDeferred<Unit>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest,
                    config: RelayConfig,
                    bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    onStreamDelta(StreamDelta(textDelta = "x".repeat(300)))
                    now = 5_000L
                    onStreamDelta(StreamDelta(textDelta = "y".repeat(300)))
                    streamed.complete(Unit)
                    holdForever.await()
                    return ChatDispatchResult.Success(
                        assistantText = "Never reached",
                        modelId = config.modelId,
                        wasStreamed = true
                    )
                }
            }

            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(countingStore, FakeConfigStore(testConfig()), creds, backend) { now }
            advanceUntilIdle()
            vm.startTemporaryChat()
            val savesBeforeSend = saveCount

            vm.updateDraft("Private prompt")
            vm.sendMessage()
            runCurrent()
            streamed.await()

            // Only the initial staged save call runs (and SavedChatsOnly strips temporary chats); streaming never checkpoints.
            assertEquals(1, saveCount - savesBeforeSend)
            assertTrue(backingStore.loadConversations().none { it.temporary })
        } finally {
            holdForever.cancel()
            runCurrent()
            tempDir.deleteRecursively()
        }
    }
    @Test
    fun failingStreamCheckpointsThrottleAttemptsAndRecoverOnNextInterval() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("hydrogen-vm-stream-full-disk").toFile()
        val hold = CompletableDeferred<Unit>()
        try {
            val backingStore = FileConversationStore(tempDir, testDispatcher)
            var saveCount = 0
            var failWrites = false
            val store = object : ConversationStore by backingStore {
                override suspend fun saveConversations(conversations: List<Conversation>) {
                    saveCount++
                    if (failWrites) throw java.io.IOException("disk full")
                    backingStore.saveConversations(conversations)
                }
            }
            var recoverySaveIncrement = 0
            var now = 1_000L
            val checkpointed = CompletableDeferred<Unit>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    onStreamDelta(StreamDelta(textDelta = "start"))
                    failWrites = true
                    now = 3_500L
                    repeat(100) { onStreamDelta(StreamDelta(textDelta = "x")) }
                    // Saving no longer holds the words up, so let the attempt run.
                    repeat(50) { kotlinx.coroutines.yield() }
                    // Only the first attempt in this time window may hit the failed store.
                    val attemptedBeforeRecovery = saveCount
                    failWrites = false
                    now = 6_000L
                    onStreamDelta(StreamDelta(textDelta = " recovered"))
                    repeat(50) { kotlinx.coroutines.yield() }
                    recoverySaveIncrement = saveCount - attemptedBeforeRecovery
                    checkpointed.complete(Unit)
                    hold.await()
                    return ChatDispatchResult.Success("unreachable", config.modelId, wasStreamed = true)
                }
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { now }
            advanceUntilIdle()
            val before = saveCount
            vm.updateDraft("Checkpoint safely")
            vm.sendMessage()
            runCurrent()
            checkpointed.await()
            assertEquals(1, recoverySaveIncrement)
            assertEquals(4, saveCount - before) // staging, first chunk, one failed attempt, one recovered checkpoint
            assertEquals("start" + "x".repeat(100) + " recovered", backingStore.loadConversations().single().messages.last().content)
        } finally {
            hold.cancel()
            runCurrent()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cancellationRejectsNonCancellableBackendLateDeltaAndPersistsStop() = runTest(testDispatcher) {
        val root = Files.createTempDirectory("orbit-vm-stale-finally").toFile()
        try {
            val store = FileConversationStore(root, testDispatcher)
            var emittedLate = false
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(true, "synthetic")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig,
                    bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    onStreamDelta(StreamDelta(textDelta = "Hello partial"))
                    try { kotlinx.coroutines.awaitCancellation() }
                    finally {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            onStreamDelta(StreamDelta(textDelta = " STALE"))
                            emittedLate = true
                        }
                    }
                }
            }
            val creds = InMemoryRelayCredentialStore(mapOf(testConfig().route to "synthetic-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend) { 1000L }
            advanceUntilIdle()
            vm.updateDraft("Stop after partial")
            vm.sendMessage()
            runCurrent()
            assertEquals("Hello partial", vm.uiState.value.activeConversation!!.messages.last().content)
            vm.cancelActiveSend()
            advanceUntilIdle()
            assertTrue(emittedLate)
            val terminal = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.CANCELLED, terminal.status)
            assertEquals("Hello partial", terminal.content)
            assertFalse(vm.uiState.value.isSending)
            assertEquals(terminal, FileConversationStore(root, testDispatcher).loadConversations().single().messages.last())
        } finally { root.deleteRecursively() }
    }


    @Test
    fun staleStopCleanupCannotCancelAnImmediateRetryOfTheSameQuestion() = runTest(testDispatcher) {
        val directory = Files.createTempDirectory("orbit-retry").toFile()
        try {
            val store = FileConversationStore(directory, testDispatcher)
            val releaseOld = CompletableDeferred<Unit>()
            val releaseNew = CompletableDeferred<Unit>()
            val ids = mutableListOf<String>()
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(true, "ok")

                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    ids += request.correlationId
                    if (ids.size == 1) {
                        try {
                            awaitCancellation()
                        } finally {
                            withContext(NonCancellable) {
                                releaseOld.await()
                                onStreamDelta(StreamDelta("Old output"))
                            }
                        }
                    }
                    releaseNew.await()
                    return ChatDispatchResult.Success("Fresh answer", request.modelId)
                }
            }
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), InMemoryRelayCredentialStore(), backend)
            runCurrent()
            vm.updateDraft("Question")
            vm.sendMessage()
            runCurrent()
            vm.cancelActiveSend()
            runCurrent()
            val stopped = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.CANCELLED, stopped.status)
            vm.retryMessage(stopped.id)
            runCurrent()
            releaseOld.complete(Unit)
            runCurrent()
            val retry = vm.uiState.value
            releaseNew.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf(stopped.correlationId, stopped.correlationId), ids)
            assertTrue(retry.isSending)
            assertEquals("", retry.activeConversation!!.messages.last().content)
            val answer = store.loadConversations().single().messages.last()
            assertEquals(MessageStatus.COMPLETED, answer.status)
            assertEquals("Fresh answer", answer.content)
            assertFalse(vm.uiState.value.isSending)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aReplyInterruptedMidChatIsNeverResentAloneAndRetryKeepsItsTextAndTheLaterMessages() = runTest(testDispatcher) {
        val directory = Files.createTempDirectory("orbit-mid-chat-retry").toFile()
        try {
            val store: ConversationStore = FileConversationStore(directory, testDispatcher)
            fun message(id: String, role: MessageRole, text: String, status: MessageStatus = MessageStatus.COMPLETED) =
                ChatMessage(id = id, correlationId = "c-$id", role = role, content = text, createdAtEpochMs = 1L, status = status)
            store.saveConversations(listOf(Conversation(
                id = "chat", title = "Chat", createdAtEpochMs = 1L, updatedAtEpochMs = 2L,
                route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash",
                preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(testConfig()),
                messages = listOf(
                    message("u1", MessageRole.USER, "First"),
                    message("a1", MessageRole.ASSISTANT, "Half an answer", MessageStatus.STREAMING),
                    message("u2", MessageRole.USER, "Second"),
                    message("a2", MessageRole.ASSISTANT, "Later answer")
                )
            )))
            var calls = 0
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    calls++
                    return ChatDispatchResult.Success("Whole answer", config.modelId, wasStreamed = false)
                }
            }
            val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key"))
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), creds, backend)
            advanceUntilIdle()
            assertEquals("Reopening must not resend", 0, calls)
            val interrupted = vm.uiState.value.activeConversation!!.messages[1]
            assertTrue(interrupted.error!!.userMessage.contains("may still count it"))

            vm.retryMessage("a1")
            advanceUntilIdle()

            assertEquals(1, calls)
            val saved = store.loadConversations().single().messages
            assertEquals(listOf("First", "Whole answer", "Second", "Later answer"), saved.map { it.content })
            assertEquals(listOf("Half an answer"), saved[1].otherVersions.single().messages.map { it.content })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun openingASearchResultShowsTheVersionThatHoldsTheWordsAndKeepsTheOther() = runTest(testDispatcher) {
        val directory = Files.createTempDirectory("orbit-search-version").toFile()
        try {
            val store: ConversationStore = FileConversationStore(directory, testDispatcher)
            fun message(id: String, role: MessageRole, text: String) =
                ChatMessage(id = id, correlationId = "c-$id", role = role, content = text, createdAtEpochMs = 1L)
            fun chat(id: String, updated: Long, messages: List<ChatMessage>) = Conversation(
                id = id, title = id, createdAtEpochMs = 1L, updatedAtEpochMs = updated,
                route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash", messages = messages)
            val versions = com.hydrogen.ai.model.MessageVersions.addVersion(
                listOf(message("q", MessageRole.USER, "Name a tree"), message("old", MessageRole.ASSISTANT, "A redwood")),
                1, message("new", MessageRole.ASSISTANT, "An oak"))
            store.saveConversations(listOf(
                chat("other", 9L, listOf(message("o", MessageRole.USER, "Hello"))), chat("trees", 2L, versions)))
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(authenticated = true, detail = "ok")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult = error("Searching must not send anything")
            }
            val vm = ChatViewModel(store, FakeConfigStore(testConfig()), InMemoryRelayCredentialStore(), backend)
            advanceUntilIdle()

            vm.openSearchResult("trees", "oak")
            advanceUntilIdle()
            assertEquals("An oak", vm.uiState.value.activeConversation!!.messages.last().content)

            vm.openSearchResult("trees", " redwood ")
            advanceUntilIdle()
            val opened = vm.uiState.value.activeConversation!!
            assertEquals("trees", opened.id)
            assertEquals("A redwood", opened.messages.last().content)
            assertEquals("Reading must not move the chat", 2L, opened.updatedAtEpochMs)
            val saved = store.loadConversations().first { it.id == "trees" }.messages.last()
            assertEquals("An oak", saved.otherVersions.single().messages.single().content)
        } finally {
            directory.deleteRecursively()
        }
    }
}
