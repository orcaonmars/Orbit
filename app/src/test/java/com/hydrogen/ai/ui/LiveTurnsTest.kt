package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.voice.LiveTurn
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Live turns in a real chat. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveTurnsTest {
    private val main = Executors.newSingleThreadExecutor()
    private var config = RelayConfig(baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini")
    private val keys = InMemoryRelayCredentialStore()
    @Volatile private var saved = emptyList<Conversation>()
    private lateinit var vm: ChatViewModel

    @Before fun start() {
        Dispatchers.setMain(main.asCoroutineDispatcher())
        keys.setToken(config, "key")
        open()
    }
    private fun open() {
        vm = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = saved
                override suspend fun saveConversations(conversations: List<Conversation>) { saved = conversations }
            },
            object : RelayConfigStore {
                override fun loadConfig() = config
                override fun saveConfig(config: RelayConfig) = Unit
            },
            keys,
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = error("Nothing is sent as text")
            }
        )
        until("start") { !vm.uiState.value.isLoading }
    }
    @After fun stop() {
        // Cancelled work still passes through the main thread once, so that has to be over before it goes away.
        runBlocking { withTimeout(60_000) { vm.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        Dispatchers.resetMain()
        main.shutdownNow()
    }
    private fun until(what: String, ready: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (!ready()) { check(System.nanoTime() < end) { "Waited too long for $what" }; Thread.sleep(5) }
    }
    private fun <T> act(work: () -> T): T = main.submit(work).get(60, TimeUnit.SECONDS)
    private val messages get() = vm.uiState.value.activeConversation!!.messages
    private val receipt = SpendReceipt("OpenAI", input = 100, output = 50, estimatedNanoUsd = 2_000_000)

    @Test fun spokenTurnsBecomeOrdinaryMessages() {
        val talk = act { vm.startLiveTalk() }!!
        assertEquals("key", talk.key)
        assertTrue(act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.USER, "How do tides work?")) })
        assertTrue(act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.ASSISTANT, "The moon pulls the sea.", receipt)) })
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), messages.map { it.role })
        assertEquals(messages[0].correlationId, messages[1].correlationId)
        assertEquals("gpt-realtime-2.1-mini", messages[1].modelId)
        assertEquals(2_000_000L, PhotoJobCost.spentNanoUsd(messages))
        assertEquals(0, PhotoJobCost.unpricedRequests(messages))
        assertTrue("Tides" in vm.uiState.value.activeConversation!!.title || "tides" in vm.uiState.value.activeConversation!!.title)
        until("the save") { saved.any { it.id == talk.chatId && it.messages.size == 2 } }

        // The next conversation hears about this one.
        assertEquals(listOf("How do tides work?", "The moon pulls the sea."), act { vm.startLiveTalk() }!!.history.map { it.content })
        assertEquals("gpt-5-mini", vm.uiState.value.relayConfig.modelId)
    }

    @Test fun aCostWithoutWordsIsNeverLost() {
        val talk = act { vm.startLiveTalk() }!!
        act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.ASSISTANT, "", receipt)) }
        assertEquals(MessageStatus.CANCELLED, messages.single().status)
        act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.ASSISTANT, "", receipt)) }
        assertEquals(4_000_000L, PhotoJobCost.spentNanoUsd(listOf(messages.single())))
    }

    @Test fun startsOnlyWithAKeyAndRoomUnderTheCap() {
        val talk = act { vm.startLiveTalk() }!!
        act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.ASSISTANT, "Hi", receipt)); vm.setSpendCap(talk.chatId, 2_000_000) }
        assertNull(act { vm.startLiveTalk() })
        assertTrue(vm.uiState.value.notice!!.startsWith("This chat has reached its spending cap."))
        act { vm.setSpendCap(talk.chatId, 10_000_000); vm.updateDraft("typed") }
        assertNull("A message that waits to be sent stays as it is", act { vm.startLiveTalk() })
        act { vm.updateDraft("") }
        assertNotNull(act { vm.startLiveTalk() })
        keys.setToken(config, null)
        assertNull(act { vm.startLiveTalk() })
        assertEquals("Add your API key for this provider first. Nothing was sent.", vm.uiState.value.notice)
    }

    @Test fun aDeletedChatTakesNoMoreTurns() {
        val talk = act { vm.startLiveTalk() }!!
        act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.USER, "Hi")); vm.deleteConversation(talk.chatId) }
        until("the delete") { vm.uiState.value.conversations.none { it.id == talk.chatId } }
        assertFalse(act { vm.addLiveTurn(talk.chatId, LiveModel.MINI, LiveTurn(MessageRole.ASSISTANT, "Hello", receipt)) })
    }
}
