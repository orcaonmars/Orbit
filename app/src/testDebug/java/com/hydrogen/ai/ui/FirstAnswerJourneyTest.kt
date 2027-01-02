package com.hydrogen.ai.ui

import android.app.Application
import android.os.Looper
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsAppVersionStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.OpenRouterReturn
import com.hydrogen.ai.network.OpenRouterSignIn
import com.hydrogen.ai.network.OpenRouterSignInApi
import com.hydrogen.ai.network.ModelListResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ondevice.PhoneAnswer
import com.hydrogen.ai.ondevice.PhoneDownload
import com.hydrogen.ai.ondevice.PhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real first-run screen and real storage, without a phone model, browser account or network service. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
class FirstAnswerJourneyTest {
    @get:Rule val compose = createNamedEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val keys = InMemoryRelayCredentialStore()
    private val configs get() = SharedPrefsRelayConfigStore(app)
    private val hostedCalls = CopyOnWriteArrayList<String>()
    private val hostedModels = CopyOnWriteArrayList<Pair<String, String?>>()
    private val pages = CopyOnWriteArrayList<String>()
    private val exchanges = CopyOnWriteArrayList<String>()
    private val limitChecks = CopyOnWriteArrayList<String>()
    private var capConfirmed = true
    private val signIn = OpenRouterSignIn(object : OpenRouterSignInApi {
        override suspend fun exchange(code: String, verifier: String): String? {
            exchanges += code
            return ROUTER_KEY.takeIf { code == ONE_TIME_CODE }
        }
        override suspend fun confirmLimit(key: String): Boolean {
            limitChecks += key
            return key == ROUTER_KEY && capConfirmed
        }
    })
    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult {
            hostedCalls += "health"
            return RelayHealthResult.Reachable(true, "Fixture ready")
        }
        override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult {
            hostedCalls += "models"
            return ModelListResult.Success(listOf("openrouter/free"))
        }
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            hostedModels += request.modelId to bearerToken
            hostedCalls += request.messages.last().content
            return ChatDispatchResult.Success(HOSTED_REPLY, request.modelId, wasStreamed = false)
        }
    }

    // Observe, never drive the save. A second reader polling conversations.json can hold the file
    // open during its atomic replacement on Windows. Wait for the real store's write to return.
    private val persisted = CompletableDeferred<Unit>()
    private fun recordingStore(): ConversationStore {
        val file = FileConversationStore(folder.root)
        return object : ConversationStore by file {
            override suspend fun saveConversations(conversations: List<Conversation>) {
                try {
                    file.saveConversations(conversations)
                } catch (failure: Exception) {
                    persisted.completeExceptionally(failure)
                    throw failure
                }
                if (conversations.any { chat -> chat.messages.any { message ->
                        message.role == MessageRole.ASSISTANT && message.status == MessageStatus.COMPLETED &&
                            (message.content == PHONE_REPLY || message.content == HOSTED_REPLY)
                    } }) persisted.complete(Unit)
            }
        }
    }
    private var host: ActivityScenario<ComponentActivity>? = null
    private lateinit var model: ChatViewModel

    private class TestPhone(
        var availability: PhoneModelStatus = PhoneModelStatus.AVAILABLE,
        val respond: suspend (String) -> PhoneAnswer = { PhoneAnswer.Text(PHONE_REPLY) }
    ) : PhoneModel {
        val questions = CopyOnWriteArrayList<String>()
        val downloads = AtomicInteger()
        val probes = AtomicInteger()
        val allowDownload = CompletableDeferred<Unit>()
        override suspend fun status(): PhoneModelStatus {
            probes.incrementAndGet()
            return availability
        }
        override fun download(): Flow<PhoneDownload> = flow {
            downloads.incrementAndGet()
            emit(PhoneDownload.Progress(1_048_576L, 8_388_608L))
            allowDownload.await()
            availability = PhoneModelStatus.AVAILABLE
            emit(PhoneDownload.Ready)
        }
        override suspend fun answer(prompt: String): PhoneAnswer {
            questions += prompt
            return respond(prompt)
        }
        override fun close() = Unit
    }

    private fun launch(phone: PhoneModel?) {
        host = ActivityScenario.launch(ComponentActivity::class.java).also { activity ->
            activity.onActivity {
                model = ChatViewModel(recordingStore(), configs, keys, backend, appVersionStore = SharedPrefsAppVersionStore(app))
                it.setContent {
                    CompositionLocalProvider(
                        LocalFirstPhoneFactory provides { _, _ -> phone },
                        LocalFirstRouterFactory provides { signIn },
                        LocalFirstBrowser provides { _, url -> pages.add(url) }
                    ) {
                        HydrogenAITheme(darkTheme = true) { ChatScreen(model) }
                    }
                }
            }
        }
        until("Chat history loaded") { !model.uiState.value.isLoading }
    }

    @After fun close() {
        OpenRouterReturn.clear()
        host?.close()
        if (::model.isInitialized) model.viewModelScope.cancel()
    }

    private fun until(what: String, condition: () -> Boolean) = compose.waitUntil(what, 15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun shown(matcher: SemanticsMatcher) = until(matcher.description) {
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    private fun tap(text: String) {
        val target = hasText(text) and hasClickAction()
        shown(target)
        if (compose.onAllNodes(target and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(target).performScrollTo()
        }
        compose.onNode(target).performClick()
    }
    private fun askPhone() {
        val field = hasSetTextAction() and hasText("Your question")
        shown(field)
        compose.onNode(field).performTextInput(QUESTION)
        tap("Ask on this phone")
    }
    private fun savedTurns() = runBlocking {
        FileConversationStore(folder.root).loadConversations().map { chat -> chat.messages.map { it.role to it.content } }
    }

    @Test fun firstAnswerIsSavedAndSurvivesAColdReopenWithoutSendingItAgain() {
        val phone = TestPhone()
        launch(phone)
        shown(hasText("Check this phone"))
        assertEquals("SDK was not probed before consent", 0, phone.probes.get())
        tap("Check this phone")
        askPhone()
        val expected = listOf(MessageRole.USER to QUESTION, MessageRole.ASSISTANT to PHONE_REPLY)
        until("The real history writer finished") { persisted.isCompleted }
        runBlocking { persisted.await() } // Propagate the original filesystem error, if any.
        assertTrue("Both turns reached the ordinary file", expected in savedTurns())
        assertEquals(listOf(QUESTION), phone.questions.toList())
        host!!.close()
        host = null
        model.viewModelScope.cancel()
        launch(phone)
        shown(hasText(PHONE_REPLY))
        val stored = requireNotNull(model.uiState.value.activeConversation).messages
        assertTrue(stored.first().spend.isEmpty())
        assertEquals(listOf(SpendReceipt("Offline", estimatedNanoUsd = 0L)), stored.last().spend)
        assertEquals(0L, PhotoJobCost.spentNanoUsd(stored))
        assertEquals(0, PhotoJobCost.unpricedRequests(stored))
        assertEquals("Opening a saved chat cannot repeat inference", listOf(QUESTION), phone.questions.toList())
        assertTrue("Local means no hosted request", hostedCalls.isEmpty())
    }

    @Test fun unavailablePhoneKeepsHostedChoicesAndNeverStartsADownload() {
        val phone = TestPhone(PhoneModelStatus.UNAVAILABLE)
        launch(phone)
        tap("Check this phone")
        until("Availability checked") { phone.probes.get() > 0 }
        shown(hasText("Get a free Gemini key"))
        compose.onNodeWithText("Ask on this phone").assertDoesNotExist()
        assertEquals(0, phone.downloads.get())
        assertTrue(phone.questions.isEmpty())
        assertTrue(hostedCalls.isEmpty())
    }

    @Test fun optionalDownloadReportsDeviceBytesAndDoesNotGenerateUntilRequested() {
        val phone = TestPhone(PhoneModelStatus.DOWNLOADABLE)
        launch(phone)
        tap("Check this phone")
        shown(hasText("Download model"))
        assertEquals(0, phone.downloads.get())
        assertTrue(phone.questions.isEmpty())
        tap("Download model")
        val done = Formatter.formatShortFileSize(app, 1_048_576L)
        val total = Formatter.formatShortFileSize(app, 8_388_608L)
        shown(hasText("Downloaded $done of $total"))
        assertEquals(1, phone.downloads.get())
        phone.allowDownload.complete(Unit)
        shown(hasText("Your question") and hasSetTextAction())
        assertTrue("Acquiring a model does not submit a question", phone.questions.isEmpty())
        askPhone()
        shown(hasText(PHONE_REPLY))
        assertEquals(listOf(QUESTION), phone.questions.toList())
        assertTrue(hostedCalls.isEmpty())
    }

    @Test fun previouslyConfiguredModelKeepsItsKeyAndSkipsFirstRun() {
        val existing = RelayConfig(baseUrl = "https://example.invalid/v1", modelId = "my-model")
        configs.saveConfig(existing)
        keys.setToken(existing, "previous-synthetic-key")
        val phone = TestPhone()
        launch(phone)
        assertEquals(existing, configs.loadConfig())
        assertEquals("previous-synthetic-key", keys.getToken(existing))
        compose.onNodeWithText("Check this phone").assertDoesNotExist()
        compose.onNodeWithText("OpenRouter free models").assertDoesNotExist()
        assertEquals(0, phone.probes.get())
        assertTrue(pages.isEmpty() && hostedCalls.isEmpty())
    }

    @Test fun aBusyPhoneDoesNotSendThePrivateQuestionToAnotherProvider() = fallback(PhoneAnswer.Busy)
    @Test fun aBatteryQuotaDoesNotSendThePrivateQuestionToAnotherProvider() = fallback(PhoneAnswer.BatteryQuota)

    private fun fallback(result: PhoneAnswer) {
        val phone = TestPhone { result }
        launch(phone)
        tap("Check this phone")
        askPhone()
        shown(hasText("Use a hosted provider") and hasClickAction())
        assertEquals(listOf(QUESTION), phone.questions.toList())
        assertTrue("No hidden handoff before tap", hostedCalls.isEmpty())
        assertTrue("An unanswered local question has no receipt", model.uiState.value.conversations
            .flatMap { it.messages }.all { it.spend.isEmpty() })
        tap("Use a hosted provider")
        until("Hosted setup kept the question as an unsent draft") { model.uiState.value.draftText == QUESTION }
        assertTrue("Choosing setup still isn't consent to send", hostedCalls.isEmpty())
        assertFalse(keys.hasToken(configs.loadConfig()))
    }

    @Test fun leavingBeforeTheLocalResponseCancelsItAndNeverWritesAPhantomAnswer() {
        val cancelled = CompletableDeferred<Unit>()
        val phone = TestPhone { try { awaitCancellation() } finally { cancelled.complete(Unit) } }
        launch(phone)
        tap("Check this phone")
        askPhone()
        until("Request reached the model") { phone.questions.size == 1 }
        host!!.moveToState(Lifecycle.State.CREATED)
        until("Backgrounding cancelled the active inference") { cancelled.isCompleted }
        host!!.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals("Foregrounding is not another Send gesture", listOf(QUESTION), phone.questions.toList())
        assertTrue(savedTurns().flatten().none { it.first == MessageRole.ASSISTANT })
        assertTrue(hostedCalls.isEmpty())
    }

    private fun openSignIn() {
        tap("OpenRouter free models")
        assertTrue("Nothing opens before Sign in", pages.isEmpty())
        tap("Sign in with OpenRouter")
    }
    private fun useOneTimeCode() {
        openSignIn()
        tap("Use a one-time code instead")
    }
    private fun enterCode(value: String) {
        val field = hasSetTextAction() and hasText("One-time code")
        shown(field)
        compose.onNode(field).performTextInput(value)
        tap("Connect OpenRouter")
    }

    @Test fun signInWithNoExistingKeyRequiresVerifiedLimitThenAnswersAnOrdinaryChat() {
        capConfirmed = false
        launch(null)
        assertTrue(pages.isEmpty())
        useOneTimeCode()
        val authPage = pages.last()
        assertFalse("A code to paste has no address to return to", authPage.contains("callback_url"))
        assertTrue(authPage.startsWith("https://openrouter.ai/auth?"))
        assertTrue(authPage.contains("key_label=Pagoda"))
        enterCode(ONE_TIME_CODE)
        shown(hasText("Check the limit again"))
        assertEquals(listOf(ONE_TIME_CODE), exchanges.toList())
        assertFalse(keys.hasToken(configs.loadConfig()))
        assertTrue(hostedCalls.isEmpty())
        capConfirmed = true
        tap("Check the limit again")
        until("Free route saved with the verified key") {
            val config = configs.loadConfig()
            config.modelId == "openrouter/free" && keys.getToken(config) == ROUTER_KEY
        }
        assertEquals("Recheck did not mint a second key", listOf(ONE_TIME_CODE), exchanges.toList())
        assertEquals(listOf(ROUTER_KEY, ROUTER_KEY), limitChecks.toList())
        val box = hasSetTextAction() and hasContentDescription("Message")
        shown(box)
        compose.onNode(box).performTextInput(QUESTION)
        assertFalse(hostedCalls.contains(QUESTION))
        compose.onNodeWithContentDescription("Send message").performClick()
        until("The real history writer finished") { persisted.isCompleted }
        runBlocking { persisted.await() }
        assertTrue("Hosted reply reached the ordinary file",
            listOf(MessageRole.USER to QUESTION, MessageRole.ASSISTANT to HOSTED_REPLY) in savedTurns())
        assertEquals(1, hostedCalls.count { it == QUESTION })
        assertEquals("openrouter/free" to ROUTER_KEY, hostedModels.last())
        assertTrue(savedTurns().flatten().none { it.second.contains(ONE_TIME_CODE) || it.second.contains(ROUTER_KEY) })
    }

    @Test fun theBrowserBringsTheCodeBackWithoutPasting() {
        launch(null)
        openSignIn()
        val page = android.net.Uri.parse(pages.single())
        val callback = requireNotNull(page.getQueryParameter("callback_url"))
        val state = requireNotNull(page.getQueryParameter("state"))
        shown(hasText("Finish in the browser.", substring = true))
        // Another app can open the same address, but doesn't know this sign-in's state.
        assertTrue(OpenRouterReturn.offer(app.packageName, "$callback?code=$ONE_TIME_CODE&state=guessed"))
        until("The wrong answer was dropped") { OpenRouterReturn.address.value == null }
        assertTrue(exchanges.isEmpty())
        assertTrue(OpenRouterReturn.offer(app.packageName, "$callback?code=$ONE_TIME_CODE&state=$state"))
        until("Free route saved with the verified key") {
            val config = configs.loadConfig()
            config.modelId == "openrouter/free" && keys.getToken(config) == ROUTER_KEY
        }
        assertEquals(listOf(ONE_TIME_CODE), exchanges.toList())
        assertFalse("Signing in sends no message", hostedCalls.contains(QUESTION))
    }

    @Test fun cancelledSignInDoesNotTouchSettingsOrChats() {
        launch(null)
        val original = configs.loadConfig()
        useOneTimeCode()
        val field = hasSetTextAction() and hasText("One-time code")
        shown(field)
        compose.onNode(field).performTextInput(ONE_TIME_CODE)
        compose.onNodeWithContentDescription("Close").performClick()
        until("Sign-in panel was dismissed") { compose.onAllNodes(field).fetchSemanticsNodes().isEmpty() }
        assertEquals(original, configs.loadConfig())
        assertFalse(keys.hasToken(configs.loadConfig()))
        assertTrue(exchanges.isEmpty())
        assertTrue(limitChecks.isEmpty())
        assertTrue(hostedCalls.isEmpty())
        assertTrue(savedTurns().flatten().isEmpty())
    }

    @Test fun rejectedCodeNeverConfiguresAProviderOrSendsAMessage() {
        launch(null)
        val original = configs.loadConfig()
        useOneTimeCode()
        enterCode("declined-example-code")
        shown(hasText("Restart sign-in") and hasClickAction())
        assertEquals(listOf("declined-example-code"), exchanges.toList())
        assertEquals(original, configs.loadConfig())
        assertFalse(keys.hasToken(configs.loadConfig()))
        assertTrue(limitChecks.isEmpty())
        assertTrue(hostedCalls.isEmpty())
        assertTrue(savedTurns().flatten().isEmpty())
    }

    private companion object {
        const val ROUTER_KEY = "sk-or-v1-tests-not-a-real-key"
        const val ONE_TIME_CODE = "fixture-code-from-consent-page"
        const val QUESTION = "What animal made these tracks?"
        const val PHONE_REPLY = "A raccoon left them."
        const val HOSTED_REPLY = "A fox left them."
    }
}
