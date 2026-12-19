package com.hydrogen.ai.ui

import android.app.Activity
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PhotoBatchCancellationUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val root = TemporaryFolder()
    private val composer = hasContentDescription("Message") and hasSetTextAction()
    private val originalDraft = "Museum draft: inspect the sundial"
    private val otherDraft = "Telescope tour: bring the printed map"
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAEElEQVR4AQEFAPr/AP/MAP8HZALLHq9xLwAAAABJRU5ErkJggg=="
    )

    // JUnit gives each pass a new Activity and fixture. Any failure fails the suite.
    @Test fun cancelAndReattachFirstActivity() = checkScenario()
    @Test fun cancelAndReattachSecondActivity() = checkScenario()
    @Test fun cancelAndReattachThirdActivity() = checkScenario()

    class Pictures : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "image/png"
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    }

    private fun until(description: String, ready: () -> Boolean) {
        compose.waitUntil(description, 15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            ready()
        }
    }

    private fun chooseChat(title: String) {
        compose.onNodeWithContentDescription("Open conversations").assertIsDisplayed().performClick()
        val row = compose.onNode(hasText(title) and hasClickAction())
        until("Visible drawer row: $title") { row.isDisplayed() }
        row.performClick()
    }

    private fun checkScenario() {
        val app = RuntimeEnvironment.getApplication()
        val store = FileConversationStore(root.root)
        val now = System.currentTimeMillis()
        fun chat(id: String, title: String, prompt: String, time: Long) = Conversation(
            id, title, time, time, modelId = "museum",
            messages = listOf(ChatMessage("$id-1", "$id-turn", MessageRole.USER, prompt, time, modelId = "museum"))
        )
        val original = chat("main", "Museum tour", "Tell me about the sundial.", now)
        val other = chat("other", "Other exhibit", "Tell me about the telescope.", now - 1_000)
        runBlocking { store.saveConversations(listOf(original, other)) }
        Robolectric.setupContentProvider(Pictures::class.java, "orbit.test.photo.cancel")
        val opened = CopyOnWriteArrayList<String>()
        val started = CountDownLatch(1)
        val released = CountDownLatch(1)
        val streamClosed = CountDownLatch(1)
        val sent = AtomicInteger()
        fun photo(name: String, wait: Boolean = false) = Uri.parse("content://orbit.test.photo.cancel/$name.png").also { uri ->
            shadowOf(app.contentResolver).registerInputStreamSupplier(uri) {
                opened += name
                if (!wait) png.inputStream() else object : InputStream() {
                    override fun read() = error("Expected buffer reads")
                    override fun read(b: ByteArray, off: Int, length: Int): Int {
                        started.countDown()
                        if (!released.await(30, TimeUnit.SECONDS)) error("Photo probe stream was not released")
                        throw IOException("Synthetic source was closed")
                    }
                    override fun close() {
                        streamClosed.countDown()
                        released.countDown()
                    }
                }
            }
        }
        val large = (1..51).map { photo("room-$it", wait = it == 3) }
        val small = listOf(photo("sundial"), photo("hour-marker"))
        val picker = object : ActivityResultRegistryOwner {
            var request: Int? = null
            var launches = 0
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                ) {
                    assertTrue(contract is ActivityResultContracts.GetMultipleContents)
                    assertEquals("image/*", contract.createIntent(app, input).type)
                    check(request == null)
                    request = requestCode
                    launches++
                }
            }
            fun finish(uris: List<Uri>) {
                val clip = ClipData.newUri(app.contentResolver, "Synthetic photo selection", uris.first())
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                val code = requireNotNull(request)
                request = null
                activityResultRegistry.dispatchResult(code, Activity.RESULT_OK, Intent().apply { clipData = clip })
            }
        }
        val files = File(app.filesDir, "hydrogen_attachments")
        val storage = LocalAttachmentStorage(files)
        lateinit var model: ChatViewModel
        var mountedModel: ChatViewModel? = null
        ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
            try {
                activity.onActivity { host ->
                    model = ChatViewModel(store, object : RelayConfigStore {
                        override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "museum")
                        override fun saveConfig(config: RelayConfig) = Unit
                    }, InMemoryRelayCredentialStore(), object : ChatBackend {
                        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                            RelayHealthResult.Reachable(true, "Offline photo fixture")
                        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                            onStreamDelta: suspend (StreamDelta) -> Unit): Nothing {
                            sent.incrementAndGet()
                            error("Selecting photos must not send a chat")
                        }
                    }, onDeleteLocalAttachment = { storage.deleteIfOwned(it) })
                    mountedModel = model
                    host.setContent {
                        HydrogenAITheme(darkTheme = true) {
                            CompositionLocalProvider(
                                LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true),
                                LocalActivityResultRegistryOwner provides picker
                            ) { ChatScreen(model) }
                        }
                    }
                }
                fun pick(uris: List<Uri>) {
                    compose.onNodeWithContentDescription("Add photos and files").assertIsDisplayed().performClick()
                    val photos = compose.onNode(hasText("Photos") and hasClickAction())
                    until("Photos menu item shown") { photos.isDisplayed() }
                    photos.performClick()
                    compose.runOnIdle { picker.finish(uris) }
                }
                until("Museum chat loaded") { !model.uiState.value.isLoading && model.uiState.value.activeConversationId == original.id }
                if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
                chooseChat(other.title)
                until("Other chat selected") { model.uiState.value.activeConversationId == other.id }
                compose.onNode(composer).assertIsDisplayed().performTextInput(otherDraft)
                chooseChat(original.title)
                until("Museum chat selected") { model.uiState.value.activeConversationId == original.id }
                compose.onNode(composer).assertIsDisplayed().performTextInput(originalDraft)
                pick(large)
                until("Two photos staged and third read active") {
                    started.count == 0L && model.uiState.value.importingPhotos && model.uiState.value.stagedAttachments.size == 2
                }
                compose.onNodeWithText("Adding photos: 2").assertIsDisplayed()
                compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
                assertEquals(listOf("room-1", "room-2", "room-3"),opened.toList())
                compose.onNodeWithText("Clear all").assertIsDisplayed().performClick()
                until("Cancel clears staging and cleans up the in-flight file") {
                    streamClosed.count == 0L && !model.uiState.value.importingPhotos &&
                        model.uiState.value.stagedAttachments.isEmpty() && files.listFiles().isNullOrEmpty()
                }
                compose.onNodeWithText("Adding photos: 2").assertDoesNotExist()
                compose.onNodeWithText("Clear all").assertDoesNotExist()
                compose.onNodeWithContentDescription("Send message").assertIsEnabled()
                assertTrue(model.uiState.value.preflightWarnings.isEmpty())
                compose.onNode(composer).assertTextContains(originalDraft)
                chooseChat(other.title)
                until("Other draft appears") { model.uiState.value.activeConversationId == other.id && model.uiState.value.draftText == otherDraft }
                compose.onNode(composer).assertTextContains(otherDraft)
                assertEquals(other.messages, model.uiState.value.activeConversation!!.messages)
                assertTrue(model.uiState.value.stagedAttachments.isEmpty())
                chooseChat(original.title)
                until("Original draft appears") { model.uiState.value.activeConversationId == original.id && model.uiState.value.draftText == originalDraft }
                compose.onNode(composer).assertTextContains(originalDraft)
                pick(small)
                until("Replacement pair finishes staging") { !model.uiState.value.importingPhotos && model.uiState.value.stagedAttachments.size == 2 }
                compose.onNodeWithContentDescription("Review 2 photos").assertIsDisplayed()
                compose.onNode(composer).assertTextContains(originalDraft)
                val stored = model.uiState.value.stagedAttachments
                assertEquals(listOf("sundial.png", "hour-marker.png"), stored.map { it.displayName })
                for (photo in stored) assertArrayEquals(png, File(URI(photo.localUri)).readBytes())
                assertEquals(2, files.listFiles()?.size)
                assertEquals(listOf("room-1", "room-2", "room-3", "sundial", "hour-marker"),opened.toList())
                assertEquals(original.messages, model.uiState.value.activeConversation!!.messages)
                assertEquals(2,picker.launches)
                assertEquals(0,sent.get())
            } finally {
                released.countDown()
                mountedModel?.viewModelScope?.cancel()
            }
        }
    }
}
