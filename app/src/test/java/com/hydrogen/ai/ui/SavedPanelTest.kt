package com.hydrogen.ai.ui

import com.hydrogen.ai.data.UserMemoryStore
import com.hydrogen.ai.data.UserMemoryState
import com.hydrogen.ai.data.InMemoryUserMemoryStore
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.FileErrorLogStore
import com.hydrogen.ai.data.FilePersonalStore
import com.hydrogen.ai.data.FileProjectStore
import com.hydrogen.ai.data.FileUserMemoryStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.PersonalStore
import com.hydrogen.ai.data.ProjectStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.panelSnapshot
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SavedPanelTest {
    @get:Rule val folder = TemporaryFolder()
    private val main = StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(main) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test fun missingSnapshotsStartEmptyButUnreadableOnesDoNot() = runBlocking {
        val dir = folder.root
        val profile = FilePersonalStore(dir)
        val memory = FileUserMemoryStore(dir)
        val projects = FileProjectStore(dir)
        val reports = FileErrorLogStore(dir)
        assertTrue(profile.readForDisplay().isEmpty)
        assertTrue(memory.readForDisplay().items.isEmpty())
        assertTrue(projects.readForDisplay().isEmpty())
        assertTrue(reports.readForDisplay().isEmpty())
        for (name in listOf("personal", "memory", "projects", "error_log")) {
            File(dir, "orbit_$name.json").writeText("[")
        }
        assertTrue(runCatching { profile.readForDisplay() }.exceptionOrNull() is IOException)
        assertTrue(runCatching { memory.readForDisplay() }.exceptionOrNull() is IOException)
        assertTrue(runCatching { projects.readForDisplay() }.exceptionOrNull() is IOException)
        assertTrue(runCatching { reports.readForDisplay() }.exceptionOrNull() is IOException)
        assertTrue(dir.listFiles()!!.all { it.readText() == "[" })
        File(dir, "orbit_memory_off").writeText("off")
        assertFalse(memory.load().enabled)
        File(dir, "orbit_memory.json").writeText("[]")
        assertFalse(memory.readForDisplay().enabled)
        projects.save(listOf(Project(id = "notes", name = "Field notes")))
        assertEquals("Field notes", projects.readForDisplay().single().name)
    }

    @Test(expected = CancellationException::class)
    fun cancelledReadsAreNotTurnedIntoEmptyLists() {
        panelSnapshot(folder.newFile(), "", strict = false) { throw CancellationException() }
    }

    private class Projects : ProjectStore {
        var reads = 0
        var writes = 0
        val recovering = CompletableDeferred<List<Project>>()
        override suspend fun load(): List<Project> {
            if (++reads == 1) throw IOException("private details")
            return recovering.await()
        }
        override suspend fun save(projects: List<Project>) { writes++ }
    }

    private class Profile : PersonalStore {
        var stored = PersonalProfile()
        var refuseWrites = false
        override suspend fun load() = stored
        override suspend fun save(profile: PersonalProfile) {
            if (refuseWrites) throw IOException("private details")
            stored = profile
        }
    }

    private fun model(
        projects: ProjectStore,
        profile: PersonalStore = Profile(),
        memory: UserMemoryStore = InMemoryUserMemoryStore()
    ): ChatViewModel =
        ChatViewModel(
            conversationStore = object : ConversationStore {
                override suspend fun loadConversations() = emptyList<Conversation>()
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            configStore = object : RelayConfigStore {
                override fun loadConfig() = RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            credentialStore = InMemoryRelayCredentialStore(),
            backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Unexpected request")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig,
                    bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit) = error("Unexpected request")
            },
            projectStore = projects, personalStore = profile, memoryStore = memory
        )

    @Test fun retryTouchesOnlyTheFailedPanelWithoutRevertingAnEditOrStartingTwice() = runTest(main) {
        val projects = Projects()
        val vm = model(projects)
        advanceUntilIdle()
        val panel = SavedPanel.PROJECTS
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(mapOf(panel to PanelProblem.UNREADABLE), vm.uiState.value.panelProblems)
        assertNull(vm.createProject("Do not replace an unreadable list"))
        vm.retryPanel(panel)
        vm.retryPanel(panel)
        advanceUntilIdle()
        assertEquals(PanelProblem.READING, vm.uiState.value.panelProblems[panel])
        vm.updateDraft("Keep this draft")
        val saved = Project(id = "lab", name = "Lab notes")
        projects.recovering.complete(listOf(saved))
        advanceUntilIdle()
        assertEquals(2, projects.reads)
        assertEquals(0, projects.writes)
        assertEquals(saved, vm.uiState.value.projects.single())
        assertTrue(vm.uiState.value.panelProblems.isEmpty())
        assertEquals("Keep this draft", vm.uiState.value.draftText)
    }

    @Test fun unreadableMemoryKeepsLocalCommandsInTheComposerWithoutSavingOrSendingThem() = runTest(main) {
        val memory = object : UserMemoryStore {
            override suspend fun load(): UserMemoryState = throw IOException("private details")
            override suspend fun save(state: UserMemoryState) = error("Unexpected write")
        }
        val vm = model(Projects(), memory = memory)
        advanceUntilIdle()
        val draft = "Remember that I prefer short replies."
        vm.updateDraft(draft)
        vm.sendMessage()
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals(draft, state.draftText)
        assertTrue(state.memoryItems.isEmpty())
        assertTrue(state.activeConversation?.messages.isNullOrEmpty())
        assertEquals("Couldn’t open your notes. Try again in Settings, Memory.", state.notice)
    }

    @Test fun failedSaveRetainsTheEditAndRetryPersistsOnlyThatPanel() = runTest(main) {
        val profile = Profile()
        val vm = model(Projects(), profile)
        advanceUntilIdle()
        profile.refuseWrites = true
        val edited = PersonalProfile(name = "Reader")
        vm.savePersonal(edited)
        advanceUntilIdle()
        val panel = SavedPanel.PERSONAL
        assertEquals(PanelProblem.NOT_SAVED, vm.uiState.value.panelProblems[panel])
        assertEquals(edited, vm.uiState.value.personal)
        assertTrue(profile.stored.isEmpty)
        assertEquals(panel.saveError, vm.uiState.value.notice)
        profile.refuseWrites = false
        vm.retryPanel(panel)
        assertEquals(PanelProblem.SAVING, vm.uiState.value.panelProblems[panel])
        advanceUntilIdle()
        assertNull(vm.uiState.value.panelProblems[panel])
        assertEquals(PanelProblem.UNREADABLE, vm.uiState.value.panelProblems[SavedPanel.PROJECTS])
        assertEquals(edited, profile.stored)
    }
}
