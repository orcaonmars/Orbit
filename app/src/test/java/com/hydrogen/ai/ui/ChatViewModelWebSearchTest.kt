package com.hydrogen.ai.ui

import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelWebSearchTest {
    private val dispatcher = StandardTestDispatcher()
    private val root = Files.createTempDirectory("orbit-search").toFile()
    private val store = FileConversationStore(root, dispatcher)
    private val preferences = object : RelayConfigStore {
        var current = RelayConfig(baseUrl = "https://api.openai.com", modelId = "gpt-5", openAiProtocol = OpenAiProtocol.RESPONSES)
        override fun loadConfig() = current
        override fun saveConfig(config: RelayConfig) { current = config }
    }
    private val calls = mutableListOf<Pair<ChatDispatchRequest, RelayConfig>>()
    private var hold = false
    private val evidence = WebSearchResult(listOf(WebSource("Untrusted title", "https://source.example", "source.example", listOf(5))))
    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "ok")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            calls += request to config
            onStreamDelta(StreamDelta(textDelta = "First"))
            if (hold) awaitCancellation()
            return ChatDispatchResult.Success("First answer", config.modelId,
                GeminiTurnMetadata(webSearch = evidence.takeIf { config.webSearchEnabled }), wasStreamed = true)
        }
    }
    private fun model() = ChatViewModel(store, preferences,
        InMemoryRelayCredentialStore(mapOf(preferences.current.route to "synthetic")), backend)

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() {
        Dispatchers.resetMain()
        root.deleteRecursively()
    }

    @Test fun webOmitsPrivateInstructionsWhileNormalConversationStillUsesThem() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.savePersonal(PersonalProfile(name = "Private Name"))
        vm.setMemoryEnabled(true)
        assertTrue(vm.addMemory("Private memory"))
        val projectId = vm.createProject("Private name", "Private instructions")!!
        assertTrue(vm.addProjectFile(projectId, "secret.txt", "Private file", false))
        assertTrue(vm.addProjectFile(projectId, "secret.txt", "Private priority", false))
        vm.moveProjectFile(projectId, vm.uiState.value.projects.single().files.last().id, ProjectFileMove.UP)
        vm.newChatInProject(projectId)
        advanceUntilIdle()
        vm.setSystemPrompt(vm.uiState.value.activeConversationId!!, "Private prompt")
        vm.setWebSearch(true)
        vm.updateDraft("Current public facts")
        vm.sendMessage()
        advanceUntilIdle()
        val (request, config) = calls.single()
        assertTrue(config.webSearchEnabled)
        assertEquals(OrbitInstructions.WEB_STYLE, request.messages.first().content)
        assertFalse(request.messages.any { it.content.contains("Private") })
        val reply = vm.uiState.value.activeConversation!!.messages.last()
        assertEquals(evidence, reply.turnMetadata?.webSearch)
        assertEquals("First answer", reply.content)
        assertTrue(reply.requestProfile!!.webSearchEnabled)
        val saved = store.loadConversations().single { it.id == vm.uiState.value.activeConversationId }
        assertTrue(saved.preferredConnection!!.webSearchEnabled)
        assertEquals(evidence, saved.messages.last().turnMetadata?.webSearch)
        vm.setWebSearch(false)
        vm.updateDraft("Continue")
        vm.sendMessage()
        advanceUntilIdle()
        val followUp = calls.last()
        assertFalse(followUp.second.webSearchEnabled)
        val instructions = followUp.first.messages.first().content
        assertTrue(instructions.indexOf("Private priority") in 0 until instructions.indexOf("Private file"))
        for (value in listOf("Private Name", "Private memory", "Private instructions", "Private file", "Private prompt")) {
            assertTrue(value, value in instructions)
        }
        assertFalse(followUp.first.messages.any { "Untrusted title" in it.content || "source.example" in it.content })
    }

    @Test fun stopCancelsStreamingSearchAndRetryWithSearchOffGetsFreshIdentity() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.setWebSearch(true)
        hold = true
        vm.updateDraft("Search")
        vm.sendMessage()
        runCurrent()
        vm.setWebSearch(false)
        assertTrue(vm.uiState.value.relayConfig.webSearchEnabled)
        vm.cancelActiveSend()
        advanceUntilIdle()
        val stopped = vm.uiState.value.activeConversation!!.messages.last()
        assertEquals(MessageStatus.CANCELLED, stopped.status)
        assertEquals("First", stopped.content)
        assertNull(stopped.turnMetadata?.webSearch)
        hold = false
        vm.setWebSearch(false)
        vm.retryMessage(stopped.id)
        advanceUntilIdle()
        assertEquals(listOf(true, false), calls.map { it.second.webSearchEnabled })
        assertNotEquals(calls[0].first.correlationId, calls[1].first.correlationId)
    }

    @Test fun readingAndAnswerWithPhotosNeverAskForSearchAndKeepConnectionPreference() = runTest(dispatcher) {
        val vm = model()
        advanceUntilIdle()
        vm.setWebSearch(true)
        vm.updateDraft("Read all the photos")
        repeat(40) {
            assertTrue(vm.addStagedAttachment(AttachmentManifestItem("$it", "pic$it.png", "image/png", 90, "file:/synthetic/$it.png")))
        }
        assertTrue(vm.contextUsage().webSearchPaused)
        vm.sendMessage()
        assertEquals(3, vm.uiState.value.photoJobPrompt!!.review.requests)
        vm.confirmPhotoJob()
        advanceUntilIdle()
        assertEquals("Two reading requests plus the answer", 3, calls.size)
        assertTrue(calls.none { it.second.webSearchEnabled })
        assertTrue(vm.uiState.value.relayConfig.webSearchEnabled)
        assertFalse(vm.uiState.value.activeConversation!!.messages.last().requestProfile!!.webSearchEnabled)
        vm.updateDraft("Second question")
        assertTrue(vm.contextUsage().webSearchPaused)
    }
}
