package com.hydrogen.ai.network

import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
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
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** Actual loopback HTTP tests; no real provider, account or user data. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrbitContextWireIntegrationTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }

    private class ConfigStore(private var config: RelayConfig) : RelayConfigStore {
        override fun loadConfig() = config
        override fun saveConfig(config: RelayConfig) { this.config = config }
    }

    private suspend fun TestScope.awaitIdle(vm: ChatViewModel) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (System.nanoTime() < deadline) {
            runCurrent()
            if (!vm.uiState.value.isSending && !vm.uiState.value.isCheckingHealth) return
            withContext(Dispatchers.IO) { Thread.sleep(15) }
        }
        fail("The chat never settled")
    }

    private data class Recorded(val body: String, val requestId: String?)
    private enum class Mode { SERVER_ERROR, TIMEOUT, SUCCESS }

    private suspend fun TestScope.exerciseFailureAndRetry(mode: Mode, expectedError: ProviderErrorCategory) {
        val root = Files.createTempDirectory("orbit-wire-context").toFile()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pool = Executors.newCachedThreadPool()
        val records = CopyOnWriteArrayList<Recorded>()
        val current = AtomicReference(mode)
        val release = CountDownLatch(1)
        server.executor = pool
        server.createContext("/v1/chat/completions") { ex ->
            try {
                records += Recorded(ex.requestBody.bufferedReader().use { it.readText() }, ex.requestHeaders.getFirst("Idempotency-Key"))
                ex.responseHeaders.add("Connection", "close")
                when (current.get()) {
                    Mode.SERVER_ERROR -> {
                        val body = """{"error":{"code":503,"status":"UNAVAILABLE","message":"Synthetic QA 503"}}""".toByteArray()
                        ex.responseHeaders.add("Content-Type", "application/json")
                        ex.sendResponseHeaders(503, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    Mode.TIMEOUT -> {
                        // Hold response headers until the client reaches the actual read timeout.
                        release.await(8, TimeUnit.SECONDS)
                    }
                    Mode.SUCCESS -> {
                        val body = """{"id":"wire-qa","object":"chat.completion","model":"orbit-wire-fixture","choices":[{"index":0,"message":{"role":"assistant","content":"Synthetic recovered reply"},"finish_reason":"stop"}]}""".toByteArray()
                        ex.responseHeaders.add("Content-Type", "application/json")
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                }
            } finally { ex.close() }
        }
        server.start()
        try {
            val config = RelayConfig(
                ProviderRoute.GEMINI_HYDROGEN_RELAY, "http://127.0.0.1:" + server.address.port,
                "orbit-wire-fixture", streamingEnabled = false, maxContextTokensBudget = 4000
            )
            val store = FileConversationStore(root, dispatcher)
            val oldQuestion = ChatMessage("old-q", "old", MessageRole.USER, "OLD_QUESTION_MARKER " + "x".repeat(20000), 1L)
            val oldAnswer = ChatMessage("old-a", "old", MessageRole.ASSISTANT, "OLD_ANSWER_MARKER " + "y".repeat(20000), 2L)
            val recentQuestion = ChatMessage("recent-q", "recent", MessageRole.USER, "RECENT_QUESTION_MARKER", 3L)
            val recentAnswer = ChatMessage("recent-a", "recent", MessageRole.ASSISTANT, "RECENT_ANSWER_MARKER", 4L)
            store.saveConversations(listOf(Conversation(
                id = "long-wire", title = "Synthetic long history", createdAtEpochMs = 1L,
                updatedAtEpochMs = 4L, route = config.route, modelId = config.modelId,
                preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(config),
                messages = listOf(oldQuestion, oldAnswer, recentQuestion, recentAnswer),
                systemPrompt = "WIRE_SYSTEM_MARKER"
            )))
            val creds = InMemoryRelayCredentialStore(mapOf(config.route to "orbit-synthetic-wire-fixture"))
            val vm = ChatViewModel(
                store, ConfigStore(config), creds,
                HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 1500, readTimeoutMs = 650)
            ) { 1000L }
            advanceUntilIdle()
            vm.updateDraft("LATEST_QUESTION_MARKER")
            val sendStarted = System.nanoTime()
            vm.sendMessage()
            awaitIdle(vm)

            val failed = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.FAILED, failed.status)
            assertEquals(expectedError, failed.error?.category)
            if (mode == Mode.TIMEOUT) {
                assertEquals(NetworkErrorClassifier.TIMEOUT, failed.error?.sourceLayer)
                assertTrue(failed.error?.technicalDetail.orEmpty(),
                    failed.error?.technicalDetail.orEmpty().contains("timed out", ignoreCase = true))
                assertTrue("Expected the actual 650ms socket read timeout",
                    System.nanoTime() - sendStarted >= TimeUnit.MILLISECONDS.toNanos(650))
            }
            assertTrue("At least one actual HTTP request is required", records.isNotEmpty())
            val before = records.toList()
            fun assertTrimmed(record: Recorded) {
                val messages = Json.parseToJsonElement(record.body).jsonObject.getValue("messages").jsonArray.map { it.jsonObject }
                val roles = messages.map { it.getValue("role").jsonPrimitive.content }
                val contents = messages.map { it.getValue("content").jsonPrimitive.content }
                assertEquals(listOf("system", "user", "assistant", "user"), roles)
                assertEquals(1, contents.count { it == "LATEST_QUESTION_MARKER" })
                assertEquals("system", roles.first())
                assertTrue(contents.any { "WIRE_SYSTEM_MARKER" in it })
                assertFalse(contents.any { "OLD_QUESTION_MARKER" in it || "OLD_ANSWER_MARKER" in it })
                assertTrue(contents.contains("RECENT_QUESTION_MARKER"))
                assertTrue(contents.contains("RECENT_ANSWER_MARKER"))
                assertEquals("LATEST_QUESTION_MARKER", contents.last())
                assertEquals("user", roles.last())
                assertTrue("wire payload unexpectedly large", record.body.length < 16000)
            }
            before.forEach(::assertTrimmed)
            current.set(Mode.SUCCESS)
            release.countDown()
            vm.retryMessage(failed.id)
            awaitIdle(vm)
            val success = vm.uiState.value.activeConversation!!.messages.last()
            assertEquals(MessageStatus.COMPLETED, success.status)
            assertEquals("Synthetic recovered reply", success.content)
            assertEquals(before.size + 1, records.size)
            assertTrimmed(records.last())
            val firstKey = before.first().requestId
            assertFalse("retry requires idempotency key", firstKey.isNullOrBlank())
            assertTrue(before.all { it.requestId == firstKey })
            assertEquals(firstKey, records.last().requestId)
            assertEquals(before.first().body, records.last().body)
            assertEquals(6, vm.uiState.value.activeConversation!!.messages.size)
            val saved = store.loadConversations().single().messages
            assertTrue(saved.any { it.id == oldQuestion.id })
            assertTrue(saved.any { it.id == oldAnswer.id })
            assertEquals(1, saved.count { it.content == "LATEST_QUESTION_MARKER" })
            assertEquals(1, saved.count { it.content == "Synthetic recovered reply" && it.status == MessageStatus.COMPLETED })

            val countBeforeOversize = records.size
            vm.updateDraft("z".repeat(20000))
            vm.sendMessage()
            awaitIdle(vm)
            assertEquals(countBeforeOversize, records.size)
            assertEquals(ProviderErrorCategory.PREFLIGHT_BLOCKED,
                vm.uiState.value.activeConversation!!.messages.last().error?.category)
        } finally {
            release.countDown()
            server.stop(0)
            pool.shutdownNow()
            root.deleteRecursively()
        }
    }

    @Test fun longHistoryTrimsOnActualWireAndRemainsLocalAfter503Retry() = runTest(dispatcher, timeout = 30.seconds) {
        exerciseFailureAndRetry(Mode.SERVER_ERROR, ProviderErrorCategory.SERVER_5XX)
    }
    @Test fun actualReadTimeoutKeepsTrimmedHistoryAndRecoversOnManualRetry() = runTest(dispatcher, timeout = 30.seconds) {
        exerciseFailureAndRetry(Mode.TIMEOUT, ProviderErrorCategory.NETWORK_TIMEOUT)
    }
}
