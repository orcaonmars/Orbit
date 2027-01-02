package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.mcp.FakeMcpServer
import com.hydrogen.ai.mcp.McpLimits
import com.hydrogen.ai.mcp.McpOAuth
import com.hydrogen.ai.mcp.McpServers
import com.hydrogen.ai.mcp.McpVault
import com.hydrogen.ai.mcp.ToolChoice
import com.hydrogen.ai.mcp.ToolPermit
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.TokenUsage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Tools in a real chat: a local tool server, and a stand-in for the model. */
@OptIn(ExperimentalCoroutinesApi::class)
class ToolChatFlowTest {
    private val main = Executors.newSingleThreadExecutor()
    private val fake = FakeMcpServer()
    private val servers = McpServers(object : McpVault {
        var text: String? = null
        override fun read() = text
        override fun write(text: String) { this.text = text }
        override fun clear() { text = null }
    }, McpOAuth("test:/back"), McpLimits(2_000, 5_000, 20_000), CoroutineScope(Dispatchers.Default))
    @Volatile private var saved = emptyList<Conversation>()
    private val requests = java.util.concurrent.CopyOnWriteArrayList<ChatDispatchRequest>()
    /** What the model does with a request. */
    @Volatile private var reply: (ChatDispatchRequest) -> ChatDispatchResult = { if (it.toolRounds.isEmpty()) wants() else said("Done") }
    private lateinit var vm: ChatViewModel

