package com.hydrogen.ai.network

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ui.ChatViewModel
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** Actual HTTP -> reader -> ViewModel -> file -> fresh ViewModel, with synthetic data only. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrbitStreamWireRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    private class ConfigStore(private var config: RelayConfig) : RelayConfigStore {
        override fun loadConfig() = config
        override fun saveConfig(config: RelayConfig) { this.config = config }
    }
    private suspend fun TestScope.until(detail: String, condition: suspend () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (System.nanoTime() < deadline) {
            runCurrent()
            if (condition()) return
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        fail(detail)
    }
    private suspend fun TestScope.assertDurablySaved(store: FileConversationStore, expected: ChatMessage) {
        // The UI and wire can settle before the terminal history write has entered the file mutex.
        until("Terminal reply ${expected.status} was not written to history") {
            store.loadConversations().singleOrNull()?.messages?.lastOrNull() == expected
        }
        assertEquals(expected, store.loadConversations().single().messages.last())
    }
    private enum class Ending { TIMEOUT, EOF, ERROR_401, ERROR_429, CANCEL }
    private data class Recorded(val body: String, val key: String?)
    private suspend fun TestScope.exercise(ending: Ending) {
        val root = Files.createTempDirectory("orbit-stream-wire").toFile()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pool = Executors.newCachedThreadPool()
        val records = CopyOnWriteArrayList<Recorded>()
        val release = CountDownLatch(1)
        val serverSettled = CountDownLatch(1)
        val viewModelJobs = mutableListOf<Job>()
        fun own(viewModel: ChatViewModel) = viewModel.also { viewModelJobs += it.viewModelScope.coroutineContext.job }
        server.executor = pool
        server.createContext("/v1/chat/completions") { exchange ->
            try {
                records += Recorded(exchange.requestBody.bufferedReader().use { it.readText() }, exchange.requestHeaders.getFirst("Idempotency-Key"))
                exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
                exchange.responseHeaders.add("Connection", "close")
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.use { output ->
                    fun event(s: String) { output.write(s.toByteArray()); output.flush() }
                    if (records.size > 1) {
                        event("data: {\"choices\":[{\"delta\":{\"content\":\"Full reply\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
                    } else {
                        event("data: {\"choices\":[{\"delta\":{\"content\":\"Partial reply\"}}]}\n\n")
                        when (ending) {
                            Ending.TIMEOUT, Ending.CANCEL -> {
                                release.await(10, TimeUnit.SECONDS)
                                if (ending == Ending.CANCEL) event("data: {\"choices\":[{\"delta\":{\"content\":\" STALE\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
                            }
                            Ending.ERROR_401 -> event("data: {\"error\":{\"code\":401,\"message\":\"Invalid API key\"}}\n\n")
                            Ending.ERROR_429 -> event("data: {\"error\":{\"code\":429,\"message\":\"rate limit exceeded\"}}\n\n")
                            Ending.EOF -> Unit
                        }
                    }
                }
            } catch (_: java.io.IOException) {
                // The client closes the socket when Stop/read timeout occurs.
            } finally { exchange.close(); serverSettled.countDown() }
        }
        server.start()
        try {
            val config = RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY,
                "http://127.0.0.1:${server.address.port}", "orbit-stream-fixture", streamingEnabled = true)
            val store = FileConversationStore(root, dispatcher)
            val creds = InMemoryRelayCredentialStore(mapOf(config.route to "synthetic-wire-key"))
            val backend = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 1000, readTimeoutMs = if (ending == Ending.CANCEL) 5000 else 450)
            val vm = own(ChatViewModel(store, ConfigStore(config), creds, backend) { 1000L })
            vm.uiState.first { !it.isLoading }
            vm.updateDraft("Synthetic stream question")
            vm.sendMessage()
            if (ending == Ending.CANCEL) {
                until("No first chunk") { vm.uiState.value.activeConversation!!.messages.last().content == "Partial reply" }
                val stoppingAt = System.nanoTime()
                vm.cancelActiveSend()
                until("Stop did not settle while server remains blocked") { !vm.uiState.value.isSending }
                assertTrue("Stop waited for the server or the 5-second read timeout", System.nanoTime() - stoppingAt < TimeUnit.SECONDS.toNanos(1))
            }
            until("Send did not settle") { !vm.uiState.value.isSending }
            val terminal = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals("Partial reply", terminal.content)
            assertEquals(1, records.size)
            when (ending) {
                Ending.CANCEL -> assertEquals(MessageStatus.CANCELLED, terminal.status)
                Ending.ERROR_401, Ending.ERROR_429 -> {
                    assertEquals(MessageStatus.FAILED, terminal.status)
                    assertEquals(if (ending == Ending.ERROR_429) ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429 else ProviderErrorCategory.UNAUTHORIZED_RELAY_401,
                        terminal.error?.category)
                }
                else -> {
                    assertEquals(MessageStatus.COMPLETED, terminal.status)
                    assertEquals("stream_interrupted", terminal.turnMetadata?.finishReason)
                    assertEquals(true, terminal.turnMetadata?.isTruncated)
                }
            }
            release.countDown()
            withContext(Dispatchers.IO) { assertTrue(serverSettled.await(3, TimeUnit.SECONDS)) }
            runCurrent()
            assertEquals(terminal, vm.uiState.value.activeConversation!!.messages.last())
            assertDurablySaved(store, terminal)
            vm.viewModelScope.coroutineContext.job.cancelAndJoin()
            val reopened = FileConversationStore(root, dispatcher)
            val restarted = own(ChatViewModel(reopened, ConfigStore(config), creds, backend) { 2000L })
            restarted.uiState.first { !it.isLoading }
            assertEquals(terminal, restarted.uiState.value.activeConversation!!.messages.last())
            assertFalse(restarted.uiState.value.isSending)
            restarted.retryMessage(terminal.id)
            until("Retry did not settle") { !restarted.uiState.value.isSending }
            val recovered = restarted.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.COMPLETED, recovered.status)
            assertEquals("Full reply", recovered.content)
            assertEquals(2, records.size)
            assertEquals(terminal.correlationId, records.first().key)
            assertEquals(recovered.correlationId, records.last().key)
            assertEquals(records.first().body, records.last().body)
            if (ending == Ending.TIMEOUT || ending == Ending.EOF) assertNotEquals(terminal.correlationId, recovered.correlationId)
            else assertEquals(terminal.correlationId, recovered.correlationId)
            assertEquals(terminal.content, recovered.otherVersions.single().messages.single().content)
            assertDurablySaved(reopened, recovered)
        } finally {
            release.countDown()
            server.stop(0)
            pool.shutdownNow()
            // Complete the real wire cleanup before tearing down Dispatchers.Main or the disk fixture.
            withContext(NonCancellable) {
                viewModelJobs.forEach { it.cancel() }
                viewModelJobs.joinAll()
            }
            root.deleteRecursively()
        }
    }
    @Test fun actualReadTimeoutPreservesIncompleteReplyAcrossRestartAndRegeneration() = runTest(dispatcher, timeout = 20.seconds) { exercise(Ending.TIMEOUT) }
    @Test fun actualEofPreservesIncompleteReplyAcrossRestartAndRegeneration() = runTest(dispatcher, timeout = 20.seconds) { exercise(Ending.EOF) }
    @Test fun actualMidStream401PreservesPartialAcrossRestartAndManualRetry() = runTest(dispatcher, timeout = 20.seconds) { exercise(Ending.ERROR_401) }
    @Test fun actualMidStream429PreservesPartialAcrossRestartAndManualRetry() = runTest(dispatcher, timeout = 20.seconds) { exercise(Ending.ERROR_429) }
    @Test fun actualStopRejectsLateServerTextAndPersistsCancellation() = runTest(dispatcher, timeout = 20.seconds) { exercise(Ending.CANCEL) }
}
