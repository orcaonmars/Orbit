package com.hydrogen.ai.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.offline.rememberModelDocumentPicker
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A phone can lack the app that picks files, or have it turned off by a work profile. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoFilePickerTest {
    @get:Rule val compose = createNamedComposeRule()

    private val noPicker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) =
                throw ActivityNotFoundException("No Activity found to handle Intent")
        }
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides noPicker, content = content) }
        compose.waitForIdle()
    }

    private fun opens(pick: () -> Unit) {
        compose.runOnIdle(pick)
        assertEquals("No file picker is available on this phone.", latestNotice())
    }

    private fun chatPickers(use: (ChatPickers) -> Unit) {
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = emptyList<Conversation>()
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit) = error("No service")
            }
        )
        try {
            val storage = LocalAttachmentStorage(File(RuntimeEnvironment.getApplication().filesDir, "attachments"))
            lateinit var pickers: ChatPickers
            show { pickers = rememberChatPickers(model, storage, DocumentImporter(storage)) }
            compose.waitUntil(15_000) { model.uiState.value.activeConversationId != null }
            use(pickers)
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test fun addingPhotosSaysSoInsteadOfClosingOrbit() = chatPickers { opens(it.photos) }

    @Test fun addingFilesSaysSoInsteadOfClosingOrbit() = chatPickers { opens(it.files) }

    @Test fun addingAModelFileSaysSoInsteadOfClosingOrbit() {
        lateinit var pick: () -> Unit
        show { pick = rememberModelDocumentPicker {} }
        opens { pick() }
    }
}
