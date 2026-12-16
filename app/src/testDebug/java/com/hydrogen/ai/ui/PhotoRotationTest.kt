package com.hydrogen.ai.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoRotationTest {
    @Test fun activityRecreationKeepsOneOrderedSelectionOfFiveHundredPhotos() {
        val host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val main = shadowOf(Looper.getMainLooper())
        val factory = ChatViewModel.Factory(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(Conversation("chat", "Chat", 1L, 1L))
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ) = error("The picker must not send")
            }
        )
        fun model() = ViewModelProvider(host.get(), factory)[ChatViewModel::class.java]
        try {
            val vm = model()
            val gate = CompletableDeferred<Unit>()
            val read = mutableListOf<Int>()
            vm.importPhotos("chat", 500) { index ->
                if (index == 20) gate.await()
                read += index
                AttachmentImportResult.Success(
                    AttachmentManifestItem("$index", "$index.jpg", "image/jpeg", 1L, "file:///test/$index.jpg")
                )
            }
            main.idle()
            assertEquals(20, vm.uiState.value.stagedAttachments.size)
            host.recreate()
            val restored = model()
            assertSame(vm, restored)
            assertTrue(restored.uiState.value.importingPhotos)
            gate.complete(Unit)
            main.idle()
            val state = restored.uiState.value
            assertFalse(state.importingPhotos)
            assertEquals((0 until 500).toList(), read)
            assertEquals(read.map(Int::toString), state.stagedAttachments.map { it.id })
            assertTrue(state.activeConversation!!.messages.isEmpty())
        } finally {
            host.pause().stop().destroy()
        }
    }
}
