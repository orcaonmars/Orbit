package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.resolveLocalAttachmentFile
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.PictureHistory
import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.PictureResult
import com.hydrogen.ai.network.StreamDelta
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Pictures in a real chat, with stand-ins for both kinds of model. */
@OptIn(ExperimentalCoroutinesApi::class)
class PictureFlowTest {
    @get:Rule val folder = TemporaryFolder()
    private val main = Executors.newSingleThreadExecutor()
    private val config = RelayConfig(baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini")
    private val keys = InMemoryRelayCredentialStore()
    private val asked = CopyOnWriteArrayList<Pair<String, PictureJob>>()
    private val chats = CopyOnWriteArrayList<ChatDispatchRequest>()
    private val made = PictureResult.Made(byteArrayOf(1, 2, 3), "image/png", SpendReceipt("OpenAI", input = 5, output = 824, estimatedNanoUsd = 24_745_000))
    @Volatile private var answer: suspend () -> PictureResult = { made }
    @Volatile private var saved = emptyList<Conversation>()
    private lateinit var vm: ChatViewModel

    @Before fun start() {
        Dispatchers.setMain(main.asCoroutineDispatcher())
        keys.setToken(config, "key")
        val store = LocalAttachmentStorage(folder.root)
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
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    chats += request
                    return ChatDispatchResult.Success("Fine", "gpt-5-mini")
                }
            },
            onDeleteLocalAttachment = { store.deleteIfOwned(it) },
            pictureMaker = { prompt, job, _, _ -> asked += prompt to job; answer() },
            pictureStore = store
        )
        until("start") { !vm.uiState.value.isLoading }
    }
    @After fun stop() {
        try {
            // The terminal reply is visible before its history and diagnostics have finished.
            runBlocking { withTimeout(60_000) { vm.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        } finally {
            Dispatchers.resetMain()
            main.shutdownNow()
        }
    }

    private fun until(what: String, ready: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (!ready()) { check(System.nanoTime() < end) { "Waited too long for $what: ${vm.uiState.value}" }; Thread.sleep(5) }
    }
    private fun <T> act(work: () -> T): T = main.submit(work).get(60, TimeUnit.SECONDS)
    private val messages get() = vm.uiState.value.activeConversation!!.messages
    private val last get() = messages.last()
    private fun idle() = until("the reply") { !vm.uiState.value.isSending }
    private fun open(draft: String) = act { vm.updateDraft(draft); vm.openPictures() }
    private fun quote(prompt: String? = null) = act { vm.uiState.value.pictureSheet!!.let { vm.quotePicture(prompt ?: it.prompt, it.job)!! } }
    private fun make(draft: String) { open(draft); val seen = quote(); act { vm.makePicture(seen) } }

    @Test fun thePriceComesFirstAndThePictureIsKeptOnThePhone() {
        open("A red kite")
        val offer = quote()
        assertEquals("A red kite", offer.prompt)
        assertEquals(3 * 5_000L + 824 * 30_000L, offer.nanoUsd)
        assertTrue("Nothing goes out before the price is accepted", asked.isEmpty() && messages.isEmpty())

        act { vm.makePicture(offer) }
        idle()
        assertEquals(listOf("A red kite" to offer.job), asked)
        assertEquals("", vm.uiState.value.draftText)
        assertEquals(MessageStatus.COMPLETED, last.status)
        assertEquals("gpt-image-2.6-flare", last.modelId)
        assertEquals(made.receipt, last.spend.single())
        assertEquals(listOf<Byte>(1, 2, 3), resolveLocalAttachmentFile(last.attachments.single().localUri)!!.readBytes().toList())
        until("the save") { saved.any { chat -> chat.messages.any { it.picture == offer.job && it.attachments.size == 1 } } }
    }

    @Test fun aQuoteThatIsNoLongerTrueSendsNothing() {
        open("A red kite")
        val offer = quote()
        act { vm.makePicture(offer.copy(nanoUsd = offer.nanoUsd - 1)) }
        assertTrue(asked.isEmpty())
        assertNotNull(vm.uiState.value.pictureSheet)
        act { vm.closePictures(); vm.makePicture(offer) }
        assertTrue("A closed sheet can't be paid for", asked.isEmpty())

        keys.setToken(config, null)
        make("A red kite")
        assertTrue(asked.isEmpty())
        assertEquals("Add your API key for this provider first. Nothing was sent.", vm.uiState.value.notice)
    }

    @Test fun theCapCountsWhatThePictureWouldCost() {
        make("One")
        idle()
        act { vm.setSpendCap(vm.uiState.value.activeConversationId!!, 40_000_000) }
        until("the cap") { vm.uiState.value.activeConversation!!.costCapNanoUsd == 40_000_000L }
        open("Two")
        val offer = quote()
        assertEquals(24_745_000L, offer.spentNanoUsd)
        assertTrue(offer.reachesCap)
    }

    @Test fun chatModelsGetANoteInsteadOfThePicture() {
        make("A red kite")
        idle()
        act { vm.updateDraft("Thanks"); vm.sendMessage() }
        idle()
        val sent = chats.single()
        assertTrue(sent.attachments.isEmpty() && sent.messages.all { it.attachments.isEmpty() })
        assertEquals(1, sent.messages.count { it.content == PictureHistory.NOTE })
        assertEquals("", messages[1].content)
    }

    @Test fun tryAgainAsksForThePriceAndKeepsTheFirstPicture() {
        make("A red kite")
        idle()
        val first = last
        act { vm.retryMessage(first.id) }
        assertEquals("A red kite", vm.uiState.value.pictureSheet!!.prompt)
        assertEquals(1, asked.size)
        val again = quote()
        act { vm.makePicture(again) }
        idle()
        assertEquals(2, messages.size)
        assertEquals(2, MessageVersions.count(last))
        assertNotEquals(first.attachments, last.attachments)
        assertNotNull(resolveLocalAttachmentFile(first.attachments.single().localUri))

        // Other words are another request.
        act { vm.retryMessage(last.id) }
        val other = quote("A blue kite")
        act { vm.makePicture(other) }
        idle()
        assertEquals(4, messages.size)
        assertEquals("A blue kite", messages[2].content)
    }

    @Test fun stoppingSaysTheRequestMayStillBeCharged() {
        answer = { awaitCancellation() }
        make("A red kite")
        until("the request") { asked.size == 1 }
        act { vm.cancelActiveSend() }
        until("the stop") { last.status == MessageStatus.CANCELLED && last.spend.isNotEmpty() }
        assertTrue(last.spend.single().unfinished)
        idle()
    }

    @Test fun failuresKeepTheirReasonAndWhatTheyMayHaveCost() {
        answer = { PictureResult.Failure(ProviderError(ProviderErrorCategory.CONTENT_FILTERED, userMessage = "No, key", sourceLayer = "upstream")) }
        make("A red kite")
        idle()
        assertEquals(MessageStatus.FAILED, last.status)
        assertTrue(last.spend.isEmpty())

        // The picture came and was paid for, but the phone has no room for it.
        answer = { PictureResult.Made(ByteArray(0), "image/png", made.receipt) }
        make("A blue kite")
        idle()
        assertEquals(MessageStatus.FAILED, last.status)
        assertEquals(made.receipt, last.spend.single())
        assertTrue(last.error!!.userMessage.startsWith("The picture was made, but"))
        assertNull(vm.uiState.value.pictureSheet)
    }
}
