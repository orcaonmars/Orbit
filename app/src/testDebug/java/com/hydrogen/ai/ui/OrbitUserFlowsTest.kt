package com.hydrogen.ai.ui

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.util.Xml
import java.io.File
import org.xmlpull.v1.XmlPullParser
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SharedContent
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ModelListResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.net.URI
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.cancel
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
import org.robolectric.shadows.ShadowSpeechRecognizer

// Three distinct JUnit executions, each with its own application, folders, Activity and provider.
// These are not retries: a failure in any pass makes the PR red.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrbitUserFlowsPassOneTest : OrbitUserFlows()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrbitUserFlowsPassTwoTest : OrbitUserFlows()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrbitUserFlowsPassThreeTest : OrbitUserFlows()

@OptIn(ExperimentalTestApi::class)
abstract class OrbitUserFlows {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val configs get() = SharedPrefsRelayConfigStore(app)
    private val calls = CopyOnWriteArrayList<ChatDispatchRequest>()
    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
            RelayHealthResult.Reachable(true, "Museum fixture ready")
        override suspend fun listModels(config: RelayConfig, bearerToken: String?) =
            ModelListResult.Success(listOf("museum-demo"))
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            check(bearerToken.isNullOrEmpty())
            calls += request
            onStreamDelta(StreamDelta(textDelta = REPLY))
            return ChatDispatchResult.Success(REPLY, request.modelId, wasStreamed = true)
        }
    }
    private var host: ActivityScenario<ComponentActivity>? = null
    private lateinit var model: ChatViewModel

    private fun launch(share: SharedContent? = null) {
        check(host == null)
        host = ActivityScenario.launch(ComponentActivity::class.java).also { activity ->
            activity.onActivity {
                model = ChatViewModel(FileConversationStore(folder.root), configs, InMemoryRelayCredentialStore(), backend,
                    draftStore = FileChatDraftStore(folder.root))
                it.setContent { HydrogenAITheme(darkTheme = true) { ChatScreen(model, sharedContent = share) } }
            }
        }
        awaitCondition("Initial chat history loaded") { !model.uiState.value.isLoading }
    }

    @After fun close() {
        host?.close()
        host = null
        if (::model.isInitialized) model.viewModelScope.cancel()
    }

    // Compose's frame clock and Robolectric's paused Android main looper are distinct.
    // IO completes on a worker; drain ready main-thread continuations before testing the condition.
    private fun awaitCondition(description: String, condition: () -> Boolean) {
        compose.waitUntil(description, 15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }
    private fun shown(matcher: SemanticsMatcher) {
        awaitCondition(matcher.description) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun tap(label: String) {
        shown(hasText(label) and hasClickAction())
        val target = hasText(label) and hasClickAction()
        if (compose.onAllNodes(target and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(target).performScrollTo()
        }
        compose.onNode(target).performClick()
    }
    // Drawer search is also an editable field, even when outside the viewport.
    private val messageBox = hasContentDescription("Message") and hasSetTextAction()

    private fun addProvider() {
        shown(hasText("Welcome to Orbit"))
        tap("More providers")
        tap("More: local servers and custom")
        tap("LM Studio")
        val id = compose.onNode(hasText("Model ID") and hasSetTextAction())
        id.performScrollTo().performTextReplacement("museum-demo")
        tap("Save and close")
        awaitCondition("Saved demo model is visible to the configuration store") { configs.loadConfig().modelId == "museum-demo" }
        assertTrue(configs.loadConfig().isConfigured)
    }

    @Test fun aFirstLaunchCanAddAKeylessProvider() {
        launch()
        addProvider()
        shown(messageBox)
        compose.onNodeWithText("Welcome to Orbit").assertDoesNotExist()
        assertTrue(calls.isEmpty())
    }

    @Test fun aSentMessageAppearsWithItsProvidersReply() {
        launch()
        addProvider()
        compose.onNode(messageBox).assertIsDisplayed().performTextInput(QUESTION)
        compose.onNodeWithContentDescription("Send message").performClick()
        shown(hasText(REPLY))
        compose.onNodeWithText(REPLY).assertIsDisplayed()
        assertEquals(QUESTION, calls.single().messages.last().content)
        assertEquals("museum-demo", calls.single().modelId)
    }

    @Test fun aSharedBatchOpensForReviewWithoutSending() {
        val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAEElEQVR4AQEFAPr/AP/MAP8HZALLHq9xLwAAAABJRU5ErkJggg==")
        val images = (1..51).map { n ->
            Uri.parse("content://museum-fixtures/room-$n.png").also { uri ->
                shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { png.inputStream() }
            }.toString()
        }
        launch(SharedContent(null, images, declaredImageType = "image/png"))
        shown(hasContentDescription("Review 51 photos"))
        compose.onNodeWithContentDescription("Review 51 photos").performClick()
        shown(hasText("Photo 1 of 51"))
        val photos = model.uiState.value.stagedAttachments
        assertEquals((1..51).map { "room-$it.png" }, photos.map { it.displayName })
        assertEquals(51, photos.map { it.id }.toSet().size)
        val testImages = File(app.filesDir, "hydrogen_attachments").canonicalFile.toPath()
        for (photo in photos) {
            assertEquals("image/png", photo.mimeType)
            assertEquals(png.size.toLong(), photo.sizeBytes)
            val staged = File(URI(photo.localUri)).canonicalFile
            assertTrue(staged.toPath().startsWith(testImages))
            assertArrayEquals(png, staged.readBytes())
        }
        val firstImage = requireNotNull(BitmapFactory.decodeFile(File(URI(photos.first().localUri)).path))
        assertEquals(1, firstImage.width)
        assertEquals(1, firstImage.height)
        firstImage.recycle()
        assertTrue(calls.isEmpty())
    }

    @Test fun aShareCodePreviewsBeforeItWritesHistory() {
        val history = """{"format":"hydrogen-chat-backup","version":1,"conversations":[{"id":"exhibit","title":"Museum tour","updatedAtEpochMs":1000,"messages":[{"role":"user","content":"Gallery seven","status":"DONE"}]}]}"""
        val text = "orbit-chat:v1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(history.toByteArray())
        launch()
        host!!.onActivity { (it.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Demo conversation", text)) }
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Settings")
        tap("Paste a share code")
        shown(hasText("Import “Museum tour”?"))
        assertFalse(model.uiState.value.conversations.any { it.title == "Museum tour" })
        tap("Import")
        shown(hasText("Imported “Museum tour”."))
        val imported = runBlocking { FileConversationStore(folder.root).loadConversations() }.single { it.title == "Museum tour" }
        assertEquals("Gallery seven", imported.messages.single().content)
        assertTrue(calls.isEmpty())
    }

    @Test fun interruptedDictationKeepsDraftAndCanListenAgain() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE),
            ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = app.packageName; name = "DemoSpeech" } })
        launch()
        compose.onNodeWithContentDescription("Dictate").performClick()
        val first = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
        requireNotNull(first)
        compose.runOnIdle {
            shadowOf(first).triggerOnPartialResults(Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("Painted sundial"))
            })
            shadowOf(first).triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        }
        shown(hasText("Keep talking"))
        assertEquals("Painted sundial", model.uiState.value.draftText)
        tap("Keep talking")
        shown(hasContentDescription("Stop and keep the text"))
        awaitCondition("Second recognition session started") { ShadowSpeechRecognizer.getLatestSpeechRecognizer()?.let { it !== first } == true }
        val second = requireNotNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        compose.onNodeWithText("Keep talking").assertDoesNotExist()
        val continuation = Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("near the fountain"))
        }
        compose.runOnIdle { shadowOf(second).triggerOnPartialResults(continuation) }
        compose.onNodeWithContentDescription("Stop and keep the text").performClick()
        compose.runOnIdle { shadowOf(second).triggerOnResults(continuation) }
        shown(hasText("Painted sundial near the fountain"))
        assertEquals("Painted sundial near the fountain", model.uiState.value.draftText)
        assertTrue(calls.isEmpty())
    }

    /** Starts dictating and leaves [words] heard but not yet kept with the check button. */
    private fun dictate(words: String) {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE),
            ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = app.packageName; name = "DemoSpeech" } })
        launch()
        compose.onNodeWithContentDescription("Dictate").performClick()
        val recognizer = requireNotNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        compose.runOnIdle {
            shadowOf(recognizer).triggerOnPartialResults(Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(words))
            })
        }
        shown(hasContentDescription("Stop and keep the text"))
        assertEquals("", model.uiState.value.draftText)
    }

    @Test fun leavingTheAppWhileDictatingKeepsTheWordsInTheDraft() {
        dictate("Painted sundial")
        host!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        awaitCondition("Dictated words reached the draft") { model.uiState.value.draftText == "Painted sundial" }
        awaitCondition("Draft saved for the next start") {
            runBlocking { FileChatDraftStore(folder.root).load() }.values.any { it.text == "Painted sundial" }
        }
        host!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        shown(hasText("Keep talking"))
        assertEquals("Painted sundial", model.uiState.value.draftText)
        assertTrue(calls.isEmpty())
    }

    @Test fun openingAnotherChatWhileDictatingKeepsTheWordsWithTheirOwnChat() {
        dictate("Painted sundial")
        val spokenIn = requireNotNull(model.uiState.value.activeConversationId)
        compose.runOnIdle { model.createNewConversation() }
        awaitCondition("Another chat opened") { model.uiState.value.activeConversationId != spokenIn }
        awaitCondition("Words kept with their chat") { model.uiState.value.parkedDrafts[spokenIn]?.text == "Painted sundial" }
        assertEquals("", model.uiState.value.draftText)
        assertTrue(calls.isEmpty())
    }

    @Test fun aColdStartLoadsTheSavedProvider() {
        launch()
        addProvider()
        // apply() changes the in-process cache before disk. A no-op synchronous commit waits
        // for the outstanding write, but cannot populate a value the settings screen never wrote.
        val name = "hydrogen_relay_config"
        assertTrue(app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit())
        val prefsFile = File(File(app.applicationInfo.dataDir, "shared_prefs"), "$name.xml")
        val persisted = prefsFile.inputStream().use { input ->
            val xml = Xml.newPullParser().apply { setInput(input, "UTF-8") }
            var modelId: String? = null
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name == "string" &&
                    xml.getAttributeValue(null, "name") == "model_id") modelId = xml.nextText()
            }
            modelId
        }
        assertEquals("museum-demo", persisted)
        close()
        launch() // New Activity, screen and stores in the same Robolectric process; no process-death claim.
        shown(messageBox)
        compose.onNodeWithText("Welcome to Orbit").assertDoesNotExist()
        compose.onNode(messageBox).assertIsDisplayed().performTextInput(QUESTION)
        compose.onNodeWithContentDescription("Send message").performClick()
        shown(hasText(REPLY))
        assertEquals("museum-demo", calls.single().modelId)
    }

    @Test fun pairingRejectsAnIncompleteCodeBeforeConnecting() {
        launch()
        tap("Orbit Desktop")
        val review = compose.onNode(hasText("Review code") and hasClickAction())
        review.performScrollTo().assertIsNotEnabled()
        val field = compose.onNode(hasContentDescription("Pairing code") and hasSetTextAction())
        field.performScrollTo().performTextInput("museum")
        review.performScrollTo().performClick()
        shown(hasText("That code could not be read. Use the full pairing code from Orbit Desktop."))
        field.performTextReplacement("orbit-desk:2:demo")
        review.performScrollTo().performClick()
        shown(hasText("This code is from a newer Orbit Desktop. Update Orbit on this phone, then scan again."))
        compose.onNodeWithText("Pair this phone").assertDoesNotExist()
    }

    private companion object {
        const val QUESTION = "What is in the west gallery?"
        const val REPLY = "The west gallery has the sundial."
    }
}
