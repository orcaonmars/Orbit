package com.hydrogen.ai.ui

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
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
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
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
import org.junit.Assert.assertTrue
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
    private val question = "Check GitHub once a day for a new Pagoda?"
    private val yes = "Check daily"
    private val no = "Not now"
    private val switch = "Check for new versions"

    @Before fun prepare() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        updates = UpdateCheck(
            app.getSharedPreferences(UpdateCheck.PREFS, Context.MODE_PRIVATE), "1.2.0", newest = { calls++; "v1.3.0" }
        ) { shown += it; true }
    }

    private val gemini = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-3-flash")

    private fun chat(
        quickAction: QuickAction? = null, dark: Boolean = true, replies: Int = 3, opens: Int = 2, connected: Boolean = true,
        steps: () -> Unit
    ) {
        repeat(opens) { updates.opened() }
        val store = FileConversationStore(folder.root)
        if (replies > 0) kotlinx.coroutines.runBlocking { store.saveConversations(listOf(Conversation(
            id = "chat", title = "Tea", createdAtEpochMs = 1, updatedAtEpochMs = 1,
            preferredConnection = ChatConnectionPreference.capture(gemini),
            messages = (1..replies).flatMap {
                listOf(
                    ChatMessage("q$it", "q$it", MessageRole.USER, "Question $it", it * 2L),
                    ChatMessage("a$it", "q$it", MessageRole.ASSISTANT, "Reply $it", it * 2L + 1)
                )
            }
        ))) }
        val model = ChatViewModel(
            store,
            object : RelayConfigStore {
                override fun loadConfig() = if (connected) gemini else RelayConfig()
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore().apply { if (connected) setToken(gemini, "test-key") },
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

    @Test fun theQuestionIsANoticeAndNotNowSendsNothing() = chat {
        until { compose.onAllNodesWithText(question).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Reply 3").assertIsDisplayed()
        for (answer in listOf(yes, no)) compose.onNodeWithText(answer).assertIsDisplayed().assertTouchHeightIsEqualTo(48.dp)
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

    @Test fun nobodyIsAskedOnTheFirstRun() = chat(opens = 1) { notAsked() }

    @Test fun nobodyIsAskedBeforeThreeReplies() = chat(replies = 2) { notAsked() }

    @Test fun nobodyIsAskedBeforeAModelIsSetUp() = chat(connected = false) { notAsked() }

    @Test fun someoneWhoCameToDoOneThingIsNotAsked() = chat(QuickAction.NEW_CHAT) { notAsked() }

    private fun notAsked() {
        compose.onNodeWithText(question).assertDoesNotExist()
        assertNull(updates.state.value.allowed)
    }

    @Test fun androidIsAskedForNotificationsOnlyWhenANewVersionIsFound() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        var found = false
        var now = 1_800_000_000_000L
        updates = UpdateCheck(app.getSharedPreferences(UpdateCheck.PREFS, Context.MODE_PRIVATE), "1.2.0", { now },
            { calls++; if (found) "v1.3.0" else "v1.2.0" }) { shown += it; true }
        compose.setContent { UpdateCheckEffect(updates) }
        compose.runOnIdle { updates.allow(true) }
        until { calls == 1 }
        compose.waitForIdle()
        assertTrue(updates.state.value.available == null && !askedAlready())
        found = true
        now += 24 * 60 * 60 * 1000L
        compose.runOnIdle { updates.allow(false) }
        compose.waitForIdle()
        compose.runOnIdle { updates.allow(true) }
        until { askedAlready() }
        assertEquals(2, calls)
    }

    private fun askedAlready() = app.getSharedPreferences(UpdateCheck.PREFS, Context.MODE_PRIVATE).getBoolean("asked_permission", false)

    @Test fun theQuestionFitsAtLargeTextOnASmallPhone() {
        var answer: Boolean? = null
        compose.atLargeType { ChatNotices { room -> NoticeStack(listOf(updateNotice { answer = it }), room) } }
        for (text in listOf(question, yes, no)) compose.onNodeWithText(text).assertIsDisplayed().assertTextFits()
        keep("question-200")
        compose.onNodeWithText(yes).performClick()
        assertEquals(true, answer)
    }

    @Test fun theSettingsSwitchTurnsItOnAndOff() {
        settings()
        val row = isToggleable() and hasText(switch)
        compose.onNode(row).performScrollTo().assertIsOff().assertHeightIsAtLeast(48.dp).performClick()
        until { shown.isNotEmpty() }
        compose.onNodeWithText("Pagoda 1.3.0 is available").performScrollTo().assertIsDisplayed()
        compose.onNode(row).performScrollTo()
        keep("settings-night")
        compose.onNodeWithText("Pagoda 1.3.0 is available").performClick()
        assertEquals("https://github.com/orcaonmars/Orbit/releases/latest", shadowOf(app).nextStartedActivity.dataString)
        compose.onNode(row).performScrollTo().assertIsOn().performClick()
        compose.onNodeWithText("Pagoda 1.3.0 is available").assertDoesNotExist()
        assertEquals(false, updates.state.value.allowed)
        assertEquals(1, calls)
    }

    @Test fun searchFindsTheSwitch() {
        settings(query = "update")
        compose.onNodeWithText(switch).assertIsDisplayed()
        compose.onNodeWithText("Appearance").assertDoesNotExist()
    }
}
