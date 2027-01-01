package com.hydrogen.ai.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.WebSearchResult
import com.hydrogen.ai.model.WebSource
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CopyAnswerTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun copied(button: String): String {
        val search = WebSearchResult(listOf(WebSource("Museum", "https://docs.example.com/a", "docs.example.com")))
        val state = ChatUiState(
            isLoading = false, activeConversationId = "chat", readiness = ProviderReadiness(configured = true),
            conversations = listOf(Conversation("chat", "Museum", 1, 2, messages = listOf(
                ChatMessage("q", "t", MessageRole.USER, "Open today?", 1),
                ChatMessage("a", "t", MessageRole.ASSISTANT, "Until 17:00.", 2, turnMetadata = GeminiTurnMetadata(webSearch = search))
            )))
        )
        compose.setContent {
            HydrogenAITheme {
                ChatBodyContent(
                    modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = state,
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {},
                    onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                    onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> }
                )
            }
        }
        compose.onNodeWithContentDescription(button).performClick()
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return clipboard.primaryClip!!.getItemAt(0).text.toString()
    }

    @Test @Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h875dp-mdpi")
    fun aCopiedAnswerNamesItsSourcesInChinese() =
        assertEquals("Until 17:00.\n\n**来源**\n1. [docs.example.com](https://docs.example.com/a)", copied("复制"))

    @Test @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
    fun copyingSaysCopiedOnceAndGoesBackQuietly() {
        compose.mainClock.autoAdvance = false
        copied("Copy")
        compose.mainClock.advanceTimeBy(200)
        fun live(name: String) = compose.onNodeWithContentDescription(name, useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.LiveRegion)
        assertEquals(LiveRegionMode.Polite, live("Copied"))
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(null, live("Copy"))
    }

    @Test @Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
    fun aCopiedAnswerKeepsItsEnglishWording() =
        assertEquals("Until 17:00.\n\n**Sources**\n1. [docs.example.com](https://docs.example.com/a)", copied("Copy"))
}
