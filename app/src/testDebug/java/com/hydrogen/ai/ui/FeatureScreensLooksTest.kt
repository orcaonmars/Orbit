package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.data.FakeAndroidKeyStore
import com.hydrogen.ai.mcp.FakeMcpServer
import com.hydrogen.ai.mcp.KeystoreMcpVault
import com.hydrogen.ai.mcp.McpServers
import com.hydrogen.ai.mcp.ToolAsk
import com.hydrogen.ai.backup.OnlineBackup
import com.hydrogen.ai.model.OfficeKind
import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.schedule.RunNote
import com.hydrogen.ai.schedule.ScheduledPrompt
import com.hydrogen.ai.ui.document.OfficeExport
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.ui.voice.LiveVoiceDialog
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Tools, pictures, import, backup, scheduled prompts, live voice, provider codes and documents, dark and light, at two text sizes. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-xhdpi")
class FeatureScreensLooksTest(private val dark: Boolean, private val scale: Float) {
    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} text={1}")
        fun looks() = listOf(true, false).flatMap { dark -> listOf(1f, 1.3f).map { arrayOf<Any>(dark, it) } }
    }

    @get:Rule val compose = createNamedComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun keys() = FakeAndroidKeyStore.install()
    @After fun close() = FakeAndroidKeyStore.remove()

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); ready() }
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun show(content: @Composable () -> Unit) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent { HydrogenAITheme(darkTheme = dark) { Surface(color = OrbitTheme.colors.bg) { content() } } }
    }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "features").apply { mkdirs() } } ?: return
        compose.waitForIdle()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}.png").outputStream()
                .use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun toolQuestion() {
        val sends = buildJsonObject { put("folder", JsonPrimitive("Travel")); put("text", JsonPrimitive("Train at 9:14, platform 6")) }
        show { ToolAskDialog(ToolAsk("Notes", "write_note", "Write a note", sends, mayRepeat = true)) {} }
        until { shown("Use this tool?") }
        keep("tool-ask")
    }

    @Test fun toolServers() {
        val fake = FakeMcpServer()
        try {
            val servers = McpServers.open(app)
            show { ToolServersDialog(servers) {} }
            until { shown("Add a server") }
            compose.runOnUiThread { runBlocking { servers.add(fake.url, "Notes", "") } }
            until { shown("1 tool") }
            compose.onNodeWithText("Notes").performScrollTo().performClick()
            until { shown("Use in chats") }
            keep("tool-servers")
        } finally {
            fake.close()
        }
    }

    @Test fun makingAPicture() {
        val models = PictureModel.entries.filter { it.service == ProviderPreset.OPENAI }
        show {
            PictureDialog(PictureSheet("A red kite over a harbour at dawn", PictureJob(models.first().id, detail = "low"), models), { prompt, job ->
                PictureQuote(prompt, job, models.first { it.id == job.model }.estimateNanoUsd(prompt, job)!!, "OpenAI", "chat", 1_000_000_000, 1_010_000_000)
            }, {}) {}
        }
        until { shown("Make a picture") }
        keep("picture")
    }

    @Test fun importReview() {
        show { ImportDialog(ChatHistoryImport.Stage.Review(12, ChatHistoryImport.Details(duplicates = 3, skipped = 1)), {}, {}) }
        until { shown("12 chats") }
        keep("import")
    }

    @Test fun onlineBackup() {
        val backup = OnlineBackup(KeystoreMcpVault(app, "orbit_online_backup"), { 1_766_500_000_000 }, rounds = 1_000)
        show { OnlineBackupDialog(backup, { emptyList() }, {}) {} }
        until { shown("Folder address") }
        keep("backup")
    }

    @Test fun scheduledPrompt() {
        val chosen = ChatConnectionPreference.capture(RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini"))!!
        fun prompt(name: String, last: RunNote) = ScheduledPrompt(name, name, "Text", 480, (1..5).toSet(), chosen,
            tryAt = 1_798_000_000_000, last = last, lastAt = 1_797_900_000_000)
        show {
            Column(Modifier.padding(OrbitTheme.space.l)) {
                PromptCard(prompt("Morning news", RunNote.ANSWERED), {}, {}, {})
                PromptCard(prompt("Weekly review", RunNote.NO_CONNECTION), {}, {}, {})
            }
        }
        until { shown("Weekly review") }
        keep("scheduled")
    }

    @Test fun liveVoice() {
        show { LiveVoiceDialog(LiveModel.entries, {}, {}) }
        until { shown("Live with OpenAI") }
        keep("live")
    }

    @Test fun providerCode() {
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://llm.example.com", modelId = "large")
        show { Column { ProviderCodeShare(config, emptyList(), ProviderPreset.CUSTOM); ProviderCodeImport { _, _, _ -> } } }
        until { shown("Show as QR code") }
        keep("code-buttons")
        compose.onNodeWithText("Scan a provider code").performClick()
        compose.onNodeWithText("Paste it as text").performClick()
        until { shown("This isn’t an Orbit provider code.") }
        keep("code-problem")
    }

    @Test fun documents() {
        val deck = ReplyPart.Office(OfficeKind.SLIDES, "Harbour walk", "{}", complete = true)
        show {
            Column(Modifier.padding(OrbitTheme.space.l)) {
                OfficeCardBody(deck, deck.title, OfficeState.Ready(OfficeExport.Made(File("deck.pptx"), 6, "Six slides")), writing = false, cutOff = false)
                OfficeCardBody(deck, deck.title, OfficeState.Mistake("Slide 2 has no title."), writing = false, cutOff = false)
                DocumentCard(ReplyPart.Document("Museum worksheet", "# Museum worksheet\n\nThree questions.", complete = true), streaming = false)
            }
        }
        until { shown("Museum worksheet") }
        until { !shown("Making the PDF") }
        keep("documents")
    }
}