    private fun said(text: String) = ChatDispatchResult.Success(text, "gpt-5-mini", usage = TokenUsage(1_000, 100))
    private fun wants() = said("Looking.").copy(turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord("id", "echo", "{\"a\":1}"))))

    @Before fun start() {
        Dispatchers.setMain(main.asCoroutineDispatcher())
        runBlocking { servers.add(fake.url, "Notes", "") }
        val config = RelayConfig(baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini")
        vm = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = saved
                override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
            },
            object : RelayConfigStore {
                override fun loadConfig() = config
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore().apply { setToken(config, "key") },
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult { requests += request; return reply(request) }
            },
            toolServers = servers
        )
        until("start") { !vm.uiState.value.isLoading }
    }
    @After fun stop() {
        vm.viewModelScope.cancel()
        Dispatchers.resetMain()
        main.shutdownNow()
        fake.close()
    }

    private fun until(what: String, ready: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (!ready()) { check(System.nanoTime() < end) { "Waited too long for $what: ${vm.uiState.value}" }; Thread.sleep(5) }
    }
    private fun act(work: () -> Unit) { main.submit(work).get(60, TimeUnit.SECONDS) }
    private fun send(text: String) = act { vm.updateDraft(text); vm.sendMessage() }
    private val last get() = vm.uiState.value.activeConversation!!.messages.last()
    private fun idle() = until("the reply") { !vm.uiState.value.isSending }
    private fun choose(choice: ToolChoice) = runBlocking { servers.setChoice(servers.state.value.servers.single().id, "echo", choice) }
    private fun answer(permit: ToolPermit) {
        until("the question") { vm.uiState.value.toolAsk != null }
        act { vm.answerToolAsk(vm.uiState.value.toolAsk!!, permit) }
    }

    @Test fun nothingRunsUntilThePersonSaysYes() {
        send("Look it up")
        until("the question") { vm.uiState.value.toolAsk != null }
        assertTrue(fake.calls().isEmpty())
        assertTrue(vm.uiState.value.isSending)
        answer(ToolPermit.ONCE)
        idle()
        assertNull(vm.uiState.value.toolAsk)
        assertEquals("Looking.\n\nDone", last.content)
        assertEquals(MessageStatus.COMPLETED, last.status)
        assertEquals(1, fake.calls().size)
        // Both requests are counted, and priced: Pagoda's own tools cost nothing extra at the service.
        assertEquals(2, last.spend.size)
        assertTrue(last.spend.all { it.estimatedNanoUsd != null })
        // The next question doesn't carry the tool request along.
        reply = { said("Sure") }
        send("Thanks")
        idle()
        assertTrue(requests.last().toolRounds.isEmpty())
        assertTrue(requests.last().messages.flatMap { it.turnMetadata?.toolCalls.orEmpty() }.all { it.answered })
    }

    @Test fun aStoppedToolIsAskedAboutNextTimeEvenWhenAlwaysAllowed() {
        choose(ToolChoice.ALLOW)
        val held = CountDownLatch(1)
        fake.answer = { _, seen -> if (seen.method == "tools/call") held.await(10, TimeUnit.SECONDS); false }
        send("Do it")
        until("the tool") { fake.calls().size == 1 }
        // Written down before the tool was started.
        assertTrue(saved.single().messages.last().turnMetadata!!.toolCalls.single().executed)
        act { vm.cancelActiveSend() }
        idle()
        held.countDown()
        fake.answer = { _, _ -> false }
        val stopped = last
        assertEquals(MessageStatus.CANCELLED, stopped.status)

        act { vm.retryMessage(stopped.id) }
        until("the question") { vm.uiState.value.toolAsk != null }
        assertTrue(vm.uiState.value.toolAsk!!.mayRepeat)
        assertEquals(1, fake.calls().size)
        // Stopping takes the question away. The attempt that did run the tool is still there, so the next one asks too.
        act { vm.cancelActiveSend() }
        idle()
        until("no question") { vm.uiState.value.toolAsk == null }
        assertTrue(MessageVersions.everyMessage(listOf(last)).any { it.turnMetadata?.toolCalls.orEmpty().any { call -> call.executed } })
        act { vm.retryMessage(last.id) }
        until("the question") { vm.uiState.value.toolAsk != null }
        assertTrue(vm.uiState.value.toolAsk!!.mayRepeat)
        answer(ToolPermit.NO)
        idle()
        assertEquals(1, fake.calls().size)
        assertEquals("Looking.\n\nDone", last.content)
    }

    @Test fun aFailedRetryKeepsWhatTheFirstStepsCost() {
        reply = {
            if (it.toolRounds.isEmpty()) wants()
            else ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.SERVER_5XX, userMessage = "Broken"))
        }
        send("Look it up")
        answer(ToolPermit.NO)
        idle()
        assertEquals(MessageStatus.FAILED, last.status)
        assertEquals("Looking.", last.content)
        reply = { said("Done") }
        act { vm.retryMessage(last.id) }
        idle()
        assertEquals("Done", last.content)
        assertEquals(2, MessageVersions.everyMessage(listOf(last)).sumOf { it.spend.size })
    }

    @Test fun theChatsCapStopsTheNextStepUnlessThePersonAgreed() {
        choose(ToolChoice.ALLOW)
        reply = { said("Hi") }
        send("Hello")
        idle()
        act { vm.setSpendCap(vm.uiState.value.activeConversationId!!, 20_000_000) }
        until("the cap") { vm.uiState.value.activeConversation!!.costCapNanoUsd != null }
        // The first step alone costs more than the cap leaves.
        reply = { if (it.toolRounds.isEmpty()) wants().copy(usage = TokenUsage(100_000, 100)) else said("Done") }
        send("Look it up")
        idle()
        assertEquals(MessageStatus.FAILED, last.status)
        assertEquals("This chat reached its spending cap, so Pagoda stopped before the next step.", last.error!!.userMessage)
        assertTrue(fake.calls().isEmpty())

        act { vm.retryMessage(last.id) }
        assertTrue(vm.uiState.value.photoJobPrompt!!.review.reachesCap)
        act { vm.confirmPhotoJob() }
        idle()
        assertEquals("Looking.\n\nDone", last.content)
        assertEquals(1, fake.calls().size)
    }

    @Test fun comparisonsOfferNoTools() {
        reply = { said("Hi") }
        send("Hello")
        idle()
        assertEquals(listOf("echo", "render_visualization"), requests.last().tools.map { it.name })
        act { vm.compareWith("gpt-4o-mini") }
        idle()
        assertTrue(requests.last().tools.isEmpty())
    }
}
