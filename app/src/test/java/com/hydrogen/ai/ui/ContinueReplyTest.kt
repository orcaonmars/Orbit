package com.hydrogen.ai.ui

import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ContinuePolicy
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.ReplyContinuation
import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ContinueReplyTest {
    @get:Rule val root = TemporaryFolder()
    private val main = StandardTestDispatcher()
    private val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")
    private val calls = mutableListOf<ChatDispatchRequest>()
    private var answer: suspend (Int, suspend (StreamDelta) -> Unit) -> ChatDispatchResult = { _, _ -> error("not set") }

    @Before fun setUp() = Dispatchers.setMain(main)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun model() = ChatViewModel(FileConversationStore(root.root, main), object : RelayConfigStore {
        override fun loadConfig() = config
        override fun saveConfig(config: RelayConfig) = Unit
    }, InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to "test-key")), object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "ok")
        override suspend fun sendChat(
            request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult {
            calls += request
            return answer(calls.size, onStreamDelta)
        }
    }) { 500L }

    private fun ChatViewModel.last() = uiState.value.activeConversation!!.messages.last()

    @Test fun continueAsksForTheRestAndAddsItToTheSameReply() = runTest(main) {
        answer = { call, words ->
            words(StreamDelta(textDelta = if (call == 1) "The tide turns" else " at noon"))
            if (call == 1) {
                words(StreamDelta(textDelta = " at "))
                awaitCancellation()
            }
            // This model starts a little before the place it was asked to go on from.
            ChatDispatchResult.Success("tide turns at noon.", config.modelId, wasStreamed = true)
        }
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("When does the tide turn?")
        vm.sendMessage()
        advanceUntilIdle()
        vm.cancelActiveSend()
        advanceUntilIdle()
        val stopped = vm.last()
        assertEquals(MessageStatus.CANCELLED, stopped.status)
        assertEquals("Words held for the next frame are kept", "The tide turns at ", stopped.content)

        vm.continueMessage(stopped.id)
        advanceUntilIdle()
        val messages = vm.uiState.value.activeConversation!!.messages
        assertEquals(2, messages.size)
        assertEquals(MessageStatus.COMPLETED, messages.last().status)
        assertEquals("The tide turns at noon.", messages.last().content)
        assertTrue("It is still one reply, not another version", messages.last().otherVersions.isEmpty())
        // The request ends with the question, what was written and the request for the rest.
        val sent = calls[1].messages.takeLast(3)
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER), sent.map { it.role })
        assertEquals(listOf("When does the tide turn?", "The tide turns at ", ReplyContinuation.REQUEST), sent.map { it.content })
        assertNotEquals("A different request needs its own id", calls[0].correlationId, calls[1].correlationId)
    }

    @Test fun stoppingAgainKeepsBothParts() = runTest(main) {
        answer = { call, words ->
            words(StreamDelta(textDelta = if (call == 1) "One " else "two "))
            awaitCancellation()
        }
        val vm = model()
        advanceUntilIdle()
        vm.updateDraft("Count")
        vm.sendMessage()
        advanceUntilIdle()
        repeat(2) {
            vm.cancelActiveSend()
            advanceUntilIdle()
            if (it == 0) vm.continueMessage(vm.last().id)
            advanceUntilIdle()
        }
        assertEquals("One two ", vm.last().content)
        assertEquals(MessageStatus.CANCELLED, vm.last().status)
    }

    private val question = ChatMessage("q", "t", MessageRole.USER, "Why?", 1L)
    private val stopped = ChatMessage("a", "t", MessageRole.ASSISTANT, "Because", 2L, status = MessageStatus.CANCELLED)

    private fun offered(reply: ChatMessage, asked: ChatMessage = question, after: List<ChatMessage> = emptyList()) =
        ContinuePolicy.canContinue(listOf(asked, reply) + after, "a", photoLimit = 2)

    @Test fun onlyAStoppedNewestTextReplyCanGoOn() {
        assertTrue(offered(stopped))
        assertFalse(offered(stopped.copy(status = MessageStatus.COMPLETED)))
        assertFalse(offered(stopped.copy(status = MessageStatus.FAILED)))
        assertFalse(offered(stopped.copy(content = " ")))
        assertFalse(offered(stopped.copy(content = "x".repeat(ContinuePolicy.MAX_WRITTEN_CHARS + 1))))
        assertFalse(offered(stopped.copy(comparison = true)))
        assertFalse("Never ask twice for a tool", offered(stopped.copy(
            turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord("1", "look_up", "{}"))))))
        assertFalse(offered(stopped, after = listOf(question.copy(id = "q2"))))
        val photo = AttachmentManifestItem("p", "tide.png", "image/png", 1L, "")
        assertTrue(offered(stopped, question.copy(attachments = listOf(photo))))
        assertFalse(offered(stopped, question.copy(attachments = List(3) { photo.copy(id = "p$it") })))
    }

    @Test fun joiningKeepsThoughtsAndDropsRepeatedWords() {
        val written = stopped.copy(content = "The tide turns", turnMetadata = GeminiTurnMetadata(thinkingSummary = "Moon. "))
        fun joined(text: String) = (ReplyContinuation.join(written, ChatDispatchResult.Success(text, "m",
            GeminiTurnMetadata(thinkingSummary = "Sun."), wasStreamed = true)) as ChatDispatchResult.Success)
        assertEquals("The tide turns at noon", joined(" at noon").assistantText)
        assertEquals("The tide turns at noon", joined("The tide turns at noon").assistantText)
        assertEquals("The tide turns at noon", joined("tide turns at noon").assistantText)
        assertEquals("Moon. Sun.", joined(" at noon").turnMetadata?.thinkingSummary)
        // One shared letter is not a repeat.
        assertEquals("The tide turnssouth", joined("south").assistantText)
    }
}
