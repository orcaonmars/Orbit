package com.hydrogen.ai.ui

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.update.LocalUpdateCheck
import com.hydrogen.ai.update.UpdateCheck
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The question and the switch on the real screens, with a made-up GitHub that only counts requests. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class UpdateNoticeTest {
    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val compose = createNamedComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var calls = 0
    private val shown = mutableListOf<String>()
    private lateinit var updates: UpdateCheck
    private val question = "Check GitHub for new versions?"
    private val yes = "Check for new versions"
    private val no = "Don’t check"

    @Before fun prepare() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        updates = UpdateCheck(
            app.getSharedPreferences(UpdateCheck.PREFS, Context.MODE_PRIVATE), "1.2.0", newest = { calls++; "v1.3.0" }
        ) { shown += it; true }
    }

    private fun chat(quickAction: QuickAction? = null, dark: Boolean = true, steps: () -> Unit) {
        val model = ChatViewModel(
            FileConversationStore(folder.root),
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit) = error("No service")
            },
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE)
        )
        try {
            compose.setContent {
                HydrogenAITheme(darkTheme = dark) {
                    UpdateCheckEffect(updates)
                    CompositionLocalProvider(
                        LocalUpdateCheck provides updates,
                        LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)
                    ) { ChatScreen(model, quickAction = quickAction) }
                }
            }
            until { !model.uiState.value.isLoading }
            compose.waitForIdle()
            steps()
        } finally {
            model.viewModelScope.cancel()
        }
    }

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        ready()
    }

    private fun settings(dark: Boolean = true, query: String = "") = compose.setContent {
        HydrogenAITheme(darkTheme = dark) {
            UpdateCheckEffect(updates)
            CompositionLocalProvider(LocalUpdateCheck provides updates) {
                StudioSettingsScreen(
                    query = TextFieldValue(query), onQueryChange = {}, onPersonal = {}, onMemory = {}, onModels = {},
                    onAppearance = {}, onPrivacy = {}, onDesktop = {}, onAbout = {}, onBackup = {}, onRestore = {},
                    onExportMarkdown = {}, onDismiss = {}
                )
            }
        }
    }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "updates").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun theFirstRunQuestionHasNoDefaultAndNoSendsNothing() = chat {
        compose.onNodeWithText(question).assertIsDisplayed()
        for (answer in listOf(yes, no)) {
            val button = compose.onNodeWithText(answer).assertHeightIsAtLeast(48.dp).fetchSemanticsNode()
            assertNull(button.config.getOrNull(SemanticsProperties.Selected))
            assertNull(button.config.getOrNull(SemanticsProperties.Focused)?.takeIf { it })
        }
        assertEquals(0, calls)
        keep("question-night")
        compose.onNodeWithText(no).performClick()
        compose.onNodeWithText(question).assertDoesNotExist()
        assertEquals(false, updates.state.value.allowed)
        assertEquals(0, calls)
    }

    @Test fun yesChecksOnceAndTellsTheUser() = chat(dark = false) {
        keep("question-paper")
        compose.onNodeWithText(yes).performClick()
        until { shown.isNotEmpty() }
        compose.onNodeWithText(question).assertDoesNotExist()
        assertEquals(1, calls)
        assertEquals(listOf("1.3.0"), shown)
    }

    @Test fun someoneWhoCameToDoOneThingIsNotAsked() = chat(QuickAction.NEW_CHAT) {
        compose.onNodeWithText(question).assertDoesNotExist()
        assertNull(updates.state.value.allowed)
    }

    @Test fun theQuestionFitsAtLargeTextOnASmallPhone() {
        var answer: Boolean? = null
        compose.atLargeType { UpdateQuestion { answer = it } }
        compose.onNodeWithText(question).assertTextFits()
        compose.onNodeWithText(yes).assertIsDisplayed().assertTextFits()
        compose.onNodeWithText(no).assertIsDisplayed().assertTextFits()
        keep("question-200")
        compose.onNodeWithText(yes).performClick()
        assertEquals(true, answer)
    }

    @Test fun theSettingsSwitchTurnsItOnAndOff() {
        settings()
        val row = isToggleable() and hasText(yes)
        compose.onNode(row).performScrollTo().assertIsOff().assertHeightIsAtLeast(48.dp).performClick()
        until { shown.isNotEmpty() }
        compose.onNodeWithText("Orbit 1.3.0 is available").performScrollTo().assertIsDisplayed()
        compose.onNode(row).performScrollTo()
        keep("settings-night")
        compose.onNodeWithText("Orbit 1.3.0 is available").performClick()
        assertEquals("https://github.com/orcaonmars/Orbit/releases/latest", shadowOf(app).nextStartedActivity.dataString)
        compose.onNode(row).performScrollTo().assertIsOn().performClick()
        compose.onNodeWithText("Orbit 1.3.0 is available").assertDoesNotExist()
        assertEquals(false, updates.state.value.allowed)
        assertEquals(1, calls)
    }

    @Test fun searchFindsTheSwitch() {
        settings(query = "update")
        compose.onNodeWithText(yes).assertIsDisplayed()
        compose.onNodeWithText("Appearance").assertDoesNotExist()
    }
}
