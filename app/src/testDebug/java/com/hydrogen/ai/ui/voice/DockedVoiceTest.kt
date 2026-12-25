package com.hydrogen.ai.ui.voice

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.ChatScreen
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-xhdpi")
class DockedVoiceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val sent = mutableListOf<String>()
    private val reply = CompletableDeferred<String>()
    private lateinit var vm: ChatViewModel
    private val engine get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun words(value: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(value))
    }
    private fun button(name: String) = compose.onNodeWithContentDescription(name)

    @Before fun prepare() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        vm = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(Conversation("chat", "Moon", 1L, 1L))
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    sent += request.messages.last().content
                    return ChatDispatchResult.Success(assistantText = if (sent.size == 1) MOON else reply.await(), modelId = "local", wasStreamed = false)
                }
            }
        )
    }

    @After fun close() { vm.viewModelScope.cancel() }

    private fun start(fullScreen: Boolean = false, dark: Boolean = true, scale: Float = 1f, mode: String = "Hands-free") {
        RuntimeEnvironment.setFontScale(scale)
        val prefs = AppearancePrefs(voiceFullScreen = fullScreen)
        compose.setContent { HydrogenAITheme(darkTheme = dark) {
            CompositionLocalProvider(LocalAppearanceController provides AppearanceController(prefs) {}) { ChatScreen(vm) }
        } }
        compose.runOnIdle { vm.updateDraft("How far away is the moon?"); vm.sendMessage() }
        compose.onNodeWithText(MOON).assertExists()
        button("Start voice chat").performClick()
        compose.onNodeWithText(mode).performScrollTo().performClick()
    }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it).apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun talk() = compose.runOnIdle { engine.triggerOnPartialResults(words("And how long would it take to drive there")) }

    @Test fun theChatStaysInViewAndWordsMoveIntoIt() {
        start()
        compose.onNodeWithText("thirty Earths", substring = true).assertIsDisplayed()
        button("Message").assertDoesNotExist()
        listOf("Mute mic", "End voice chat").forEach { button(it).assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp) }
        button("Done talking").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        listOf("Done talking", "Mute mic", "End voice chat").forEach {
            button(it).assertIsDisplayed().assertHasClickAction()
        }
        talk()
        compose.onNodeWithText("And how long would it take to drive there").assertIsDisplayed()
        compose.runOnIdle { engine.triggerOnResults(words("And how long would it take to drive there")) }
        // Once: as the message in the chat, not above the bar as well.
        compose.onAllNodesWithText("And how long would it take to drive there").assertCountEquals(1)
        compose.onNodeWithText("Thinking").assertExists()
        compose.runOnIdle { assertEquals(2, sent.size) }
        button("End voice chat").performClick()
        button("Message").assertExists()
    }

    @Test fun backEndsItAndKeepsTheChatOpen() {
        start()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        button("End voice chat").assertDoesNotExist()
        compose.onNodeWithText("thirty Earths", substring = true).assertIsDisplayed()
    }

    @Test fun backEndsTheFullScreenToo() {
        start(fullScreen = true)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        button("End voice chat").assertDoesNotExist()
    }

    @Test fun changingAMessageEndsItSoTheMicIsNotLeftOn() {
        start()
        compose.runOnIdle { vm.startEditingMessage(vm.uiState.value.activeConversation!!.messages.first().id) }
        button("End voice chat").assertDoesNotExist()
        button("Message").assertExists()
        compose.runOnIdle { engine.triggerOnResults(words("late")); assertEquals(1, sent.size) }
    }

    @Test fun openingSettingsEndsIt() {
        start()
        button("Open conversations").performClick()
        compose.onNodeWithText("Profile and settings").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.runOnIdle { engine.triggerOnResults(words("late")); assertEquals(1, sent.size) }
        button("End voice chat").assertDoesNotExist()
    }

    @Test fun theSettingBringsBackTheFullScreen() {
        start(fullScreen = true)
        button("End voice chat").assertIsDisplayed()
        compose.onNodeWithText("Hands-free", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Speech is turned into text", substring = true).assertExists()
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h568dp-xhdpi") fun everythingFitsAtTwiceTheTextSize() {
        start(scale = 2f, mode = "Push to talk")
        compose.onNodeWithText("Hold to talk", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        listOf("Start talking", "Mute mic", "End voice chat").forEach { button(it).assertIsDisplayed() }
        keep("docked-2.0")
    }

    @Test fun darkPicture() { start(); talk(); keep("docked-dark") }
    @Test fun lightPicture() { start(dark = false); talk(); keep("docked-light") }
    @Test fun largerPicture() { start(scale = 1.3f, mode = "Push to talk"); keep("docked-1.3") }
    @Test fun fullPicture() { start(fullScreen = true); talk(); keep("full-dark") }
    @Test fun fullLightPicture() { start(fullScreen = true, dark = false); talk(); keep("full-light") }

    private companion object { const val MOON = "About 384,000 kilometres. That is thirty Earths in a row." }
}
