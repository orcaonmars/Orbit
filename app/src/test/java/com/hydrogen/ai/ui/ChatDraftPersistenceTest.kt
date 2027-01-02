package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ChatDraftPersistenceTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<ChatViewModel>()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { models.forEach { it.viewModelScope.cancel() }; dispatcher.scheduler.advanceUntilIdle(); Dispatchers.resetMain() }
    private fun model(root: File, drafts: ChatDraftStore = FileChatDraftStore(root, dispatcher),
        conversations: ConversationStore = FileConversationStore(root, dispatcher),
        onDelete: (String) -> Unit = {}): ChatViewModel {
        val config = RelayConfig(baseUrl = "http://127.0.0.1:1", modelId = "synthetic")
        val cfg = object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) { }
        }
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "synthetic")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit) = ChatDispatchResult.Success("unused", config.modelId)
        }
        return ChatViewModel(conversations, cfg,
            InMemoryRelayCredentialStore(mapOf(config.route to "synthetic-key")), backend,
            draftStore = drafts, onDeleteLocalAttachment = onDelete) { 1000L }.also { models += it }
    }
    private suspend fun seed(root: File) = FileConversationStore(root, dispatcher).saveConversations(listOf(
        Conversation("a", "A", 1L, 20L), Conversation("b", "B", 1L, 10L)))
    @Test fun unsentTextAndStagedFileSurviveAFreshViewModelAndStore() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        val first = model(root); advanceUntilIdle()
        val image = AttachmentManifestItem("image", "synthetic.png", "image/png", 100L, "file:///synthetic/owned-image.png")
        first.updateDraft("UNSENT_ACTIVE_DRAFT\nPreserve whitespace. ")
        assertTrue(first.addStagedAttachment(image)); advanceUntilIdle()
        first.viewModelScope.cancel(); advanceUntilIdle()
        val restarted = model(root); advanceUntilIdle()
        assertEquals("UNSENT_ACTIVE_DRAFT\nPreserve whitespace. ", restarted.uiState.value.draftText)
        assertEquals(listOf(image), restarted.uiState.value.stagedAttachments)
    }
    @Test fun typingIsSavedOnceAfterAPauseAndAtOnceWhenOrbitLeavesTheScreen() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        val written = mutableListOf<String>()
        val store = FileChatDraftStore(root, dispatcher)
        val vm = model(root, drafts = object : ChatDraftStore by store {
            override suspend fun save(drafts: Map<String, StoredChatDraft>) { written += drafts["a"]?.text.orEmpty(); store.save(drafts) }
        }); advanceUntilIdle()
        written.clear()
        for (end in 1..5) { vm.updateDraft("Hello".take(end)); advanceTimeBy(100); runCurrent() }
        assertTrue(written.toString(), written.isEmpty())
        advanceTimeBy(300); runCurrent()
        assertEquals(listOf("Hello"), written)
        vm.updateDraft("Hello you"); runCurrent()
        vm.saveDraftNow(); runCurrent()
        assertEquals(listOf("Hello", "Hello you"), written)
        // Moving to another chat never waits.
        vm.updateDraft("Hello you two"); vm.selectConversation("b"); runCurrent()
        assertEquals("Hello you two", written.last())
        vm.viewModelScope.cancel(); advanceUntilIdle()
    }

    @Test fun aLongPasteIsPartOfTheDraftAndDictationGoesBeforeIt() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        val vm = model(root); advanceUntilIdle()
        val log = "line\n".repeat(30).trim()
        vm.paste("Why does this fail?", log)
        assertEquals("Why does this fail?\n\n$log", vm.uiState.value.draftText)
        vm.appendDictation("a", "please")
        assertEquals("Why does this fail? please\n\n$log", vm.uiState.value.draftText)
        assertEquals(listOf(log), vm.uiState.value.let { PastedText.fold(it.draftText, it.pastes).pastes })
        advanceUntilIdle()
        assertEquals(vm.uiState.value.draftText, FileChatDraftStore(root, dispatcher).load()["a"]?.text)
        vm.unfoldPaste(log)
        assertEquals("Why does this fail? please\n\n$log", vm.uiState.value.let { PastedText.fold(it.draftText, it.pastes).typed })
        vm.viewModelScope.cancel(); advanceUntilIdle()
    }

    @Test fun parkedDraftsRemainBoundToTheirOwnChatsAcrossRestart() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        val first = model(root); advanceUntilIdle()
        first.updateDraft("DRAFT_FOR_A"); first.selectConversation("b"); first.updateDraft("DRAFT_FOR_B"); advanceUntilIdle()
        first.viewModelScope.cancel(); advanceUntilIdle()
        val restarted = model(root); advanceUntilIdle()
        restarted.selectConversation("b"); assertEquals("DRAFT_FOR_B", restarted.uiState.value.draftText)
        restarted.selectConversation("a"); assertEquals("DRAFT_FOR_A", restarted.uiState.value.draftText)
        assertTrue(FileConversationStore(root, dispatcher).loadConversations().all { it.messages.isEmpty() })
    }

    @Test fun temporaryDraftTextAndFilesNeverReachDisk() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val vm = model(root); advanceUntilIdle()
        vm.updateDraft("NORMAL_DRAFT"); advanceUntilIdle(); vm.startTemporaryChat(); advanceUntilIdle()
        vm.updateDraft("TEMPORARY_SECRET_DRAFT")
        assertTrue(vm.addStagedAttachment(AttachmentManifestItem("temp", "temp.png", "image/png", 1L, "file:///TEMPORARY_SECRET_FILE"))); advanceUntilIdle()
        assertEquals("TEMPORARY_SECRET_DRAFT", vm.uiState.value.draftText)
        assertEquals("temp", vm.uiState.value.stagedAttachments.single().id)
        assertTrue(root.walkTopDown().filter { it.isFile }.none { it.readText().contains("TEMPORARY_SECRET") })
        assertEquals("NORMAL_DRAFT", FileChatDraftStore(root, dispatcher).load()["a"]?.text)
        vm.viewModelScope.cancel(); advanceUntilIdle()
        assertTrue(root.walkTopDown().filter { it.isFile }.none { it.readText().contains("TEMPORARY_SECRET") })
        assertEquals("NORMAL_DRAFT", FileChatDraftStore(root, dispatcher).load()["a"]?.text)
    }
    @Test fun unrelatedDraftIsPreservedWhileEditingASentMessage() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(Conversation("a", "A", 1L, 2L,
            messages = listOf(ChatMessage("sent", "sent", MessageRole.USER, "Already sent", 1L)))))
        val vm = model(root); advanceUntilIdle(); vm.updateDraft("UNRELATED_UNSENT_DRAFT"); advanceUntilIdle()
        vm.startEditingMessage("sent"); vm.updateDraft("UNSUBMITTED_EDIT_TEXT"); advanceUntilIdle()
        val saved = FileChatDraftStore(root, dispatcher).load()
        assertEquals("UNRELATED_UNSENT_DRAFT", saved["a"]?.text)
        assertEquals(listOf(StoredEdit("sent", "UNSUBMITTED_EDIT_TEXT", open = true)), saved["a"]?.edits)
    }

    private fun sent(id: String, text: String) = ChatMessage(id, "c-$id", MessageRole.USER, text, 1L)
    private suspend fun seedSent(root: File) = FileConversationStore(root, dispatcher).saveConversations(listOf(
        Conversation("a", "A", 1L, 20L, messages = listOf(sent("m1", "First"), sent("m2", "Second")),
            preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(RelayConfig(baseUrl = "http://127.0.0.1:1", modelId = "synthetic"))),
        Conversation("b", "B", 1L, 10L, messages = listOf(sent("n1", "Other")))))

    @Test fun anUnsentEditSurvivesClosingOrbitApartFromTheOrdinaryDraft() = runTest(dispatcher) {
        val root = folder.newFolder(); seedSent(root)
        val first = model(root); advanceUntilIdle()
        val photo = AttachmentManifestItem("p", "added.png", "image/png", 1L, "file:///added.png")
        first.updateDraft("Ordinary draft")
        first.startEditingMessage("m1"); first.updateDraft("First, reworded"); first.addStagedAttachment(photo); advanceUntilIdle()
        first.viewModelScope.cancel(); advanceUntilIdle()

        val vm = model(root); advanceUntilIdle()
        assertEquals("m1", vm.uiState.value.editingMessageId)
        assertEquals("First, reworded", vm.uiState.value.draftText)
        assertEquals(listOf(photo), vm.uiState.value.stagedAttachments)
        assertEquals("Nothing is sent by itself", listOf("First", "Second"), vm.uiState.value.activeConversation!!.messages.map { it.content })

        vm.cancelEditing(); advanceUntilIdle()
        assertEquals("Ordinary draft", vm.uiState.value.draftText)
        assertEquals(StoredChatDraft("Ordinary draft"), FileChatDraftStore(root, dispatcher).load()["a"])
        vm.startEditingMessage("m1")
        assertEquals("Cancel drops the edit", "First", vm.uiState.value.draftText)
    }

    @Test fun eachMessageKeepsItsOwnUnsentEditWhileOtherChatsAreOpen() = runTest(dispatcher) {
        val root = folder.newFolder(); seedSent(root); val vm = model(root); advanceUntilIdle()
        vm.updateDraft("Draft A")
        vm.startEditingMessage("m1"); vm.updateDraft("First edit")
        vm.startEditingMessage("m2"); vm.updateDraft("Second edit")
        vm.selectConversation("b")
        assertEquals(null, vm.uiState.value.editingMessageId)
        assertEquals("", vm.uiState.value.draftText)
        vm.appendDictation("a", "spoken")
        vm.startEditingMessage("n1") // Unchanged, so leaving must not reopen it.
        vm.createNewConversation(); advanceUntilIdle()
        assertEquals(null, vm.uiState.value.editingMessageId)
        vm.selectConversation("b")
        assertEquals(null, vm.uiState.value.editingMessageId)

        vm.selectConversation("a")
        assertEquals("m2", vm.uiState.value.editingMessageId)
        assertEquals("Second edit spoken", vm.uiState.value.draftText)
        vm.startEditingMessage("m1")
        assertEquals("First edit", vm.uiState.value.draftText)
        vm.cancelEditing()
        assertEquals("Draft A", vm.uiState.value.draftText)
        vm.startEditingMessage("m2")
        assertEquals("Second edit spoken", vm.uiState.value.draftText)
    }

    @Test fun sendingAnEditDropsItAndKeepsTheOrdinaryDraft() = runTest(dispatcher) {
        val root = folder.newFolder(); seedSent(root); val vm = model(root); advanceUntilIdle()
        vm.updateDraft("Draft A"); vm.startEditingMessage("m2"); vm.updateDraft("Second edit")
        vm.selectConversation("b"); vm.selectConversation("a")
        vm.sendMessage(); advanceUntilIdle()
        assertEquals("Second edit", vm.uiState.value.activeConversation!!.messages[1].content)
        assertEquals("Draft A", vm.uiState.value.draftText)
        assertEquals(StoredChatDraft("Draft A"), FileChatDraftStore(root, dispatcher).load()["a"])
    }

    @Test fun unsentEditsGoWithTheirChatAndNeverComeFromATemporaryOne() = runTest(dispatcher) {
        val root = folder.newFolder(); seedSent(root); val deleted = mutableListOf<String>()
        val vm = model(root, onDelete = { deleted += it }); advanceUntilIdle()
        fun onDisk(text: String) = root.walkTopDown().filter { it.isFile }.any { it.readText().contains(text) }
        vm.startEditingMessage("m1"); vm.updateDraft("SECRET_EDIT_A")
        vm.addStagedAttachment(AttachmentManifestItem("p", "added.png", "image/png", 1L, "file:///added.png"))
        vm.selectConversation("b"); advanceUntilIdle()
        assertTrue(onDisk("SECRET_EDIT_A")); assertTrue(deleted.isEmpty())
        vm.deleteConversation("a"); advanceUntilIdle()
        assertFalse(onDisk("SECRET_EDIT_A")); assertEquals(listOf("file:///added.png"), deleted)

        vm.startTemporaryChat(); vm.updateDraft("Temporary question"); vm.sendMessage(); advanceUntilIdle()
        vm.startEditingMessage(vm.uiState.value.activeConversation!!.messages.first().id)
        vm.updateDraft("SECRET_TEMPORARY_EDIT"); advanceUntilIdle()
        assertFalse(onDisk("SECRET_TEMPORARY_EDIT"))
        vm.selectConversation("b"); advanceUntilIdle()
        assertEquals("", vm.uiState.value.draftText)
        assertFalse(onDisk("SECRET_TEMPORARY_EDIT")); assertTrue(vm.uiState.value.unsentEdits.isEmpty())

        vm.startEditingMessage("n1"); vm.updateDraft("SECRET_EDIT_B")
        vm.createNewConversation(); advanceUntilIdle(); assertTrue(onDisk("SECRET_EDIT_B"))
        vm.deleteAllLocalData(); advanceUntilIdle()
        assertFalse(onDisk("SECRET_EDIT_B")); assertTrue(vm.uiState.value.unsentEdits.isEmpty())
    }
    @Test fun aFailedDraftLoadMustNotPermitAnAutomaticReplacement() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); var writes = 0
        val failed = object : ChatDraftStore {
            override suspend fun load(): Map<String, StoredChatDraft> = throw IOException("synthetic read failure")
            override suspend fun save(drafts: Map<String, StoredChatDraft>) { writes++ }
            override suspend fun clearForPrivacy() { }
        }
        val vm = model(root, failed); advanceUntilIdle(); vm.updateDraft("new unsent text"); advanceUntilIdle()
        assertEquals("A failed load must not erase an unknown original", 0, writes)
        assertEquals("Couldn't restore unsent drafts. Restart Pagoda before saving new drafts.", vm.uiState.value.notice)
        assertEquals("new unsent text", vm.uiState.value.draftText)
    }
    @Test fun unmatchedDraftSurvivesWhenItsHistoryIsTemporarilyUnavailable() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        FileChatDraftStore(root, dispatcher).save(mapOf("missing-history" to StoredChatDraft("RECOVERABLE_UNSENT_TEXT")))
        val vm = model(root); advanceUntilIdle(); vm.updateDraft("FORCE_WRITE"); advanceUntilIdle()
        val saved = FileChatDraftStore(root, dispatcher).load()
        assertEquals("FORCE_WRITE", saved["a"]?.text)
        assertEquals("RECOVERABLE_UNSENT_TEXT", saved["missing-history"]?.text)
    }
    @Test fun privacyClearWaitsForAnInflightDraftWriteAndDoesNotResurrectIt() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val backing = FileChatDraftStore(root, dispatcher)
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val delayed = object : ChatDraftStore by backing {
            override suspend fun save(drafts: Map<String, StoredChatDraft>) {
                if (drafts.isNotEmpty() && !entered.isCompleted) { entered.complete(Unit); release.await() }
                backing.save(drafts)
            }
        }
        val vm = model(root, delayed); advanceUntilIdle(); vm.updateDraft("PRIVATE_DRAFT"); advanceTimeBy(301); runCurrent(); assertTrue(entered.isCompleted)
        vm.deleteAllLocalData(); runCurrent(); release.complete(Unit); advanceUntilIdle()
        assertTrue(backing.load().isEmpty()); assertEquals("", vm.uiState.value.draftText)
        assertTrue(root.walkTopDown().filter { it.isFile }.none { it.readText().contains("PRIVATE_DRAFT") })
    }
    @Test fun removingAChatRemovesOnlyThatChatsPersistentDraft() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val vm = model(root); advanceUntilIdle()
        vm.updateDraft("A_DRAFT"); vm.selectConversation("b"); vm.updateDraft("B_DRAFT"); advanceUntilIdle()
        vm.deleteConversation("a"); advanceUntilIdle()
        val saved = FileChatDraftStore(root, dispatcher).load(); assertFalse(saved.containsKey("a")); assertEquals("B_DRAFT", saved["b"]?.text)
    }
    @Test fun sendingHandsDraftOffToTheDurableHistory() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val vm = model(root); advanceUntilIdle()
        vm.updateDraft("DURABLE_QUESTION"); advanceUntilIdle(); vm.sendMessage(); advanceUntilIdle()
        assertTrue(FileChatDraftStore(root, dispatcher).load().isEmpty())
        assertTrue(FileConversationStore(root, dispatcher).loadConversations().flatMap { it.messages }.any { it.content == "DURABLE_QUESTION" })
    }
    @Test fun failedHistorySaveMustNotEraseTheLastUnsentText() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val backing = FileConversationStore(root, dispatcher)
        val failing = object : ConversationStore by backing {
            override suspend fun saveConversations(conversations: List<Conversation>) { throw IOException("synthetic history save failure") }
        }
        val vm = model(root, conversations = failing); advanceUntilIdle()
        vm.updateDraft("UNSAVED_QUESTION"); advanceUntilIdle(); vm.sendMessage(); advanceUntilIdle()
        val recovery = FileChatDraftStore(root, dispatcher).load()["a"]
        assertEquals("UNSAVED_QUESTION", recovery?.pendingMessages?.single()?.text)
        vm.viewModelScope.cancel(); advanceUntilIdle()
        val restarted = model(root); advanceUntilIdle()
        assertEquals("UNSAVED_QUESTION", restarted.uiState.value.draftText)
        assertFalse(backing.loadConversations().flatMap { it.messages }.any { it.content == "UNSAVED_QUESTION" })
    }

    @Test fun completedHistorySaveDoesNotRecoverAStalePendingSendTwice() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(Conversation("a", "A", 1L, 2L,
            messages = listOf(ChatMessage("sent-id", "sent", MessageRole.USER, "ALREADY_DURABLE", 1L)))))
        FileChatDraftStore(root, dispatcher).save(mapOf("a" to StoredChatDraft("NEXT_UNSENT", pendingMessages =
            listOf(PendingDraftMessage("sent-id", "ALREADY_DURABLE")))))
        val vm = model(root); advanceUntilIdle(); assertEquals("NEXT_UNSENT", vm.uiState.value.draftText)
        assertTrue(FileChatDraftStore(root, dispatcher).load()["a"]!!.pendingMessages.isEmpty())
    }
    @Test fun crashSnapshotDuringSendRecoversPendingAndNewlyTypedTextTogether() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val backing = FileConversationStore(root, dispatcher)
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val delayed = object : ConversationStore by backing {
            override suspend fun saveConversations(conversations: List<Conversation>) {
                if (!entered.isCompleted && conversations.any { c -> c.messages.any { it.content == "ORIGINAL_SEND" } }) {
                    entered.complete(Unit); release.await()
                }
                backing.saveConversations(conversations)
            }
        }
        val vm = model(root, conversations = delayed); advanceUntilIdle(); vm.updateDraft("ORIGINAL_SEND"); advanceUntilIdle()
        vm.sendMessage(); runCurrent(); assertTrue(entered.isCompleted); vm.updateDraft("NEXT_UNSENT"); advanceUntilIdle()
        val crash = folder.newFolder()
        File(root, "conversations.json").copyTo(File(crash, "conversations.json"))
        File(root, "orbit_drafts.json").copyTo(File(crash, "orbit_drafts.json"))
        release.complete(Unit); advanceUntilIdle()
        val restarted = model(crash); advanceUntilIdle()
        assertEquals("ORIGINAL_SEND\n\nNEXT_UNSENT", restarted.uiState.value.draftText)
        assertFalse(FileConversationStore(crash, dispatcher).loadConversations().flatMap { it.messages }.any { it.content == "ORIGINAL_SEND" })
    }
    @Test fun deletingAChatNeverCopiesItsSentHistoryIntoDraftStorage() = runTest(dispatcher) {
        val root = folder.newFolder()
        FileConversationStore(root, dispatcher).saveConversations(listOf(Conversation("a", "A", 1L, 2L,
            messages = listOf(ChatMessage("sent", "sent", MessageRole.USER, "SENT_TEXT_TO_DELETE", 1L)))))
        val backing = FileChatDraftStore(root, dispatcher); val written = mutableListOf<Map<String, StoredChatDraft>>()
        val recording = object : ChatDraftStore by backing {
            override suspend fun save(drafts: Map<String, StoredChatDraft>) { written += drafts; backing.save(drafts) }
        }
        val vm = model(root, recording); advanceUntilIdle(); vm.deleteConversation("a"); advanceUntilIdle()
        assertTrue("Deletion must not make a new recovery copy of sent text", written.none { it.toString().contains("SENT_TEXT_TO_DELETE") })
    }
    @Test fun anUnmatchedRecoverableDraftKeepsItsOwnedAttachmentReferenced() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        val image = AttachmentManifestItem("image", "owned.png", "image/png", 1L, "file:///synthetic/shared-owned.png")
        FileChatDraftStore(root, dispatcher).save(mapOf("temporarily-missing" to StoredChatDraft("RECOVER_ME", listOf(image))))
        val deleted = mutableListOf<String>(); val vm = model(root, onDelete = { deleted += it }); advanceUntilIdle()
        assertTrue(vm.addStagedAttachment(image)); advanceUntilIdle()
        assertEquals(listOf(image), vm.uiState.value.stagedAttachments)
        vm.removeStagedAttachment(image.id); advanceUntilIdle()
        assertFalse("A recoverable unmatched draft still owns this file", image.localUri in deleted)
        val solo = image.copy(id = "solo", localUri = "file:///synthetic/solo-owned.png")
        assertTrue(vm.addStagedAttachment(solo)); advanceUntilIdle()
        assertEquals(listOf(solo), vm.uiState.value.stagedAttachments)
        vm.removeStagedAttachment(solo.id); advanceUntilIdle()
        assertTrue("An unreferenced staged file must actually be deleted", solo.localUri in deleted)
        assertTrue(vm.uiState.value.stagedAttachments.isEmpty())
    }
    @Test fun lateInputAndImportCallbacksCannotReviveDataDuringPrivacyDeletion() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val vm = model(root); advanceUntilIdle()
        vm.updateDraft("DELETE_THIS_DRAFT"); advanceUntilIdle()
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        vm.deleteAllLocalData(onDeleteScreenData = { entered.complete(Unit); release.await() }); runCurrent()
        assertTrue(entered.isCompleted); assertTrue(vm.uiState.value.isDeletingLocalData)
        val freshId = vm.uiState.value.activeConversationId
        vm.updateDraft("LATE_PRIVATE_INPUT")
        assertFalse(vm.appendImportedText(freshId, "LATE_PRIVATE_IMPORT"))
        assertFalse(vm.addStagedAttachment(AttachmentManifestItem("late", "late.png", "image/png", 1L, "file:///LATE_PRIVATE_FILE"), freshId))
        release.complete(Unit); advanceUntilIdle()
        assertEquals("", vm.uiState.value.draftText); assertTrue(FileChatDraftStore(root, dispatcher).load().isEmpty())
    }

    @Test fun realForwardSchemaDraftStoreKeepsOriginalAndTypedInputWithSpecificNotice() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root)
        val bytes = """{"schemaVersion":2,"drafts":{"a":{"text":"FUTURE_RECOVERABLE_TEXT"}}}""".toByteArray()
        val file = File(root, "orbit_drafts.json").apply { writeBytes(bytes) }
        val vm = model(root); advanceUntilIdle(); vm.updateDraft("NEW_IN_MEMORY_INPUT"); advanceUntilIdle()
        assertArrayEquals(bytes, file.readBytes())
        assertTrue(vm.uiState.value.notice.orEmpty().contains("newer Pagoda"))
        assertEquals("NEW_IN_MEMORY_INPUT", vm.uiState.value.draftText)
        vm.viewModelScope.cancel(); advanceUntilIdle(); assertArrayEquals(bytes, file.readBytes())
        assertFalse(root.listFiles().orEmpty().any { it.name.startsWith("orbit_drafts.unreadable-") })
    }

    @Test fun twoPendingSendsRecoverInOrderAndRestageAnOwnedImageExactlyOnce() = runTest(dispatcher) {
        val root = folder.newFolder(); seed(root); val backing = FileConversationStore(root, dispatcher)
        val failing = object : ConversationStore by backing {
            override suspend fun saveConversations(conversations: List<Conversation>) { throw IOException("synthetic unavailable history") }
        }
        val owned = File(root, "owned.png").apply { writeText("SYNTHETIC_OWNED_IMAGE_BYTES") }
        val image = AttachmentManifestItem("pending-image", "owned.png", "image/png", owned.length(), owned.toURI().toString())
        val deleted = mutableListOf<String>(); val vm = model(root, conversations = failing, onDelete = { deleted += it })
        advanceUntilIdle(); vm.updateDraft("PENDING_A"); assertTrue(vm.addStagedAttachment(image)); advanceUntilIdle()
        vm.sendMessage(); advanceUntilIdle(); assertFalse(vm.uiState.value.isSending)
        vm.updateDraft("PENDING_B"); advanceUntilIdle(); vm.sendMessage(); advanceUntilIdle()
        val saved = FileChatDraftStore(root, dispatcher).load()["a"]!!
        assertEquals(listOf("PENDING_A", "PENDING_B"), saved.pendingMessages.map { it.text })
        assertEquals(listOf(image), saved.pendingMessages.flatMap { it.attachments })
        vm.viewModelScope.cancel(); advanceUntilIdle()
        val restarted = model(root, onDelete = { deleted += it }); advanceUntilIdle()
        assertEquals("PENDING_A\n\nPENDING_B", restarted.uiState.value.draftText)
        assertEquals(listOf(image), restarted.uiState.value.stagedAttachments)
        assertTrue(owned.exists()); assertFalse(image.localUri in deleted)
        assertTrue(backing.loadConversations().all { it.messages.isEmpty() })
    }

    private fun imported(index: Int) = AttachmentImportResult.Success(
        AttachmentManifestItem("$index", "image.jpg", "image/jpeg", 4L, "file:///test/$index.jpg")
    )

    @Test fun selectionDuringRestoreSurvivesDetachingTheScreenAndStaysWithItsChat() = runTest(dispatcher) {
        val root = folder.newFolder()
        seed(root)
        val vm = model(root)
        val gate = CompletableDeferred<Unit>()
        val selection = vm.importPhotos("a", 3) { index ->
            if (index == 1) gate.await()
            imported(index)
        }
        runCurrent()
        assertTrue(vm.uiState.value.importingPhotos)
        assertEquals(listOf(imported(0).item), vm.uiState.value.stagedAttachments)
        vm.updateDraft("Wait for the selection")
        vm.sendMessage()
        runCurrent()
        assertTrue(vm.uiState.value.activeConversation!!.messages.isEmpty())
        vm.selectConversation("b")
        assertFalse(vm.uiState.value.importingPhotos)
        gate.complete(Unit)
        selection.join()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.stagedAttachments.isEmpty())
        vm.viewModelScope.cancel()
        advanceUntilIdle()
        val restored = model(root)
        advanceUntilIdle()
        restored.selectConversation("a")
        assertFalse(restored.uiState.value.importingPhotos)
        assertEquals((0..2).map { imported(it).item }, restored.uiState.value.stagedAttachments)
        assertEquals("Wait for the selection", restored.uiState.value.draftText)
    }

    @Test fun interruptedImportRestoresOnlyCompletedCopiesAndNeverSendsThem() = runTest(dispatcher) {
        val root = folder.newFolder()
        seed(root)
        val vm = model(root)
        advanceUntilIdle()
        vm.importPhotos("a", 500) { if (it == 2) awaitCancellation() else imported(it) }
        advanceUntilIdle()
        vm.viewModelScope.cancel()
        advanceUntilIdle()
        val restored = model(root)
        advanceUntilIdle()
        assertFalse(restored.uiState.value.importingPhotos)
        assertEquals(listOf(imported(0).item, imported(1).item), restored.uiState.value.stagedAttachments)
        assertTrue(restored.uiState.value.activeConversation!!.messages.isEmpty())
    }

    @Test fun severalUnreadablePhotosAreNamedSafely() = runTest(dispatcher) {
        val root = folder.newFolder()
        seed(root)
        val vm = model(root)
        advanceUntilIdle()
        fun warnings(names: List<String?>): String {
            vm.clearStagedAttachments()
            vm.importPhotos("a", names.size) { AttachmentImportResult.Failure("One reason", names[it]) }
            advanceUntilIdle()
            return vm.uiState.value.preflightWarnings.last()
        }
        val end = "Check file access and available storage."
        assertEquals("Couldn’t add 2 photos: a.png, b.png. $end", warnings(listOf("a.png", "b.png")))
        assertEquals("Couldn’t add 5 photos: 1.png, 2.png, 3.png…. $end", warnings(List(5) { "${it + 1}.png" }))
        assertEquals("Couldn’t add 3 photos: a.png…. $end", warnings(listOf(null, "a.png", " ")))
        assertEquals("Couldn’t add 2 photos. $end", warnings(listOf(null, null)))
        assertEquals("Couldn’t add 2 photos: a gpj.png, ${"x".repeat(39)}. $end", warnings(listOf("a\u202Egpj.png", "x".repeat(39) + "\uD83D\uDE42.png")))
        assertEquals("One reason", warnings(listOf("a.png")))
    }

    @Test fun overlappingSelectionsKeepOrderAndSkipOnlyTheUnreadablePhoto() = runTest(dispatcher) {
        val root = folder.newFolder()
        seed(root)
        val vm = model(root)
        advanceUntilIdle()
        val gate = CompletableDeferred<Unit>()
        vm.importPhotos("a", 2) { if (it == 0) gate.await(); imported(it) }
        vm.importPhotos("a", 3) {
            if (it == 1) throw SecurityException("internal details")
            imported(2 + it)
        }
        assertTrue(vm.uiState.value.stagedAttachments.isEmpty())
        gate.complete(Unit)
        advanceUntilIdle()
        val state = vm.uiState.value
        assertFalse(state.importingPhotos)
        assertEquals(listOf("0", "1", "2", "4"), state.stagedAttachments.map { it.id })
        assertTrue(state.preflightWarnings.any { it.contains("access") })
        assertFalse(state.preflightWarnings.any { it.contains("internal details") })
    }

    @Test fun clearDeleteAndPrivacyResetCancelSlowAndQueuedCopies() = runTest(dispatcher) {
        for (action in listOf("clear", "delete", "privacy")) {
            val root = folder.newFolder()
            seed(root)
            val deleted = mutableListOf<String>()
            val vm = model(root, onDelete = { deleted.add(it) })
            advanceUntilIdle()
            val gate = CompletableDeferred<Unit>()
            val slow = vm.importPhotos("a", 3) {
                if (it == 1) withContext(NonCancellable) { gate.await() }
                imported(it)
            }
            val queued = vm.importPhotos("a", 1) { error("A cleared selection must not start") }
            var wiped = false
            when (action) {
                "clear" -> {
                    vm.clearStagedAttachments()
                    assertFalse(vm.uiState.value.importingPhotos)
                }
                "delete" -> vm.deleteConversation("a")
                "privacy" -> vm.deleteAllLocalData(onFinished = { wiped = it })
            }
            runCurrent()
            assertFalse(wiped)
            gate.complete(Unit)
            advanceUntilIdle()
            assertTrue(action, slow.isCancelled && queued.isCancelled)
            assertEquals(action, action == "privacy", wiped)
            assertEquals(action, listOf("file:///test/0.jpg", "file:///test/1.jpg"), deleted.sorted())
            assertFalse(action, vm.uiState.value.importingPhotos)
            assertTrue(action, vm.uiState.value.stagedAttachments.isEmpty())
            assertTrue(action, FileChatDraftStore(root, dispatcher).load().isEmpty())
        }
    }

    @Test fun incomingShareWaitsForHistoryAndDoesNotBelongToTheFirstScreen() = runTest(dispatcher) {
        val root = folder.newFolder()
        seed(root)
        val vm = model(root)
        val gate = CompletableDeferred<Unit>()
        val share = SharedContent("Look at these", listOf("content://test/first", "content://test/second"),
            repeated = 2)
        val started = mutableListOf<Int>()
        assertTrue(vm.uiState.value.isLoading)
        vm.receiveShare(share) {
            started += it
            gate.await()
            imported(it)
        }
        assertTrue(started.isEmpty())
        runCurrent()
        assertEquals("Look at these", vm.uiState.value.draftText)
        assertEquals("Shared: text added to the message box, adding photos to the draft, 2 repeated photo(s) left out.",
            vm.uiState.value.notice)
        assertTrue(vm.uiState.value.importingPhotos)
        vm.selectConversation("b")
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(0, 1), started)
        assertTrue(vm.uiState.value.stagedAttachments.isEmpty())
        vm.selectConversation("a")
        assertEquals("Look at these", vm.uiState.value.draftText)
        assertEquals(listOf("0", "1"), vm.uiState.value.stagedAttachments.map { it.id })
        assertTrue(vm.uiState.value.activeConversation!!.messages.isEmpty())
    }

    @Test fun aShareDuringAnEditJoinsTheChatDraftAndSurvivesCancel() = runTest(dispatcher) {
        val root = folder.newFolder()
        val sent = ChatMessage(id = "m", correlationId = "m", role = MessageRole.USER, content = "Original",
            createdAtEpochMs = 1L)
        FileConversationStore(root, dispatcher).saveConversations(listOf(
            Conversation("a", "A", 1L, 20L, messages = listOf(sent)), Conversation("b", "B", 1L, 10L)))
        val deleted = mutableListOf<String>()
        val vm = model(root, onDelete = { deleted += it })
        advanceUntilIdle()
        vm.updateDraft("Unsent")
        vm.startEditingMessage("m")
        assertEquals("Original", vm.uiState.value.draftText)

        vm.receiveShare(SharedContent("From the gallery", listOf("content://test/0"))) { imported(it) }
        advanceUntilIdle()
        assertEquals("Original", vm.uiState.value.draftText)
        assertTrue(vm.uiState.value.stagedAttachments.isEmpty())

        vm.cancelEditing()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.draftText.startsWith("Unsent"))
        assertTrue(vm.uiState.value.draftText.contains("From the gallery"))
        assertEquals(listOf("0"), vm.uiState.value.stagedAttachments.map { it.id })
        assertTrue(deleted.isEmpty())
        val saved = FileChatDraftStore(root, dispatcher).load()["a"]
        assertEquals(listOf("0"), saved?.attachments?.map { it.id })
    }

    @Test fun sharedFilesAreReadAfterHistoryIntoTheChatThatWasOpen() = runTest(dispatcher) {
        val root = folder.newFolder()
        seed(root)
        val vm = model(root)
        val asked = mutableListOf<Pair<String, List<String>>>()
        vm.receiveShare(SharedContent("Summarize", emptyList(), fileUris = listOf("content://docs/1")),
            importFiles = { target, uris -> asked += target to uris; vm.appendImportedText(target, "Page one", intoDraft = true) }) { error("No photos") }
        assertTrue(asked.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf("a" to listOf("content://docs/1")), asked)
        assertEquals("Summarize\n\nPage one", vm.uiState.value.draftText)
        assertTrue(vm.uiState.value.activeConversation!!.messages.isEmpty())
    }
}
