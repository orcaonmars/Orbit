package com.hydrogen.ai.ui

import com.hydrogen.ai.data.CompositeRelayCredentialStore
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.desktop.PcModel
import com.hydrogen.ai.model.PcServer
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
import kotlinx.coroutines.test.TestScope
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
import org.junit.Test

/** The setup page offers to remember a key with the value saved here, so a model that needs no key must not turn it off. */
@OptIn(ExperimentalCoroutinesApi::class)
class RememberKeyAfterPhoneModelTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private class Setup(start: RelayConfig) {
        var saved = start
        val onPhone = InMemoryRelayCredentialStore()
        fun open() = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = emptyList<Conversation>()
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = saved
                override fun saveConfig(config: RelayConfig) { saved = config }
            },
            CompositeRelayCredentialStore(InMemoryRelayCredentialStore(), onPhone, saved.rememberTokenInKeystore),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "synthetic")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit) = ChatDispatchResult.Success("reply", config.modelId)
            }
        ) { 1_000L }
    }

    /** Adds a key the way the setup page does when its switches are left alone. */
    private fun TestScope.addKey(model: ChatViewModel) {
        val config = model.uiState.value.relayConfig
        model.saveRelaySettings(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "gemini-2.5-flash", "synthetic-key",
            config.maxContextTokensBudget, config.maxImagesPerRequest, config.streamingEnabled,
            config.rememberTokenInKeystore || !config.isConfigured, webSearchEnabled = false)
        advanceUntilIdle()
    }

    @Test fun aKeyAddedAfterAPhoneModelIsStillThereAfterARestart() = runTest(dispatcher) {
        val setup = Setup(RelayConfig())
        val model = setup.open()
        advanceUntilIdle()
        model.choosePhoneModel("nano")
        addKey(model)
        val restarted = setup.open()
        advanceUntilIdle()
        assertEquals(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, restarted.uiState.value.relayConfig.route)
        assertTrue(restarted.uiState.value.hasToken)
    }

    @Test fun aModelOnThePairedPcDoesNotTurnItOffEither() = runTest(dispatcher) {
        val model = Setup(RelayConfig()).open()
        advanceUntilIdle()
        model.usePcModel(PcModel(PcServer.entries.first(), "synthetic"))
        assertTrue(model.uiState.value.relayConfig.rememberTokenInKeystore)
    }

    @Test fun someoneWhoTurnedItOffKeepsItOff() = runTest(dispatcher) {
        val setup = Setup(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash"))
        val model = setup.open()
        advanceUntilIdle()
        model.choosePhoneModel("nano")
        assertFalse(model.uiState.value.relayConfig.rememberTokenInKeystore)
        addKey(model)
        assertNull(setup.onPhone.getToken(setup.saved))
    }
}
