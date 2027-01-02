package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.R
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.desktop.DeskController
import com.hydrogen.ai.desktop.DeskFleetPanel
import com.hydrogen.ai.desktop.DeskPair
import com.hydrogen.ai.desktop.DeskStorage
import com.hydrogen.ai.desktop.DeskTestPeer
import com.hydrogen.ai.desktop.DeskTopBar
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The same phone, time and local fixtures on every run. No status bar or real accounts. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreenGoldenTest(private val dark: Boolean, private val scale: Int) {
    companion object {
        private const val NOW = 1_781_082_840_000L

        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} scale={1}")
        fun variants() = listOf(true, false).flatMap { dark -> listOf(100, 130).map { arrayOf<Any>(dark, it) } }
    }

    @get:Rule(order = 0) val device = object : ExternalResource() {
        private val zone = TimeZone.getDefault()
        override fun before() {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val mode = if (dark) "night" else "notnight"
            RuntimeEnvironment.setQualifiers("en-rUS-w360dp-h780dp-$mode-xhdpi")
            RuntimeEnvironment.setFontScale(scale / 100f)
        }
        override fun after() = TimeZone.setDefault(zone)
    }
    @get:Rule(order = 1) val compose = createNamedComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var model: ChatViewModel

    @After fun stopModel() {
        if (::model.isInitialized) model.viewModelScope.cancel()
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(
                    LocalNow provides { NOW },
                    LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true),
                    LocalAppearanceController provides AppearanceController(AppearancePrefs()) {},
                    content = content
                )
            }
        }
    }

    private fun launch(configured: Boolean = true, withReply: Boolean = false) {
        val config = if (configured) RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local") else RelayConfig()
        val chat = Conversation(
            "tea", "Making iced tea", NOW - 120_000, NOW - 60_000, modelId = config.modelId,
            preferredConnection = ChatConnectionPreference.capture(config),
            messages = listOf(
                ChatMessage("question", "tea", MessageRole.USER, "How do I keep iced tea from getting watery?", NOW - 120_000),
                ChatMessage("reply", "tea", MessageRole.ASSISTANT,
                    "Freeze some of the tea in an ice tray.\n\nUse the **tea cubes** in your next glass. As they melt, the tea stays strong.",
                    NOW - 60_000, config.modelId)
            )
        )
        model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = if (withReply) listOf(chat) else emptyList()
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = config
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "Ready")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): Nothing = error("Screen fixtures cannot send messages")
            },
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE), clock = { NOW }
        )
        // Finish loading the fixture before the first composition reads it.
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !model.uiState.value.isLoading
        }
        compose.runOnUiThread {
            if (withReply) model.selectConversation(chat.id) else model.createNewConversation()
        }
        show { ChatScreen(model) }
        compose.waitForIdle()
    }

    private fun settingsPage(configured: Boolean = true) {
        launch(configured)
        compose.onNodeWithContentDescription(app.getString(R.string.ui_more_options)).performClick()
        compose.onNode(hasText(app.getString(R.string.studio_settings)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun modelsPage(configured: Boolean) {
        settingsPage(configured)
        compose.onNode(hasText(app.getString(R.string.studio_settings_models), substring = true) and hasClickAction())
            .performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun emptyChat() {
        launch()
        compose.onNodeWithText(app.getString(R.string.ui_add_a_stack_of_screenshots)).assertIsDisplayed()
        compare("empty-chat")
    }

    @Test fun chatReply() {
        launch(withReply = true)
        compose.onNodeWithText("Freeze some", substring = true).assertIsDisplayed()
        compare("chat-reply")
    }

    @Test fun firstRun() {
        launch(configured = false)
        compose.onNodeWithText("Welcome to Pagoda").assertIsDisplayed()
        compare("first-run")
    }

    @Test fun settings() {
        settingsPage()
        compose.onNodeWithText(app.getString(R.string.studio_settings_search)).assertIsDisplayed()
        compare("settings")
    }

    @Test fun models() {
        modelsPage(configured = true)
        compose.onNodeWithText(app.getString(R.string.ui_all_providers)).assertIsDisplayed()
        compare("models")
    }

    @Test fun providers() {
        modelsPage(configured = false)
        compose.onNodeWithText(app.getString(R.string.ui_choose_a_provider)).assertIsDisplayed()
        compare("providers")
    }

    @Test fun remoteFleet() = runBlocking {
        withTimeout(30_000) {
            DeskTestPeer().use { pc ->
                val controller = DeskController(this, object : DeskStorage {
                    override val generation = 0L
                    override fun load(): DeskPair? = null
                    override fun save(pair: DeskPair, expectedGeneration: Long) = Unit
                    override fun forget() = Unit
                }, fleetRefreshMs = 60_000)
                suspend fun ready() {
                    while (controller.busy) delay(10)
                    assertEquals(null, controller.problem)
                }
                val host = async(Dispatchers.IO) {
                    pc.accept {
                        answerHeartbeats = true
                        read("tasks.list")
                        reply("[]")
                        read("fleet.list")
                        reply("""[{"id":"notes","title":"Check the links in the guide","status":"running",
                            "turns":2,"maxTurns":8,"healthNote":"On track","updated":1}]""")
                        expectClose()
                    }
                }
                try {
                    controller.load()
                    ready()
                    controller.connect(pc.offer, pc.target.address)
                    ready()
                    controller.showFleet(true)
                    ready()
                    show {
                        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
                            Column {
                                DeskTopBar(controller, {}, {})
                                DeskFleetPanel(controller)
                            }
                        }
                    }
                    compose.onNodeWithText("Check the links in the guide", substring = true).assertIsDisplayed()
                    compare("remote-fleet")
                } finally { controller.disconnect() }
                host.await()
            }
        }
        Unit
    }

    private fun compare(screen: String) {
        val name = "$screen-${if (dark) "dark" else "light"}-$scale"
        val folder = File("build/reports/screen-goldens").apply { mkdirs() }
        val image = compose.phoneBitmap()
        val actual = try {
            File(folder, "$name.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            // Hash the dimensions and ARGB values so PNG compression can vary.
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            val bytes = ByteBuffer.allocate(8 + pixels.size * 4).putInt(image.width).putInt(image.height)
            bytes.asIntBuffer().put(pixels)
            MessageDigest.getInstance("SHA-256").digest(bytes.array()).toHexString()
        } finally { image.recycle() }
        val line = "$actual  $name"
        File(folder, "$name.sha256").writeText("$line\n")
        val expected = checkNotNull(javaClass.getResourceAsStream("/screen-goldens.sha256"))
            .bufferedReader().useLines { rows -> rows.singleOrNull { it.endsWith("  $name") } }
        assertEquals("Review build/reports/screen-goldens/$name.png", expected, line)
    }
}
