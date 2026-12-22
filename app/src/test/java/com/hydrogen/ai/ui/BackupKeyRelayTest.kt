package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.cleanBackupTokens
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Backup keys: the same request goes out again with the next key of the same service, and only for key problems. */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupKeyRelayTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeConversationStore : ConversationStore {
        var saved: List<Conversation> = emptyList()
        override suspend fun loadConversations(): List<Conversation> = saved
        override suspend fun saveConversations(conversations: List<Conversation>) {
            saved = conversations
        }
    }

    private class FakeConfigStore(initial: RelayConfig) : RelayConfigStore {
        private var config = initial
        override fun loadConfig(): RelayConfig = config
        override fun saveConfig(config: RelayConfig) {
            this.config = config
        }
    }

    private data class Attempt(val key: String?, val request: ChatDispatchRequest)

    /** Answers per key: a failure category, or null for a streamed success. */
    private class ScriptedBackend(
        private val answers: Map<String, ProviderErrorCategory?>,
        private val streamBeforeFailing: Boolean = false,
        private val whileSending: (String?) -> Unit = {}
    ) : ChatBackend {
        val attempts = mutableListOf<Attempt>()

        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
            RelayHealthResult.Reachable(authenticated = true, detail = "ok")

        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult {
            attempts += Attempt(bearerToken, request)
            whileSending(bearerToken)
            val category = answers[bearerToken]
            if (category == null) {
                onStreamDelta(StreamDelta(textDelta = "Answer from $bearerToken"))
                return ChatDispatchResult.Success(
                    assistantText = "Answer from $bearerToken",
                    modelId = config.modelId,
                    wasStreamed = true
                )
            }
            if (streamBeforeFailing) onStreamDelta(StreamDelta(textDelta = "Half"))
            return ChatDispatchResult.Failure(
                ProviderError(
                    category = category,
                    httpStatus = 429,
                    userMessage = "Google Gemini says this key reached its limit.",
                    sourceLayer = "upstream_google"
                )
            )
        }
    }

    private val google = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")

    private fun storeWith(main: String, vararg backups: String, enabled: Boolean = true) = InMemoryRelayCredentialStore().apply {
        setToken(google, main)
        setBackupTokens(google, backups.toList())
        setBackupKeysEnabled(google, enabled)
    }

    @Test
    fun limitOnMainKeyResendsSameChatWithNextKeyAndPromotesIt() = runTest(testDispatcher) {
        val creds = storeWith("key-a", "key-b", "key-c")
        val backend = ScriptedBackend(
            mapOf("key-a" to ProviderErrorCategory.OUT_OF_CREDITS, "key-b" to null, "key-c" to null)
        )
        val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        advanceUntilIdle()

        assertEquals(listOf("key-a", "key-b"), backend.attempts.map { it.key })
        // The same request, with the same chat context, went out both times.
        assertEquals(backend.attempts[0].request, backend.attempts[1].request)
        val reply = vm.uiState.value.activeConversation?.messages?.lastOrNull()
        assertEquals(MessageStatus.COMPLETED, reply?.status)
        assertEquals("Answer from key-b", reply?.content)
        // The key that worked is now the main key; the one that failed is tried last.
        assertEquals("key-b", creds.getToken(google))
        assertEquals(listOf("key-c", "key-a"), creds.getBackupTokens(google))
        assertEquals(2, vm.uiState.value.backupKeyLabels.size)
        assertTrue(vm.uiState.value.notice.orEmpty().contains("backup key 1"))
    }

    @Test
    fun keysDeletedWhileABackupKeyAnswersStayDeleted() = runTest(testDispatcher) {
        val creds = storeWith("key-a", "key-b", "key-c")
        lateinit var vm: ChatViewModel
        val backend = ScriptedBackend(mapOf("key-a" to ProviderErrorCategory.OUT_OF_CREDITS, "key-b" to null)) { key ->
            if (key == "key-b") vm.deleteActiveProviderCredential()
        }
        vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        advanceUntilIdle()

        assertEquals("Answer from key-b", vm.uiState.value.activeConversation?.messages?.lastOrNull()?.content)
        assertEquals(null, creds.getToken(google))
        assertEquals(emptyList<String>(), creds.getBackupTokens(google))
        assertFalse(vm.uiState.value.hasToken)
        assertEquals(emptyList<String>(), vm.uiState.value.backupKeyLabels)
    }

    @Test
    fun aKeyAddedWhileABackupKeyAnswersIsKept() = runTest(testDispatcher) {
        val creds = storeWith("key-a", "key-b")
        lateinit var vm: ChatViewModel
        val backend = ScriptedBackend(mapOf("key-a" to ProviderErrorCategory.OUT_OF_CREDITS, "key-b" to null)) { key ->
            if (key == "key-b") vm.addBackupKey("key-dddddddd")
        }
        vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        vm.updateDraft("Plan my week")
        vm.sendMessage()
        advanceUntilIdle()

        assertEquals("key-a", creds.getToken(google))
        assertEquals(listOf("key-b", "key-dddddddd"), creds.getBackupTokens(google))
    }

    @Test
    fun rateLimitsNeverSwitchKeys() = runTest(testDispatcher) {
        for (limit in listOf(ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429, ProviderErrorCategory.QUOTA_DAILY_429)) {
            val creds = storeWith("key-a", "key-b", "key-c")
            val backend = ScriptedBackend(mapOf("key-a" to limit, "key-b" to null, "key-c" to null))
            val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
            advanceUntilIdle()
            vm.updateDraft("Quick question")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(listOf("key-a"), backend.attempts.map { it.key })
            assertEquals(MessageStatus.FAILED, vm.uiState.value.activeConversation?.messages?.lastOrNull()?.status)
            assertEquals("key-a", creds.getToken(google))
            assertEquals(listOf("key-b", "key-c"), creds.getBackupTokens(google))
        }
    }

    @Test
    fun backupKeysStayUnusedUntilTurnedOn() = runTest(testDispatcher) {
        val creds = storeWith("key-a", "key-b", enabled = false)
        val backend = ScriptedBackend(mapOf("key-a" to ProviderErrorCategory.OUT_OF_CREDITS, "key-b" to null))
        val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        assertFalse(vm.uiState.value.backupKeysEnabled)
        vm.updateDraft("Hello")
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("key-a"), backend.attempts.map { it.key })

        vm.setBackupKeysEnabled(true)
        assertTrue(vm.uiState.value.backupKeysEnabled)
        vm.updateDraft("Again")
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("key-a", "key-a", "key-b"), backend.attempts.map { it.key })
    }

    @Test
    fun fiveGeminiKeysWalkPastEveryUsedUpKeyToTheOneThatWorks() = runTest(testDispatcher) {
        val creds = storeWith("key-1", "key-2", "key-3", "key-4", "key-5")
        val backend = ScriptedBackend(
            mapOf(
                "key-1" to ProviderErrorCategory.OUT_OF_CREDITS,
                "key-2" to ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401,
                "key-3" to ProviderErrorCategory.BILLING_NOT_VERIFIED,
                "key-4" to null,
                "key-5" to null
            )
        )
        val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        vm.updateDraft("Hi")
        vm.sendMessage()
        advanceUntilIdle()

        assertEquals(listOf("key-1", "key-2", "key-3", "key-4"), backend.attempts.map { it.key })
        assertEquals("Answer from key-4", vm.uiState.value.activeConversation?.messages?.lastOrNull()?.content)
        // Next send starts on the key that worked; the used-up ones wait at the back.
        assertEquals("key-4", creds.getToken(google))
        assertEquals(listOf("key-5", "key-1", "key-2", "key-3"), creds.getBackupTokens(google))
    }

    @Test
    fun everyKeyAtItsLimitFailsOnceEachAndSaysSo() = runTest(testDispatcher) {
        val creds = storeWith("key-a", "key-b")
        val backend = ScriptedBackend(
            mapOf("key-a" to ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401, "key-b" to ProviderErrorCategory.OUT_OF_CREDITS)
        )
        val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        vm.updateDraft("Hello")
        vm.sendMessage()
        advanceUntilIdle()

        assertEquals(listOf("key-a", "key-b"), backend.attempts.map { it.key })
        val reply = vm.uiState.value.activeConversation?.messages?.lastOrNull()
        assertEquals(MessageStatus.FAILED, reply?.status)
        assertTrue(reply?.error?.userMessage.orEmpty().contains("also tried your 1 backup key"))
        assertEquals("key-a", creds.getToken(google))
        assertEquals(listOf("key-b"), creds.getBackupTokens(google))
    }

    @Test
    fun otherFailuresAndHalfStreamedRepliesAreNotResent() = runTest(testDispatcher) {
        val busy = ScriptedBackend(mapOf("key-a" to ProviderErrorCategory.SERVER_5XX, "key-b" to null))
        val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), storeWith("key-a", "key-b"), busy) { 5_000L }
        advanceUntilIdle()
        vm.updateDraft("Hello")
        vm.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("key-a"), busy.attempts.map { it.key })

        val halfway = ScriptedBackend(
            mapOf("key-a" to ProviderErrorCategory.OUT_OF_CREDITS, "key-b" to null),
            streamBeforeFailing = true
        )
        val vm2 = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), storeWith("key-a", "key-b"), halfway) { 5_000L }
        advanceUntilIdle()
        vm2.updateDraft("Hello")
        vm2.sendMessage()
        advanceUntilIdle()
        assertEquals(listOf("key-a"), halfway.attempts.map { it.key })
        assertEquals("Half", vm2.uiState.value.activeConversation?.messages?.lastOrNull()?.content)
    }

    @Test
    fun backupKeysStayWithTheirOwnService() {
        val creds = storeWith("key-a", "key-b")
        val anthropic = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude-opus-5-5")
        assertEquals(emptyList<String>(), creds.getBackupTokens(anthropic))
        assertEquals(listOf("key-b"), creds.getBackupTokens(google))
    }

    @Test
    fun cleaningDropsBlanksRepeatsSpacesAndTheMainKey() {
        assertEquals(
            listOf("b", "c"),
            cleanBackupTokens(listOf(" b ", "", "main", "b", "has space", "c"), mainKey = "main")
        )
    }

    @Test
    fun pastingSeveralKeysSavesTheFirstAsMainAndTheRestAsBackups() = runTest(testDispatcher) {
        val creds = InMemoryRelayCredentialStore()
        val backend = ScriptedBackend(emptyMap())
        val vm = ChatViewModel(FakeConversationStore(), FakeConfigStore(google), creds, backend) { 5_000L }
        advanceUntilIdle()
        vm.saveRelaySettings(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            baseUrl = "https://api.example.com/v1/chat/completions",
            modelId = "some-model",
            token = "\"key-aaaaaaaa\"\nBearer key-bbbbbbbb\nkey-cccccccc",
            maxContextTokens = 32_000,
            maxImages = 4,
            streamingEnabled = true,
            rememberTokenInKeystore = false,
            webSearchEnabled = false
        )
        val saved = vm.uiState.value.relayConfig
        assertEquals("https://api.example.com", saved.baseUrl)
        assertEquals("key-aaaaaaaa", creds.getToken(saved))
        assertEquals(listOf("key-bbbbbbbb", "key-cccccccc"), creds.getBackupTokens(saved))
        assertEquals(2, vm.uiState.value.backupKeyLabels.size)

        vm.addBackupKey("key-dddddddd\r\nkey-bbbbbbbb, key-eeeeeeee")
        assertEquals(
            listOf("key-bbbbbbbb", "key-cccccccc", "key-dddddddd", "key-eeeeeeee"),
            creds.getBackupTokens(saved)
        )
        // Backup keys stay with the service they were added for.
        assertEquals(emptyList<String>(), creds.getBackupTokens(google))
    }

    @Test
    fun theAppsCombinedStoreKeepsTheSwitch() {
        val persistent = InMemoryRelayCredentialStore()
        val store = com.hydrogen.ai.data.CompositeRelayCredentialStore(InMemoryRelayCredentialStore(), persistent, persistEnabled = true)
        assertFalse(store.backupKeysEnabled(google))
        store.setBackupKeysEnabled(google, true)
        assertTrue(store.backupKeysEnabled(google))
        assertTrue(persistent.backupKeysEnabled(google))
        val fresh = com.hydrogen.ai.data.CompositeRelayCredentialStore(InMemoryRelayCredentialStore(), persistent, persistEnabled = true)
        assertTrue(fresh.backupKeysEnabled(google))
        fresh.setBackupKeysEnabled(google, false)
        assertFalse(fresh.backupKeysEnabled(google))
        assertFalse(persistent.backupKeysEnabled(google))
    }
}
