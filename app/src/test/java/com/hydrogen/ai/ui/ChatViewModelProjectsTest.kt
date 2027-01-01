package com.hydrogen.ai.ui

import com.hydrogen.ai.data.decode
import com.hydrogen.ai.data.BackupNotice
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.encode
import com.hydrogen.ai.data.FileProjectStore
import com.hydrogen.ai.data.InMemoryProjectStore
import com.hydrogen.ai.data.ProjectStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.ProjectFile
import com.hydrogen.ai.model.ProjectFileMove
import com.hydrogen.ai.model.Projects
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SystemPromptPolicy
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelProjectsTest {

    @get:Rule val temp = TemporaryFolder()
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class RecordingConversationStore : ConversationStore {
        var saved: List<Conversation> = emptyList()
        var refuseWrite = false
        override suspend fun loadConversations(): List<Conversation> = saved
        override suspend fun saveConversations(conversations: List<Conversation>) {
            if (refuseWrite) throw java.io.IOException("synthetic storage failure")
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

    private class RecordingBackend : ChatBackend {
        val requests = mutableListOf<ChatDispatchRequest>()
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
            RelayHealthResult.Reachable(authenticated = true, detail = "ok")

        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult {
            requests += request
            return ChatDispatchResult.Success(assistantText = "ok", modelId = config.modelId, wasStreamed = false)
        }
    }

    private val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash")
    private val creds = InMemoryRelayCredentialStore(mapOf(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT to ProviderRoute.GOOGLE_AI_STUDIO_DIRECT.name))

    private class Setup(
        val vm: ChatViewModel,
        val store: RecordingConversationStore,
        val backend: RecordingBackend,
        val projects: ProjectStore
    )

    private fun setup(projects: ProjectStore = InMemoryProjectStore()): Setup {
        val store = RecordingConversationStore()
        val backend = RecordingBackend()
        val clock = longArrayOf(1_000L)
        val vm = ChatViewModel(
            store, FakeConfigStore(config), creds, backend,
            onDeleteLocalAttachment = {},
            projectStore = projects
        ) { clock[0]++ }
        return Setup(vm, store, backend, projects)
    }

    private fun ChatViewModel.send(text: String) {
        updateDraft(text)
        sendMessage()
    }

    private fun systemOf(request: ChatDispatchRequest): String =
        request.messages.firstOrNull { it.id == SystemPromptPolicy.MESSAGE_ID }?.content.orEmpty()

    private fun ChatViewModel.chat(id: String): Conversation = uiState.value.conversations.first { it.id == id }

    @Test
    fun aProjectChatSendsTheProjectNameInstructionsAndFiles() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()

        val id = s.vm.createProject("  Trip  to Japan ", "Keep costs in euros.")!!
        assertTrue(s.vm.addProjectFile(id, "plan.txt", "Day 1: Kyoto", truncated = false))
        s.vm.newChatInProject(id)
        advanceUntilIdle()

        assertEquals(id, s.vm.uiState.value.activeConversation!!.projectId)
        assertEquals("Trip to Japan", s.vm.uiState.value.activeProject!!.name)

        s.vm.send("Where do I start?")
        advanceUntilIdle()

        val system = systemOf(s.backend.requests.single())
        assertTrue(system.contains("This chat is part of the user's project \"Trip to Japan\"."))
        assertTrue(system.contains("Project instructions:\nKeep costs in euros."))
        assertTrue(system.contains("<file name=\"plan.txt\">\nDay 1: Kyoto\n</file>"))
        // The brief rides in the system message only; it is never written into the chat.
        assertTrue(s.store.saved.flatMap(Conversation::messages).none { it.content.contains("Kyoto") })
        assertEquals(listOf("Trip to Japan"), s.projects.load().map(Project::name))
    }

    @Test
    fun chatsOutsideTheProjectAndTemporaryChatsGetNoProjectBrief() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val id = s.vm.createProject("Secret plans", "Only for this project.")!!

        s.vm.send("Plain chat")
        advanceUntilIdle()
        s.vm.startTemporaryChat()
        val temp = s.vm.uiState.value.activeConversationId!!
        s.vm.moveToProject(temp, id)
        s.vm.send("Temporary chat")
        advanceUntilIdle()

        assertNull(s.vm.uiState.value.activeConversation!!.projectId)
        assertEquals(2, s.backend.requests.size)
        s.backend.requests.forEach { request ->
            val system = systemOf(request)
            assertFalse(system.contains("Secret plans"))
            assertFalse(system.contains("Only for this project."))
        }
    }

    @Test
    fun newChatInAnUnknownProjectDoesNothingAndBlankNamesAreRefused() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val before = s.vm.uiState.value.activeConversationId

        assertNull(s.vm.createProject("   "))
        s.vm.newChatInProject("missing")
        advanceUntilIdle()

        assertEquals(before, s.vm.uiState.value.activeConversationId)
        assertTrue(s.vm.uiState.value.projects.isEmpty())
    }

    @Test
    fun movingAChatInAndOutOfAProject() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("Hello")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!
        val id = s.vm.createProject("Work")!!

        s.vm.moveToProject(chat, id)
        advanceUntilIdle()
        assertEquals(id, s.vm.chat(chat).projectId)
        assertEquals(id, s.store.saved.first { it.id == chat }.projectId)
        assertEquals("Moved to Work.", s.vm.uiState.value.notice)

        s.vm.moveToProject(chat, "missing")
        advanceUntilIdle()
        assertEquals(id, s.vm.chat(chat).projectId)

        s.vm.moveToProject(chat, null)
        advanceUntilIdle()
        assertNull(s.vm.chat(chat).projectId)
        assertEquals("Removed from the project.", s.vm.uiState.value.notice)
    }

    @Test
    fun deletingAProjectKeepsItsChatsAndDropsTheBrief() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val id = s.vm.createProject("Trip", "Keep costs in euros.")!!
        s.vm.newChatInProject(id)
        advanceUntilIdle()
        s.vm.send("First")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!

        s.vm.deleteProject(id)
        advanceUntilIdle()

        assertTrue(s.vm.uiState.value.projects.isEmpty())
        assertTrue(s.projects.load().isEmpty())
        assertNull(s.vm.chat(chat).projectId)
        assertNull(s.store.saved.first { it.id == chat }.projectId)
        assertEquals(1, s.vm.chat(chat).messages.count { it.content == "First" })

        s.vm.send("Second")
        advanceUntilIdle()
        assertFalse(systemOf(s.backend.requests.last()).contains("Keep costs in euros."))
    }

    @Test fun reorderingDuplicateNamesPersistsWithoutSendingAndMatchesNextNonWebRequest() = runTest(testDispatcher) {
        val large = ProjectFile("a", "notes.txt", "x".repeat(Projects.FILES_BUDGET_CHARS - 4))
        val priority = ProjectFile("b", "notes.txt", "BETAextra", truncated = true)
        val other = ProjectFile("c", "notes.txt", "CHARLIE")
        val project = Project("p", "Saved", files = listOf(large, priority, other))
        val peer = project.copy(id = "peer")
        val s = setup(InMemoryProjectStore(listOf(project, peer)))
        advanceUntilIdle()
        s.vm.updateDraft("Do not send")
        s.vm.moveProjectFile("p", other.id, ProjectFileMove.UP)
        s.vm.moveProjectFile("p", priority.id, ProjectFileMove.UP)
        s.vm.moveProjectFile("p", priority.id, ProjectFileMove.UP)
        advanceUntilIdle()
        assertEquals("Do not send", s.vm.uiState.value.draftText)
        assertTrue(s.backend.requests.isEmpty())
        assertEquals(peer, s.projects.load().last())
        val directory = temp.newFolder()
        FileProjectStore(directory).save(s.projects.load())
        val reopened = setup(InMemoryProjectStore(FileProjectStore(directory).readForDisplay()))
        advanceUntilIdle()
        val actual = reopened.vm.uiState.value.projects.first()
        assertEquals(listOf(priority, large, other), actual.files)
        val preview = Projects.fileContext(actual)
        assertEquals(Projects.FILES_BUDGET_CHARS, preview.sumOf { it.sentChars })
        assertEquals(priority.text, preview.first().includedText)
        assertTrue(preview[1].partial)
        assertTrue(preview[2].omitted)
        reopened.vm.newChatInProject("p")
        advanceUntilIdle()
        reopened.vm.send("Read the sources")
        advanceUntilIdle()
        val system = systemOf(reopened.backend.requests.single())
        assertTrue(system.contains(Projects.systemBlock(actual)!!))
        assertFalse(system.contains(other.text))
        assertFalse(system.contains(large.text))
    }

    @Test fun boundariesAndMissingIdsDoNotWriteAndSaveFailureCanBeRetried() = runTest(testDispatcher) {
        val files = listOf(ProjectFile("a", "a", "first"), ProjectFile("b", "b", "second"))
        val initial = Project("p", "Local", files = files)
        val store = object : ProjectStore {
            var writes = 0
            var saved = listOf(initial)
            override suspend fun load() = saved
            override suspend fun save(projects: List<Project>) {
                if (++writes == 1) throw java.io.IOException("unavailable")
                saved = projects
            }
        }
        val s = setup(store)
        advanceUntilIdle()
        s.vm.moveProjectFile("missing", "b", ProjectFileMove.UP)
        s.vm.moveProjectFile("p", "missing", ProjectFileMove.DOWN)
        s.vm.moveProjectFile("p", "a", ProjectFileMove.UP)
        s.vm.moveProjectFile("p", "b", ProjectFileMove.DOWN)
        advanceUntilIdle()
        assertEquals(0, store.writes)
        s.vm.moveProjectFile("p", "a", ProjectFileMove.DOWN)
        advanceUntilIdle()
        val panel = SavedPanel.PROJECTS
        assertEquals(PanelProblem.NOT_SAVED, s.vm.uiState.value.panelProblems[panel])
        assertEquals(panel.saveError, s.vm.uiState.value.notice)
        assertEquals(initial, store.saved.single())
        assertEquals(files.reversed(), s.vm.uiState.value.projects.single().files)
        s.vm.retryPanel(panel)
        advanceUntilIdle()
        assertNull(s.vm.uiState.value.panelProblems[panel])
        assertEquals(files.reversed(), store.saved.single().files)
        assertTrue(s.backend.requests.isEmpty())
    }

    @Test fun previewSegmentsKeepAllTextAndWholeSurrogatePairs() {
        val original = "x".repeat(767) + "\uD83D\uDE80" + "\n".repeat(55_000)
        val parts = projectPreviewChunks(original)
        assertTrue(parts.none { it.last().isHighSurrogate() || it.first().isLowSurrogate() })
        assertTrue(parts.all { it.length <= 768 })
        assertEquals(original, parts.joinToString(""))
    }

    @Test
    fun filesStopAtTwentyAndCanBeRemoved() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val id = s.vm.createProject("Docs")!!

        repeat(Projects.MAX_FILES) { i -> assertTrue(s.vm.addProjectFile(id, "f$i.txt", "text $i", truncated = false)) }
        assertFalse(s.vm.addProjectFile(id, "extra.txt", "more", truncated = false))
        assertFalse(s.vm.addProjectFile("missing", "x.txt", "text", truncated = false))
        val project = s.vm.uiState.value.projects.single()
        assertEquals(Projects.MAX_FILES, project.files.size)

        s.vm.removeProjectFile(id, project.files.first().id)
        assertTrue(s.vm.addProjectFile(id, "blank.txt", "   ", truncated = false).not())
        assertTrue(s.vm.addProjectFile(id, "again.txt", "fits now", truncated = true))
        advanceUntilIdle()

        val saved = s.projects.load().single()
        assertEquals(Projects.MAX_FILES, saved.files.size)
        assertEquals("again.txt", saved.files.last().name)
        assertTrue(saved.files.last().truncated)
    }

    @Test
    fun renamingKeepsTheOldNameWhenTheNewOneIsBlank() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val id = s.vm.createProject("Old")!!

        s.vm.updateProject(id, "  ", "New notes")
        assertEquals("Old", s.vm.uiState.value.projects.single().name)
        assertEquals("New notes", s.vm.uiState.value.projects.single().instructions)

        s.vm.updateProject(id, "New", "")
        advanceUntilIdle()
        assertEquals("New", s.projects.load().single().name)
        assertEquals("", s.projects.load().single().instructions)
    }

    @Test
    fun projectsLoadOnStartAndDeleteAllWipesThem() = runTest(testDispatcher) {
        val s = setup(InMemoryProjectStore(listOf(Project(id = "p1", name = "Saved"))))
        advanceUntilIdle()
        assertEquals(listOf("Saved"), s.vm.uiState.value.projects.map(Project::name))

        s.vm.deleteAllLocalData()
        advanceUntilIdle()

        assertTrue(s.vm.uiState.value.projects.isEmpty())
        assertTrue(s.projects.load().isEmpty())
    }

    @Test
    fun archivingTheOpenChatUnpinsItAndOpensANewOne() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("Keep this")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!
        s.vm.togglePinned(chat)
        advanceUntilIdle()
        assertTrue(s.vm.chat(chat).pinned)

        s.vm.setArchived(chat, true)
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertTrue(state.conversations.first { it.id == chat }.archived)
        assertFalse(state.conversations.first { it.id == chat }.pinned)
        assertTrue(s.store.saved.first { it.id == chat }.archived)
        assertNotEquals(chat, state.activeConversationId)
        assertEquals("Chat archived. Find it under Archived chats.", state.notice)
    }

    @Test
    fun archivingAProjectChatOpensANewChatInTheSameProject() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val id = s.vm.createProject("Trip")!!
        s.vm.newChatInProject(id)
        advanceUntilIdle()
        s.vm.send("Plan day one")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!

        s.vm.setArchived(chat, true)
        advanceUntilIdle()

        assertNotEquals(chat, s.vm.uiState.value.activeConversationId)
        assertEquals(id, s.vm.uiState.value.activeConversation!!.projectId)
    }

    @Test
    fun sendingInAnArchivedChatBringsItBack() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("Old chat")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!
        s.vm.setArchived(chat, true)
        advanceUntilIdle()

        s.vm.selectConversation(chat)
        advanceUntilIdle()
        s.vm.send("I'm back")
        advanceUntilIdle()

        assertFalse(s.vm.chat(chat).archived)
        assertFalse(s.store.saved.first { it.id == chat }.archived)
    }

    @Test
    fun unarchivingDoesNotChangeTheOpenChat() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("Old chat")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!
        s.vm.setArchived(chat, true)
        advanceUntilIdle()
        val open = s.vm.uiState.value.activeConversationId

        s.vm.setArchived(chat, false)
        advanceUntilIdle()

        assertFalse(s.vm.chat(chat).archived)
        assertEquals(open, s.vm.uiState.value.activeConversationId)
        assertEquals("Chat moved back to your list.", s.vm.uiState.value.notice)
    }

    @Test
    fun archiveAndProjectSurviveABackup() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val id = s.vm.createProject("Trip")!!
        s.vm.newChatInProject(id)
        advanceUntilIdle()
        s.vm.send("In the project")
        advanceUntilIdle()
        val chat = s.vm.uiState.value.activeConversationId!!
        s.vm.setArchived(chat, true)
        advanceUntilIdle()

        val output = java.io.ByteArrayOutputStream()
        assertNull(s.vm.backupExport.begin {})
        assertEquals(BackupNotice.SAVED, s.vm.backupExport.save({ output }, { output.toByteArray().inputStream() }))
        val json = output.toString("UTF-8")
        val restored = com.hydrogen.ai.data.ChatBackupCodec.decode(json)
        assertTrue(restored is com.hydrogen.ai.data.ChatBackupCodec.DecodeResult.Success)
        val back = (restored as com.hydrogen.ai.data.ChatBackupCodec.DecodeResult.Success).conversations.first { it.id == chat }
        assertTrue(back.archived)
        assertEquals(id, back.projectId)
    }

    @Test
    fun explicitRestoreSkipsDuplicatesAndReportsOnlyDurableWrites() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("Keep this chat")
        advanceUntilIdle()
        val before = s.vm.uiState.value.conversations
        val original = s.vm.uiState.value.activeConversation!!
        val fresh = original.copy(id = "new", title = "Restored notes", archived = true)
        val backup = ChatBackupCodec.encode(listOf(original.copy(title = "Do not overwrite"), fresh), 1L)
        val main = Thread.currentThread()
        var result = ""
        var preview: RestorePreview? = null
        val read = { check(Thread.currentThread() !== main); backup.byteInputStream() }
        s.store.refuseWrite = true
        s.vm.importBackup(read, review = { RestoreChoice() }) { result = it }.join()
        assertTrue(result.startsWith("Couldn’t save"))
        assertFalse(result.contains("synthetic"))
        assertTrue(s.vm.uiState.value.conversations === before)
        assertFalse(s.store.saved.any { it.id == fresh.id })
        s.store.refuseWrite = false
        result = ""
        s.vm.importBackup(read, review = { null }) { result = it }.join()
        assertEquals("", result)
        assertTrue(s.vm.uiState.value.conversations === before)
        assertFalse(s.store.saved.any { it.id == fresh.id })
        s.vm.importBackup(read, review = { preview = it; RestoreChoice() }) { result = it }.join()
        assertEquals(RestorePreview(chats = 1, messages = fresh.messages.size, alreadyHere = 1), preview)
        assertEquals("Restored 1 chat. 1 already on this phone.", result)
        assertEquals(original, s.store.saved.single { it.id == original.id })
        assertTrue(s.store.saved.single { it.id == fresh.id }.archived)
        assertEquals(s.store.saved, s.vm.uiState.value.conversations)
        s.vm.importBackup(read, review = { preview = it; RestoreChoice() }) { result = it }.join()
        assertEquals(RestorePreview(chats = 0, messages = 0, alreadyHere = 2), preview)
        assertEquals(1, s.vm.uiState.value.conversations.count { it.id == fresh.id })
    }

    @Test
    fun aFullerBackupIsAddedAsACopyOnlyWhenChosenAndNeverTwice() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("Keep this chat")
        advanceUntilIdle()
        val mine = s.vm.uiState.value.activeConversation!!
        val lost = mine.messages.first().copy(id = "lost", content = "Only in the backup")
        val backup = ChatBackupCodec.encode(listOf(mine.copy(messages = mine.messages + lost)), 1L)
        val requests = s.backend.requests.size
        var result = ""
        var preview: RestorePreview? = null

        s.vm.importBackup({ backup.byteInputStream() }, review = { preview = it; RestoreChoice() }) { result = it }.join()
        assertEquals(RestorePreview(0, 0, alreadyHere = 1, fullerChats = 1, fullerMessages = 1), preview)
        assertEquals("Off by default means nothing changes", listOf(mine), s.vm.uiState.value.savedConversations.filter { it.messages.isNotEmpty() })

        s.store.refuseWrite = true
        val before = s.vm.uiState.value.conversations
        s.vm.importBackup({ backup.byteInputStream() }, review = { RestoreChoice(" (from backup)") }) { result = it }.join()
        assertTrue(result.startsWith("Couldn’t save"))
        assertTrue(s.vm.uiState.value.conversations === before)
        s.store.refuseWrite = false

        s.vm.importBackup({ backup.byteInputStream() }, review = { RestoreChoice(" (from backup)") }) { result = it }.join()
        assertEquals("Added 1 copy from the backup.", result)
        assertEquals(mine, s.store.saved.single { it.id == mine.id })
        val copy = s.store.saved.single { it.title == mine.title + " (from backup)" }
        assertEquals("Only in the backup", copy.messages.last().content)
        assertEquals(mine.id, s.vm.uiState.value.activeConversationId)
        assertEquals("Restoring sends nothing", requests, s.backend.requests.size)

        val after = s.vm.uiState.value.conversations
        s.vm.importBackup({ backup.byteInputStream() }, review = { preview = it; RestoreChoice(" (from backup)") }) { result = it }.join()
        assertEquals(RestorePreview(0, 0, alreadyHere = 1), preview)
        assertTrue(s.vm.uiState.value.conversations === after)
    }

    @Test
    fun aPendingReadNeverRestoresOverANewerEditOrStartsASecondTransfer() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        s.vm.send("A saved question")
        advanceUntilIdle()
        val original = s.vm.uiState.value.activeConversation!!
        val backup = ChatBackupCodec.encode(listOf(original.copy(id = "different")), 1L)
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var result = ""
        val first = s.vm.importBackup({
            entered.complete(Unit)
            runBlocking { finish.await() }
            backup.byteInputStream()
        }, review = { RestoreChoice() }) { result = it }
        try {
            entered.await()
            var opened = false
            s.vm.importBackup({ opened = true; null }, onResult = {}).join()
            assertNotNull(s.vm.backupExport.begin { opened = true })
            assertFalse(opened)
            s.vm.renameConversation(original.id, "New title")
            advanceUntilIdle()
        } finally {
            finish.complete(Unit)
        }
        first.join()
        assertTrue(result.contains("changed"))
        assertEquals("New title", s.vm.uiState.value.activeConversation!!.title)
        assertFalse(s.store.saved.any { it.id == "different" })
    }

    @Test
    fun damagedUtf8AndLostGrantsLeaveChatsUnchanged() = runTest(testDispatcher) {
        val s = setup()
        advanceUntilIdle()
        val before = s.vm.uiState.value.conversations
        val bytes = """{"format":"hydrogen-chat-backup","version":1,"conversations":[],"note":"x"}""".toByteArray()
        bytes[bytes.lastIndex - 2] = 0xC2.toByte()
        var message = ""
        s.vm.importBackup({ bytes.inputStream() }) { message = it }.join()
        assertTrue(message.contains("read"))
        s.vm.importBackup({ throw SecurityException("fixture") }) { message = it }.join()
        assertTrue(message.contains("read"))
        assertFalse(message.contains("fixture"))
        assertTrue(s.vm.uiState.value.conversations === before)
    }

    @Test
    fun startLineSaysWhatTheChatWillUse() {
        val file = com.hydrogen.ai.model.ProjectFile(id = "f", name = "a.txt", text = "x")
        val base = Project(id = "p", name = "Trip")
        val withInstructions = base.copy(instructions = "Euros.")
        val files = listOf(file, file.copy(id = "g"))
        assertEquals(ProjectStartLine(com.hydrogen.ai.R.string.ui_orbit_uses_this_project_s_instructions_and_1_file),
            ProjectStartLine.from(withInstructions.copy(files = listOf(file))))
        assertEquals(ProjectStartLine(com.hydrogen.ai.R.string.ui_orbit_uses_this_project_s_instructions_and_1_d, 2),
            ProjectStartLine.from(withInstructions.copy(files = files)))
        assertEquals(ProjectStartLine(com.hydrogen.ai.R.string.ui_orbit_uses_this_project_s_instructions),
            ProjectStartLine.from(withInstructions))
        assertEquals(ProjectStartLine(com.hydrogen.ai.R.string.ui_orbit_uses_this_project_s_1_file),
            ProjectStartLine.from(base.copy(files = listOf(file))))
        assertEquals(ProjectStartLine(com.hydrogen.ai.R.string.ui_orbit_uses_this_project_s_1_d_files, 2),
            ProjectStartLine.from(base.copy(files = files)))
        assertEquals(ProjectStartLine(com.hydrogen.ai.R.string.ui_add_instructions_or_files_to_this_project_to_shape),
            ProjectStartLine.from(base))
    }

    @Test
    fun projectCopyHasNoDashesOrExclamationMarks() {
        val names = setOf(
            "ui_new_project", "ui_chats_in_a_project_share_its_instructions_and_files", "ui_name",
            "ui_instructions", "ui_how_orbit_should_help_here_for_example_i_m",
            "ui_files", "ui_add_files", "ui_add_notes_specs_or_reference_files_orbit_reads_their",
            "ui_create_project", "studio_settings_done", "ui_delete_project",
            "ui_add_instructions_or_files_to_this_project_to_shape", "ui_project_open_project"
        )
        val parser = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder()
        val strings = parser.parse(java.io.File("src/main/res/values/strings.xml")).getElementsByTagName("string")
        val byName = (0 until strings.length).map { strings.item(it) as org.w3c.dom.Element }
            .associate { it.getAttribute("name") to it.textContent }
        val copy = names.map { byName.getValue(it) }
        copy.forEach { text ->
            assertNotNull(text)
            assertFalse(text, text.contains("—"))
            assertFalse(text, text.contains("!"))
        }
    }
}
