package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.ChatHistoryImport.Stage
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal const val EXPORT_CHAT = """{"conversation_id":"foreign","title":"Old notes","current_node":"a",
    "mapping":{"a":{"parent":null,"message":{"author":{"role":"user"},
    "content":{"content_type":"text","parts":["Private text from the export"]}}}}}"""

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class ChatHistoryImportTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<ChatViewModel>()
    private val history by lazy { FileConversationStore(folder.root, dispatcher) }
    private val local = Conversation("local", "Notebook", 100, 200)
    private var writes = 0
    private var fail = false
    private var gate: CompletableDeferred<Unit>? = null

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() {
        models.forEach { it.viewModelScope.cancel() }
        // A cancelled reader returns from its own thread. Resetting Main while it does fails the test.
        val jobs = models.map { it.viewModelScope.coroutineContext.job }
        val limit = System.nanoTime() + 60_000_000_000
        do {
            dispatcher.scheduler.advanceUntilIdle()
            val busy = jobs.any { !it.isCompleted }
            if (busy) Thread.sleep(1)
        } while (busy && System.nanoTime() < limit)
        assertTrue("Import work was still running", jobs.all { it.isCompleted })
        Dispatchers.resetMain()
    }

    private suspend fun TestScope.open(fresh: Boolean = true): ChatViewModel {
        if (fresh) history.saveConversations(listOf(local))
        val file = FileConversationStore(folder.root, dispatcher)
        return ChatViewModel(
            object : ConversationStore by file {
                override suspend fun saveConversations(conversations: List<Conversation>) {
                    writes++
                    gate?.await()
                    if (fail) throw IOException("private error")
                    file.saveConversations(conversations)
                }
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig()
                override fun saveConfig(config: RelayConfig) = error("No provider change")
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No probe")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult = error("No send")
            }
        ).also { models += it; advanceUntilIdle() }
    }

    private suspend fun ChatHistoryImport.preview(text: String = "[$EXPORT_CHAT]"): Stage {
        val caller = Thread.currentThread()
        choose {}
        selected { check(caller !== Thread.currentThread()); text.byteInputStream() }
        return stage.first { it !is Stage.Reading }!!
    }

    @Test fun onlyTheConfirmedPreviewWritesAndReopeningThenImportingAgainAddsNothing() = runTest(dispatcher) {
        val model = open()
        model.updateDraft("Keep")
        val session = model.historyImport
        val old = session.preview() as Stage.Review
        session.cancel()
        val next = session.preview("[$EXPORT_CHAT,$EXPORT_CHAT,{}]") as Stage.Review
        assertEquals(1, next.count)
        assertTrue(next.details.text(org.robolectric.RuntimeEnvironment.getApplication().resources).contains("1 chat is already here and was left out."))
        assertTrue(next.details.text(org.robolectric.RuntimeEnvironment.getApplication().resources).contains("1 item had no readable messages and was skipped."))
        session.confirm(old)
        advanceUntilIdle()
        assertEquals(0, writes)
        assertEquals(listOf(local), history.loadConversations())
        assertEquals(next, session.stage.value)
        session.confirm(next)
        session.confirm(next)
        advanceUntilIdle()
        assertEquals("Imported \u201cOld notes\u201d.", (session.stage.value as Stage.Notice).text(org.robolectric.RuntimeEnvironment.getApplication().resources))
        assertEquals(local, model.uiState.value.activeConversation)
        assertEquals("Keep", model.uiState.value.draftText)
        assertEquals(1, writes)
        val stored = history.loadConversations()
        assertEquals(model.uiState.value.conversations, stored)
        assertEquals("Private text from the export", stored.last().messages.single().content)
        assertTrue(model.uiState.value.memoryItems.isEmpty())
        model.viewModelScope.cancel()
        val reopened = open(fresh = false)
        assertTrue((reopened.historyImport.preview() as Stage.Notice).text(org.robolectric.RuntimeEnvironment.getApplication().resources).startsWith("No new chats"))
        assertEquals(stored, reopened.uiState.value.conversations)
        assertEquals(1, writes)
    }

    @Test fun cancelledOrLostSelectionsAndBadFilesNeverReachStorage() = runTest(dispatcher) {
        val session = open().historyImport
        session.selected { error("No picker in this process") }
        session.choose {}
        session.selected(null)
        session.selected { error("Duplicate result") }
        assertFalse(session.active)
        session.choose { throw SecurityException("private") }
        assertFalse((session.stage.value as Stage.Notice).text(org.robolectric.RuntimeEnvironment.getApplication().resources).contains("private"))
        for (file in listOf("not json", "[$EXPORT_CHAT", """{"conversations":[]}""", "[]")) {
            assertTrue(session.preview(file) is Stage.Notice)
        }
        session.choose {}
        session.selected { throw SecurityException("private") }
        val error = session.stage.first { it is Stage.Notice } as Stage.Notice
        assertFalse(error.text(org.robolectric.RuntimeEnvironment.getApplication().resources).contains("private"))
        assertEquals(0, writes)
        assertEquals(listOf(local), history.loadConversations())
    }

    @Test fun oldReaderCannotReplaceANewPreviewAndBackupCannotStartMidImport() = runTest(dispatcher) {
        val model = open()
        val session = model.historyImport
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        session.choose {}
        session.selected {
            entered.complete(Unit)
            runBlocking { release.await() }
            "[]".byteInputStream()
        }
        entered.await()
        try {
            assertNotNull(model.backupExport.begin { error("Unexpected export") })
            model.importBackup({ error("Unexpected restore") }, onResult = {}).join()
            session.cancel()
            assertTrue(session.preview() is Stage.Review)
        } finally {
            release.complete(Unit)
        }
        advanceUntilIdle()
        assertTrue(session.stage.value is Stage.Review)
        assertEquals(0, writes)
    }

    @Test fun aHistoryEditInvalidatesTheCountAndStorageFailureDoesNotPublish() = runTest(dispatcher) {
        val model = open()
        val session = model.historyImport
        val old = session.preview() as Stage.Review
        model.renameConversation(local.id, "Changed")
        advanceUntilIdle()
        session.confirm(old)
        assertTrue((session.stage.value as Stage.Notice).text(org.robolectric.RuntimeEnvironment.getApplication().resources).contains("changed"))
        assertEquals(1, writes)
        fail = true
        session.confirm(session.preview() as Stage.Review)
        advanceUntilIdle()
        val message = (session.stage.value as Stage.Notice).text(org.robolectric.RuntimeEnvironment.getApplication().resources)
        assertTrue(message.contains("Couldn’t save") && !message.contains("private"))
        assertEquals("Changed", history.loadConversations().single().title)
        assertEquals(history.loadConversations(), model.uiState.value.conversations)
    }

    @Test fun anEditDuringTheWriteKeepsBothTheImportAndThePrivateDraft() = runTest(dispatcher) {
        val model = open()
        val session = model.historyImport
        model.startTemporaryChat()
        model.updateDraft("Private draft")
        val review = session.preview() as Stage.Review
        gate = CompletableDeferred()
        session.confirm(review)
        runCurrent()
        assertEquals(Stage.Saving, session.stage.value)
        model.renameConversation(local.id, "Edited")
        runCurrent()
        assertEquals(1, writes)
        gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("Edited", "Old notes"), history.loadConversations().map { it.title })
        assertEquals(history.loadConversations(), model.uiState.value.savedConversations)
        assertTrue(model.uiState.value.isTemporaryChat)
        assertEquals("Private draft", model.uiState.value.draftText)
    }

    @Test fun anotherAppsChatsSayWhatStaysBehindBeforeAnythingIsSaved() = runTest(dispatcher) {
        val session = open().historyImport
        val resources = org.robolectric.RuntimeEnvironment.getApplication().resources
        val review = session.preview("""{"session:s":{"id":"s","name":"Garden","messages":[
            {"id":"1","role":"user","contentParts":[{"type":"text","text":"Hi"},{"type":"image"}],"files":[{"name":"a.txt"}]},
            {"id":"2","role":"assistant","contentParts":[{"type":"tool-call"},{"type":"text","text":"Hello"}]}]}}""") as Stage.Review
        val text = review.details.text(resources)
        assertTrue(text, text.contains("2 files stay in the Chatbox backup. Their messages show what is missing."))
        assertTrue(text, text.contains("1 tool step is left out."))
        assertEquals(0, writes)
        session.confirm(review)
        advanceUntilIdle()
        assertEquals(listOf("", "a.txt"), history.loadConversations().single { it.title == "Garden" }.messages.first().missingFiles.map { it.displayName })
        assertEquals("This Kelivo backup is encrypted, so only Kelivo can open it. Make a new one there without a password, then import that.",
            (session.preview("KELIVENC and more") as Stage.Notice).text(resources))
    }

    @Test fun anUnexpectedStoreErrorLeavesANonSensitiveDismissibleResult() = runTest(dispatcher) {
        val session = ChatHistoryImport(this, { emptyList() }, { 1L }) { throw IOException("private error") }
        session.confirm(session.preview() as Stage.Review)
        advanceUntilIdle()
        val text = (session.stage.value as Stage.Notice).text(org.robolectric.RuntimeEnvironment.getApplication().resources)
        assertTrue(text.contains("Couldn’t save") && !text.contains("private"))
        assertFalse(session.active)
        session.cancel()
        assertNull(session.stage.value)
    }

    @Test fun anOutstandingEditBlocksSelectionAndPrivacyResetInvalidatesTheReview() = runTest(dispatcher) {
        val model = open()
        gate = CompletableDeferred()
        model.renameConversation(local.id, "Changed")
        runCurrent()
        val session = model.historyImport
        var opened = false
        session.choose { opened = true }
        assertFalse(opened)
        gate!!.complete(Unit)
        advanceUntilIdle()
        val review = session.preview() as Stage.Review
        model.deleteAllLocalData()
        session.confirm(review)
        advanceUntilIdle()
        assertNull(session.stage.value)
        assertTrue(history.loadConversations().all { it.messages.isEmpty() })
        assertTrue(model.uiState.value.conversations.all { it.messages.isEmpty() })
    }
}
