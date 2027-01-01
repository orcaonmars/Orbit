package com.hydrogen.ai.ui

import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.SavedConnectionStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Deleting a model or a whole provider from the model switcher, and how providers are ordered there. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProviderDeleteTest {
    @get:Rule val viewModels = ViewModelRule()
    @get:Rule val folder = TemporaryFolder()
    // Keys are only kept for https addresses, whatever phone or emulator the tests pretend to be.
    private val studio = "https://studio.example/v1"
    private val other = "https://other.example:11434/v1"

    private fun relay(url: String, model: String, pinned: Boolean = false) =
        SavedConnection(ProviderRoute.GEMINI_HYDROGEN_RELAY, url, model, pinned = pinned)

    private fun google(model: String, pinned: Boolean = false) = SavedConnection(
        ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL, model, pinned = pinned
    )

    @Test fun sameServerIgnoresModelTrailingSlashAndCaseButNotRoute() {
        assertTrue(SavedConnections.sameServer(relay(studio, "a"), relay("HTTPS://STUDIO.EXAMPLE/v1/", "b")))
        assertFalse(SavedConnections.sameServer(relay(studio, "a"), relay(other, "a")))
        assertFalse(SavedConnections.sameServer(relay(HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL, "a"), google("a")))
        // Web search on or off, Google direct is one service with one key.
        assertTrue(SavedConnections.sameServer(google("a"), google("b").copy(webSearchEnabled = true)))
    }

    @Test fun removeServerDropsEveryModelOnThatProviderOnly() {
        val list = listOf(relay(studio, "a"), relay(other, "x"), relay(studio, "b"), google("g"))
        val left = SavedConnections.removeServer(list, relay(studio, "anything"))
        assertEquals(listOf("x", "g"), left.map { it.modelId })
    }

    @Test fun replacementPrefersAFavoriteOnTheSameProvider() {
        val list = listOf(relay(studio, "a"), relay(other, "x", pinned = true), relay(studio, "b"), relay(studio, "c", pinned = true))
        assertEquals("c", SavedConnections.replacementFor(list, listOf(list[0]))?.modelId)
    }

    @Test fun replacementThenTakesTheMostRecentOnTheSameProvider() {
        val list = listOf(relay(studio, "a"), relay(other, "x", pinned = true), relay(studio, "b"), relay(studio, "c"))
        assertEquals("b", SavedConnections.replacementFor(list, listOf(list[0]))?.modelId)
    }

    @Test fun replacementForAWholeProviderPrefersAFavoriteElsewhereThenTheMostRecent() {
        val list = listOf(relay(studio, "a"), relay(other, "x"), google("g", pinned = true), relay(studio, "b"))
        val studioModels = list.filter { SavedConnections.sameServer(it, list[0]) }
        assertEquals("g", SavedConnections.replacementFor(list, studioModels)?.modelId)
        val noFavorites = list.map { it.copy(pinned = false) }
        assertEquals("x", SavedConnections.replacementFor(noFavorites, studioModels)?.modelId)
    }

    @Test fun nothingToSwitchToWhenEverythingWouldBeGone() {
        val list = listOf(relay(studio, "a"), relay(studio, "b"))
        assertNull(SavedConnections.replacementFor(list, list))
        assertNull(SavedConnections.replacementFor(listOf(list[0]), listOf(list[0])))
    }

    @Test fun favoritesComeFirstAndKeepMostRecentOrder() {
        val list = listOf(relay(studio, "a"), relay(studio, "b", pinned = true), relay(studio, "c"), relay(studio, "d", pinned = true))
        assertEquals(listOf("b", "d", "a", "c"), SavedConnections.favoritesFirst(list).map { it.modelId })
    }

    @Test fun theProviderInUseIsListedFirst() {
        val list = listOf(relay(other, "x"), relay(studio, "a"), google("g"))
        val current = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = studio, modelId = "a")
        val ordered = orderProviders(groupByServer(list), current)
        assertEquals(listOf("a", "x", "g"), ordered.map { it.second.first().modelId })
        // Nothing in use: the most recent order stays.
        val none = orderProviders(groupByServer(list), RelayConfig(route = ProviderRoute.LOCAL_OFFLINE))
        assertEquals(listOf("x", "a", "g"), none.map { it.second.first().modelId })
    }

    // View model: deleting a provider clears the key bound to it, never the key in use.

    private class Conversations : ConversationStore {
        override suspend fun loadConversations(): List<Conversation> = emptyList()
        override suspend fun saveConversations(conversations: List<Conversation>) = Unit
    }

    private class Configs(private var config: RelayConfig) : RelayConfigStore {
        override fun loadConfig(): RelayConfig = config
        override fun saveConfig(config: RelayConfig) {
            this.config = config
        }
    }

    private object Unused : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
            RelayHealthResult.Reachable(authenticated = true, detail = "ok")

        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult = error("No chat is sent in these tests")
    }

    private val active = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = studio, modelId = "gemma-3")
    private val otherServer = active.copy(baseUrl = other, modelId = "llama3")

    @Test fun deletingAnotherProviderClearsItsMainAndBackupKeys() = runTest(viewModels.dispatcher) {
        val creds = InMemoryRelayCredentialStore().apply {
            setToken(active, "test-active")
            setToken(otherServer, "test-other")
            setBackupTokens(otherServer, listOf("test-other-2"))
        }
        val vm = viewModels.keep(ChatViewModel(Conversations(), Configs(active), creds, Unused) { 5_000L })
        advanceUntilIdle()
        assertEquals("test-other", creds.getToken(otherServer))
        assertEquals(listOf("test-other-2"), creds.getBackupTokens(otherServer))
        vm.deleteProviderCredential(ProviderRoute.GEMINI_HYDROGEN_RELAY, other)
        assertNull(creds.getToken(otherServer))
        assertEquals(emptyList<String>(), creds.getBackupTokens(otherServer))
        assertEquals("test-active", creds.getToken(active))
    }

    @Test fun theProviderInUseKeepsItsKeyUntilOrbitHasSwitchedAway() = runTest(viewModels.dispatcher) {
        val creds = InMemoryRelayCredentialStore().apply {
            setToken(active, "test-active")
            setBackupTokens(active, listOf("test-active-2"))
        }
        val vm = viewModels.keep(ChatViewModel(Conversations(), Configs(active), creds, Unused) { 5_000L })
        advanceUntilIdle()
        assertEquals("test-active", creds.getToken(active))
        vm.deleteProviderCredential(ProviderRoute.GEMINI_HYDROGEN_RELAY, "$studio/")
        assertEquals("test-active", creds.getToken(active))
        assertEquals(listOf("test-active-2"), creds.getBackupTokens(active))
    }

    @Test fun theKeyGoesWithTheLastModelOfItsServer() = runTest(viewModels.dispatcher) {
        val creds = InMemoryRelayCredentialStore().apply {
            setToken(active, "test-active")
            setToken(otherServer, "test-other")
            setBackupTokens(otherServer, listOf("test-other-2"))
        }
        val vm = viewModels.keep(ChatViewModel(Conversations(), Configs(active), creds, Unused) { 5_000L })
        advanceUntilIdle()
        val first = relay(other, "a")
        val second = relay("$other/", "b").copy(hidden = true)
        val store = SavedConnectionStore(File(folder.root, "models.json"))
        store.update { listOf(first, second, relay(studio, "gemma-3")) }
        val saved = SavedModels(store, backgroundScope) { error("No message is expected") }

        suspend fun remove(target: SavedConnection) {
            var done = false
            val before = store.readForDisplay().orEmpty().size
            saved.remove(target) { vm.deleteProviderCredential(target.route, target.baseUrl); done = true }
            withContext(Dispatchers.IO) {
                withTimeout(10_000) { while (store.readForDisplay().orEmpty().size == before) delay(10) }
            }
            // The list is set on the test's own dispatcher, after the file.
            repeat(200) { if (!done && saved.list.size != before - 1) { withContext(Dispatchers.IO) { delay(10) }; advanceUntilIdle() } }
            assertEquals(before - 1, saved.list.size)
        }

        assertFalse(takesKeyAlong(first, listOf(first, second)))
        remove(first)
        assertEquals("test-other", creds.getToken(otherServer))
        assertTrue(takesKeyAlong(second, listOf(second, relay(studio, "gemma-3"))))
        remove(second)
        assertNull(creds.getToken(otherServer))
        assertEquals(emptyList<String>(), creds.getBackupTokens(otherServer))
        assertEquals("test-active", creds.getToken(active))
    }

    @Test fun aServerWithoutAKeyOfItsOwnKeepsTheUsualWords() {
        val home = relay("http://192.168.1.20:11434/v1", "a")
        assertFalse(takesKeyAlong(home, listOf(home)))
        val path = relay("https://other.example:11434/team/v1", "a")
        assertTrue(takesKeyAlong(path, listOf(path, relay(other, "a"))))
    }
}
