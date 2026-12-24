package com.hydrogen.ai.ui.voice

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.ChatScreen
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class LiveVoiceScreenTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "live").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun chat(address: String) = ChatViewModel(
        object : ConversationStore {
            override suspend fun loadConversations() = listOf(Conversation("chat", "Chat", 1L, 1L))
            override suspend fun saveConversations(conversations: List<Conversation>) = Unit
        },
        object : RelayConfigStore {
            override fun loadConfig() = RelayConfig(baseUrl = address, modelId = "gpt-5-mini")
            override fun saveConfig(config: RelayConfig) = Unit
        },
        InMemoryRelayCredentialStore(),
        object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = error("Nothing is sent")
        }
    )

    private fun openModes(address: String): ChatViewModel {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val vm = chat(address)
        compose.setContent { HydrogenAITheme(darkTheme = false) { ChatScreen(vm) } }
        compose.onNodeWithContentDescription("Add photos, files or voice chat").performClick()
        compose.onNodeWithText("Voice chat").performScrollTo().performClick()
        compose.onNodeWithText("Hands-free").assertExists()
        return vm
    }

    @Test fun openAiOffersItInVoiceChatAndSaysWhatItMeansFirst() {
        val vm = openModes("https://api.openai.com/v1")
        compose.onNodeWithText("Live with OpenAI").performScrollTo().performClick()
        compose.onNodeWithText("Your voice goes straight to OpenAI", substring = true).assertExists()
        compose.onNodeWithText("About \$0.02 a minute at first").assertExists()
        compose.onNodeWithText("About \$0.06 a minute at first").assertExists()
        keep("before")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Live with OpenAI").assertDoesNotExist()
        vm.viewModelScope.cancel()
    }

    @Test fun otherServicesDoNot() {
        val vm = openModes("http://127.0.0.1:11434")
        compose.onNodeWithText("Live with OpenAI").assertDoesNotExist()
        vm.viewModelScope.cancel()
    }

    private fun talk(line: FakeLine, audio: FakeAudio) =
        LiveSession(LiveModel.MINI, LiveTalk("chat", "k", "", emptyList(), 0, null), line, audio, { 0L }, { it() }, "", { true }) { _, _ -> }

    @Test fun showsTheCostAndLetsYouInterrupt() {
        val line = FakeLine()
        val audio = FakeAudio()
        val live = talk(line, audio)
        compose.mainClock.autoAdvance = false
        compose.setContent { HydrogenAITheme(darkTheme = true) { LiveVoiceScreen(live) { live.end(LiveEnd.PERSON) } } }
        compose.onNodeWithText("Connecting").assertExists()
        compose.runOnUiThread {
            line.connect()
            line.hears("u1", "How far away is the moon?")
            line.answers("a1", "About 384,000 kilometres. That is thirty Earths in a row.", seconds = 4)
            line.done()
            audio.head = 24_000
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Live with OpenAI, about \$0.01 so far\nWith headphones you can interrupt by talking.").assertExists()
        compose.onNodeWithText("About 384,000 kilometres.").assertExists()
        keep("speaking")
        compose.onNodeWithContentDescription("Interrupt and talk").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Listening").assertExists()
        assertEquals("conversation.item.truncate", line.types().last())
        compose.onNodeWithContentDescription("Mute mic").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue(audio.muted)
        compose.onNodeWithContentDescription("End voice chat").performClick()
        assertTrue(line.closed && audio.closed)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi") fun fitsASmallChinesePhone() {
        compose.setContent { HydrogenAITheme(darkTheme = false) { LiveVoiceDialog(LiveModel.entries, {}, {}) } }
        compose.onNodeWithText("与 OpenAI 实时对话").assertExists()
        keep("before-zh")
    }
}
