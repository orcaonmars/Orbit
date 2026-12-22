package com.hydrogen.ai.ui

import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelErrorPrivacyTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val primary = "RC_CHAT_PRIMARY_FAKE_6rT4mN2q"
    private val backup = "RC_CHAT_BACKUP_FAKE_8vW5xY3z"
    private val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }

    private fun scenario(kind: String) = runTest(dispatcher) {
        val dir = folder.newFolder()
        val store = FileConversationStore(dir, dispatcher)
        val creds = InMemoryRelayCredentialStore().apply {
            setToken(config, primary); setBackupTokens(config, listOf(backup)); setBackupKeysEnabled(config, true)
        }
        val configStore = object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) {}
        }
        val calls = mutableListOf<String?>()
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                RelayHealthResult.Reachable(true, "synthetic")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig,
                bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                calls += bearerToken
                if (kind == "success") return ChatDispatchResult.Success("Keep exact reply $primary", config.modelId)
                if (kind == "cancel") throw CancellationException("Synthetic cancellation $primary")
                if (kind == "exception") throw IllegalStateException("RC_CHAT_ERROR_MARKER; echo=$primary; other=$backup")
                if (kind == "changed") {
                    creds.setToken(config, "RC_CHAT_REPLACEMENT_FAKE_2pQ7tZ9v")
                    creds.setBackupTokens(config, emptyList())
                }
                if (kind != "backup") onStreamDelta(StreamDelta(textDelta = "Keep partial response"))
                return ChatDispatchResult.Failure(ProviderError(
                    category = if (kind == "backup") ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401 else ProviderErrorCategory.SERVER_5XX,
                    httpStatus = if (kind == "backup") 401 else 503,
                    userMessage = "Synthetic failure echo=$primary",
                    technicalDetail = "RC_CHAT_ERROR_MARKER; primary=$primary; backup=$backup",
                    retryAfterSeconds = 7,
                    sourceLayer = "server:$backup"
                ))
            }
        }
        val vm = ChatViewModel(store, configStore, creds, backend) { 1_000L }
        advanceUntilIdle()
        val prompt = if (kind == "success") "Keep exact note $backup" else "Ordinary synthetic prompt"
        vm.updateDraft(prompt); vm.sendMessage(); advanceUntilIdle()
        val messages = vm.uiState.value.activeConversation!!.messages
        assertEquals(2, messages.size)
        assertEquals(prompt, messages.first().content)
        assertFalse(vm.uiState.value.isSending)
        val assistant = messages.last()
        val reloaded = store.loadConversations().single().messages.last()
        assertEquals(assistant, reloaded)
        if (kind == "success") {
            assertEquals(MessageStatus.COMPLETED, assistant.status)
            assertEquals("Keep exact reply $primary", assistant.content)
            assertNull(assistant.error)
        } else if (kind == "cancel") {
            assertEquals(MessageStatus.CANCELLED, assistant.status)
            assertNull(assistant.error)
        } else {
            assertEquals(MessageStatus.FAILED, assistant.status)
            val error = assistant.error!!
            for (key in listOf(primary, backup)) {
                assertFalse("UI error retains $kind credential echo", error.toString().contains(key))
                assertFalse("Saved error retains $kind credential echo", File(dir, "conversations.json").readText().contains(key))
            }
            assertTrue(error.technicalDetail.contains("RC_CHAT_ERROR_MARKER"))
            assertTrue(error.technicalDetail.contains("[hidden]"))
            if (kind == "exception") {
                assertEquals(CLIENT_FAILURE_MESSAGE, error.userMessage)
                assertTrue(error.technicalDetail.startsWith("IllegalStateException:"))
            } else {
                assertEquals(if (kind == "backup") 401 else 503, error.httpStatus)
                assertEquals(7, error.retryAfterSeconds)
                assertEquals(if (kind == "backup") ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401 else ProviderErrorCategory.SERVER_5XX, error.category)
                assertEquals(if (kind == "backup") "" else "Keep partial response", assistant.content)
            }
        }
        assertEquals(if (kind == "backup") listOf(primary, backup) else listOf(primary), calls)
        if (kind == "backup") assertTrue(assistant.error!!.userMessage.contains("also tried your 1 backup key"))
    }

    @Test fun returnedFailureHidesKnownKeysInUiAndRealFileStore() = scenario("failure")
    @Test fun exceptionFailureHidesKnownKeysAndPreservesClientClassification() = scenario("exception")
    @Test fun inFlightCredentialReplacementStillHidesTheKeysUsedForDispatch() = scenario("changed")
    @Test fun exhaustedBackupFailureKeepsRetrySemanticsWithoutKeyEcho() = scenario("backup")
    @Test fun successfulReplyAndUserTextRemainExact() = scenario("success")
    @Test fun cancellationRemainsCancellationWithoutPersistingExceptionText() = scenario("cancel")
}
