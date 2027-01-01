package com.hydrogen.ai.ui

import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatProtectedHistoryDeletionTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    private suspend fun TestScope.exercise(raw: String, protectedFromSaves: Boolean) {
        val root = Files.createTempDirectory("orbit-protected-delete").toFile()
        try {
            val primary = File(root, "conversations.json").apply { writeText(raw) }
            val store = FileConversationStore(root, dispatcher)
            val config = object : RelayConfigStore { override fun loadConfig() = RelayConfig(); override fun saveConfig(config: RelayConfig) { } }
            val backend = object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "synthetic")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit) = ChatDispatchResult.Success("unused", config.modelId)
            }
            val vm = ChatViewModel(store, config, InMemoryRelayCredentialStore(), backend) { 1000L }
            advanceUntilIdle()
            assertNotNull(store.lastLoadProblem())
            if (protectedFromSaves) {
                assertEquals(raw, primary.readText())
                try { store.saveConversations(emptyList()); fail("Ordinary saves must remain protected") } catch (_: IOException) { }
            } else {
                assertEquals(raw, FileConversationStore.keptCopies(root).single().readText())
                store.saveConversations(emptyList())
            }
            var completed: Boolean? = null
            vm.deleteAllLocalData(onFinished = { completed = it })
            advanceUntilIdle()
            assertEquals("Explicit Delete all data must work even when normal saves are protected", true, completed)
            assertEquals("All local data deleted.", vm.uiState.value.notice)
            val restored = FileConversationStore(root, dispatcher)
            val chats = restored.loadConversations()
            assertNull(restored.lastLoadProblem())
            assertEquals(1, chats.size)
            assertTrue(chats.single().messages.isEmpty())
            assertFalse(root.listFiles()!!.any { it.name.startsWith("conversations.unreadable-") })
        } finally { root.deleteRecursively() }
    }
    @Test fun explicitDeleteCanClearANewerSchemaWithoutAllowingOrdinaryOverwrites() = runTest(dispatcher) {
        exercise("{\"schemaVersion\":2,\"conversations\":[]}", protectedFromSaves = true)
    }
    @Test fun explicitDeleteAlsoClearsTheKeptCopyOfALargeDamagedHistory() = runTest(dispatcher) {
        exercise("not JSON " + "x".repeat(2 * 1024 * 1024), protectedFromSaves = false)
    }
}
