package com.hydrogen.ai.ui

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Looper
import android.speech.RecognitionService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.VerificationState
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.HttpGoogleAiStudioBackend
import com.hydrogen.ai.network.ModelListResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.RoutingChatBackend
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowClipboardManager

/** Counts every read of what was copied. Asking only whether something is there does not count. */
@Implements(ClipboardManager::class)
class CountingClipboard : ShadowClipboardManager() {
    @Implementation
    override fun getPrimaryClip(): ClipData? {
        reads.incrementAndGet()
        return super.getPrimaryClip()
    }

    companion object { val reads = AtomicInteger() }
}

/** The whole first run on the real screen, with a made-up key and a service that only counts calls. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi", shadows = [CountingClipboard::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstRunFlowTest {
    @get:Rule val compose = createNamedEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val configs get() = SharedPrefsRelayConfigStore(app)
    private val keys = InMemoryRelayCredentialStore()
    /** Every way the app can reach a service, whatever it was for. */
    private val calls = CopyOnWriteArrayList<String>()
    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult {
            calls += "check"
            return RelayHealthResult.Reachable(true, "Ready")
        }
        override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult {
            calls += "models"
            return ModelListResult.Success(listOf("demo-local"))
        }
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            calls += "send"
            requests += request
            return ChatDispatchResult.Success("Demo reply", request.modelId, wasStreamed = false)
        }
    }
    private val requests = CopyOnWriteArrayList<ChatDispatchRequest>()
    private lateinit var host: ActivityScenario<ComponentActivity>
    private lateinit var model: ChatViewModel

    @Before fun forgetEarlierReads() { CountingClipboard.reads.set(0) }

    @After fun close() {
        host.close()
        model.viewModelScope.cancel()
    }

    private fun show() = host.onActivity { it.setContent { HydrogenAITheme(darkTheme = true) { ChatScreen(model) } } }

    private fun launch(service: ChatBackend = backend) {
        host = ActivityScenario.launch(ComponentActivity::class.java)
        model = ChatViewModel(FileConversationStore(folder.root), configs, keys, service, draftStore = FileChatDraftStore(folder.root))
        show()
        until("Chats loaded") { !model.uiState.value.isLoading }
        shown("Welcome to Pagoda")
    }

    private fun until(what: String, condition: () -> Boolean) = compose.waitUntil(what, 15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
    private fun shown(text: String) = until("\"$text\" is shown") { count(text) > 0 }
    private fun tap(text: String) {
        val target = hasText(text) and hasClickAction()
        until("\"$text\" can be tapped") { compose.onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        if (compose.onAllNodes(target and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(target).performScrollTo()
        }
        compose.onNode(target).performClick()
        compose.waitForIdle()
    }
    private fun SemanticsNode.everything(): List<SemanticsNode> = listOf(this) + children.flatMap { it.everything() }
    private fun copy(text: String) = app.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Demo", text))
    private fun started(): Intent? = shadowOf(app).nextStartedActivity
    private fun askedFor(): List<String> {
        var asked = emptyList<String>()
        host.onActivity { asked = shadowOf(it).lastRequestedPermission?.requestedPermissions?.toList().orEmpty() }
        return asked
    }
    /** Away in the browser and back. */
    private fun comeBack() {
        host.moveToState(Lifecycle.State.CREATED)
        host.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test fun privacyIsReadableInOrbitBeforeChoosingAService() {
        launch()
        tap("Privacy and data")
        shown("Read the privacy policy")
        assertNull("The first-run link must not open a browser", started())
        assertTrue("Reading disclosures must not contact a provider", calls.isEmpty())
        assertFalse(model.uiState.value.hasToken)
        assertEquals(0, CountingClipboard.reads.get())
        assertTrue(askedFor().isEmpty())
    }

    @Test fun geminiOpensTheKeyPageAndTheClipboardWaitsForPasteKey() {
        copy(KEY)
        launch()
        tap(GEMINI)
        val page = checkNotNull(started())
        assertEquals(Intent.ACTION_VIEW, page.action)
        assertEquals("https://aistudio.google.com/apikey", page.dataString)
        assertTrue("Asks for a Custom Tab", page.extras!!.containsKey(CUSTOM_TAB_SESSION))
        comeBack()
        shown("Copy your key on the page that opened. Then come back and tap Paste key.")
        assertEquals("Coming back must not read the clipboard", 0, CountingClipboard.reads.get())

        // What Google may do with free-tier chats is on the same page as the key, before anything is saved.
        compose.onNodeWithText("On the free tier, Google may use and review your messages", substring = true).performScrollTo().assertIsDisplayed()
        tap("Paste key")
        assertEquals(1, CountingClipboard.reads.get())
        shown("Key added and hidden. It is saved when you choose Save below.")
        val field = compose.onNode(hasSetTextAction() and hasText("Gemini API key")).fetchSemanticsNode().config
        assertTrue("A screen reader treats it as a password", SemanticsProperties.Password in field)
        val seen = compose.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { it.everything() }.flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text)
        }
        assertTrue("The key is never on screen", seen.none { KEY in it })
        assertFalse("Pasting does not save", model.uiState.value.hasToken)
        assertNull("The page opens once", started())

        tap("Save and close")
        until("Gemini is ready") { model.uiState.value.readiness.configured }
        assertEquals(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, configs.loadConfig().route)
        assertEquals("gemini-3.5-flash-lite", configs.loadConfig().modelId)
        assertEquals(KEY, keys.getToken(configs.loadConfig()))
        // The key is tried once, on the chosen model, the way a chat would use it.
        until("The new key was tested") { !model.uiState.value.isCheckingHealth && calls.isNotEmpty() }
        assertEquals(listOf("send"), calls.toList())
        assertEquals(configs.loadConfig().modelId, requests.single().modelId)
        assertEquals(1, requests.single().completionTokenBudget)
        assertEquals("Nothing from a chat goes along", listOf("Hi"), requests.single().messages.map { it.content })
        assertEquals(VerificationState.PASS, model.uiState.value.readiness.textGeneration)
        assertTrue("The test is not part of a chat", model.uiState.value.activeConversation?.messages.orEmpty().isEmpty())

        val box = hasContentDescription("Message") and hasSetTextAction()
        until("The message box is ready") { compose.onAllNodes(box).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(box).performTextInput("First question")
        assertEquals("Typing must not send", 1, requests.size)
        compose.onNodeWithContentDescription("Send message").performClick()
        until("The first answer is saved on disk") {
            runBlocking { FileConversationStore(folder.root).loadConversations() }.any { chat ->
                chat.messages.lastOrNull()?.content == "Demo reply"
            }
        }
        assertEquals("gemini-3.5-flash-lite", requests.last().modelId)
        assertEquals("First question", requests.last().messages.last().content)
    }

    @Test fun aKeyThatCannotChatIsSaidInTheChatAfterSetupCloses() {
        copy(KEY)
        val refusing = object : ChatBackend by backend {
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = ChatDispatchResult.Failure(
                ProviderError(ProviderErrorCategory.UNAUTHORIZED_UPSTREAM_401, 401, "Google didn’t accept this key.", sourceLayer = "upstream_google"))
        }
        launch(refusing)
        tap(GEMINI)
        tap("Paste key")
        tap("Save and close")
        shown("Google didn’t accept this key.")
        assertEquals(VerificationState.FAIL, model.uiState.value.readiness.authenticated)
    }

    @Test fun setupIsStillThereWhenAndroidClosedOrbitBehindTheBrowser() {
        launch()
        tap(GEMINI)
        checkNotNull(started())
        host.recreate()
        show()
        shown("Paste key")
        shown("Copy your key on the page that opened. Then come back and tap Paste key.")
        compose.onNode(hasText("Model ID") and hasSetTextAction()).performScrollTo()
            .assertTextContains("gemini-3.5-flash-lite")
        assertNull("The page must not open again", started())
        assertEquals(0, CountingClipboard.reads.get())
    }

    @Test fun pasteKeySaysWhenThereIsNothingUsefulToPaste() {
        launch()
        tap(GEMINI)
        tap("Paste key")
        shown("There is no text to paste. Copy your key first.")
        for (other in listOf("See you at the station at nine", "https://aistudio.google.com/apikey")) {
            copy(other)
            tap("Paste key")
            shown("That doesn’t look like a key, so nothing was added. Copy only the key and try again.")
            assertEquals("Copied text is not repeated on screen", 0, count(other))
        }
        tap("Save and close")
        shown("Paste an API key for Google Gemini first.")
        assertFalse(model.uiState.value.readiness.configured)
        assertTrue(calls.isEmpty())
    }

    @Test fun pasteKeyWorksFromAKeyboard() {
        copy(KEY)
        launch()
        tap(GEMINI)
        // The sheet is its own window. Move it out of touch mode before using the keyboard.
        val sheet = compose.onNodeWithText("Paste key").performScrollTo().fetchSemanticsNode().root as ViewRootForTest
        compose.runOnIdle { sheet.view.requestFocusFromTouch() }
        compose.onNodeWithText("Paste key").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithText("Paste key").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        shown("Key added and hidden. It is saved when you choose Save below.")
        compose.onNodeWithText("Paste key").assertIsFocused()
    }

    @Test fun withoutABrowserTheAddressIsOnScreen() {
        shadowOf(app).checkActivities(true)
        launch()
        tap(GEMINI)
        shown("No browser on this phone can open the key page. On another device, go to aistudio.google.com/apikey.")
        compose.onNodeWithText("Paste key").assertExists()
    }

    @Test fun openRouterStartsOnAFreeModelAndOpensNoPageByItself() {
        launch()
        tap("OpenRouter free models")
        tap("Paste a key instead")
        shown("OpenRouter API key")
        assertNull(started())
        compose.onNodeWithText("Companies behind free models may keep what you send", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("openrouter/free")).assertExists()
        tap("Get a key from OpenRouter")
        assertEquals("https://openrouter.ai/keys", started()?.dataString)
        shown("Copy your key on the page that opened. Then come back and tap Paste key.")
        assertEquals(0, CountingClipboard.reads.get())
        assertTrue(calls.isEmpty())
    }

    @Test fun ownPhotosWaitForSetupAndSendNothing() {
        launch()
        tap("See an example")
        tap("Try it with your own photos")
        shown("Choose a provider")
        assertNull("No picker over setup", started())
        tap("More: local servers and custom")
        tap("LM Studio")
        compose.onNode(hasText("Model ID") and hasSetTextAction()).performScrollTo().performTextReplacement("demo-local")
        tap("Save and close")
        until("A model is ready") { model.uiState.value.readiness.configured }
        var picker: Intent? = null
        until("The photo picker opened") { picker = picker ?: started(); picker != null }
        assertEquals(Intent.ACTION_GET_CONTENT, picker!!.action)
        assertEquals("image/*", picker!!.type)
        assertTrue(calls.isEmpty())
        assertTrue(model.uiState.value.activeConversation?.messages.orEmpty().isEmpty())
    }

    @Test fun leavingSetupUnfinishedOpensNoPhotoPicker() {
        launch()
        tap("See an example")
        tap("Try it with your own photos")
        shown("Choose a provider")
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        until("Setup closed") { count("Choose a provider") == 0 }
        compose.waitForIdle()
        assertNull(started())
        shown("Welcome to Pagoda")
    }

    /** The app's own network code, on a phone where every connection is noted and refused before it opens. */
    @Test fun nothingLeavesThePhoneBeforeAKeyOrLocalModelIsSet() {
        val dialled = CopyOnWriteArrayList<URI>()
        val usual = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                dialled += uri
                throw IllegalStateException("No connections in this test")
            }
            override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) = Unit
        })
        try {
            runCatching { URL("http://nobody.invalid/").openConnection().connect() }
            assertEquals("The test notices a connection", 1, dialled.size)
            dialled.clear()

            launch(RoutingChatBackend(HttpGeminiHydrogenRelayBackend(), HttpGoogleAiStudioBackend()))
            // No model at all. Typing waits for one, but text shared from another app can already be in the box.
            sendAndExpectSetup()

            tap(GEMINI)
            for (button in listOf("Find models for this key", "Save and test", "Save and close")) tap(button)
            shown("Paste an API key for Google Gemini first.")
            assertTrue("Without a key nothing may leave the phone: $dialled", dialled.isEmpty())
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)

            // A service is chosen, but its key is gone.
            compose.runOnIdle {
                model.saveRelaySettings(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "gemini-4-hydrogen", null, 120_000, 0,
                    streamingEnabled = true, rememberTokenInKeystore = true, webSearchEnabled = false)
            }
            sendAndExpectSetup()
            assertTrue("Without a key nothing may leave the phone: $dialled", dialled.isEmpty())
        } finally {
            ProxySelector.setDefault(usual)
        }
    }

    private fun sendAndExpectSetup() {
        compose.runOnIdle { model.updateDraft("What is in my notes?") }
        compose.onNodeWithContentDescription("Send message").assertIsEnabled().performClick()
        fun last() = model.uiState.value.activeConversation?.messages?.lastOrNull()
        until("Pagoda says it is not set up") { last()?.error?.category == ProviderErrorCategory.UNCONFIGURED }
        compose.runOnIdle { model.createNewConversation() }
        until("A new chat opened") { model.uiState.value.activeConversation?.messages.orEmpty().isEmpty() }
    }

    @Test fun aLocalModelGetsTheFirstMessageOnlyWhenSendIsTapped() {
        launch()
        tap("More providers")
        tap("More: local servers and custom")
        tap("LM Studio")
        compose.onNode(hasText("Model ID") and hasSetTextAction()).performScrollTo().performTextReplacement("demo-local")
        tap("Save and close")
        until("A model is ready") { model.uiState.value.readiness.configured }
        val box = hasContentDescription("Message") and hasSetTextAction()
        until("The message box is ready") { compose.onAllNodes(box).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(box).performTextInput("What is in my notes?")
        assertTrue("Saving and typing are not sending: $calls", calls.isEmpty())
        compose.onNodeWithContentDescription("Send message").performClick()
        until("The message went to the model that was set") { calls.toList() == listOf("send") }
    }

    private fun addRecognizer() {
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE),
            ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = app.packageName; name = "DemoSpeech" } })
    }

    @Test fun theMicrophoneIsAskedForOnlyWhenDictationIsPicked() {
        addRecognizer()
        launch()
        assertTrue("App start asked for ${askedFor()}", askedFor().isEmpty())
        tap("See an example")
        compose.onNodeWithContentDescription("Close example").performClick()
        tap(GEMINI)
        comeBack()
        host.recreate()
        show()
        shown("Paste key")
        assertTrue("First run asked for ${askedFor()}", askedFor().isEmpty())
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        until("Setup closed") { count("Paste key") == 0 }
        compose.onNodeWithContentDescription("Dictate").performClick()
        compose.waitForIdle()
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), askedFor())
    }

    @Test fun theMicrophoneIsAskedForOnlyAfterVoiceChatIsChosen() {
        addRecognizer()
        launch()
        compose.onNodeWithContentDescription("Start voice chat").performClick()
        shown("Hands-free")
        assertTrue("Opening the choice asked for ${askedFor()}", askedFor().isEmpty())
        tap("Hands-free")
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), askedFor())
    }

    private companion object {
        const val GEMINI = "Get a free Gemini key"
        const val KEY = "AQ.made-up-key-for-this-test-0001"
    }
}
