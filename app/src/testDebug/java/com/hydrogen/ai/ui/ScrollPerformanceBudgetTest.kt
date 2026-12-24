package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ScrollPerformanceBudgetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scrollingToEarlierTurnsDoesNotRescanTheTranscript() {
        val rows = List(2_000) { i ->
            val role = if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
            ChatMessage("m$i", "m$i", role, "Entry $i", i.toLong())
        }
        var reads = 0
        val measured = object : AbstractList<ChatMessage>() {
            override val size = rows.size
            override fun get(index: Int) = rows[index].also { reads++ }
        }
        val chat = Conversation("thread", "Long chat", 1, 2, messages = measured)
        val state = ChatUiState(isLoading = false, conversations = listOf(chat),
            activeConversationId = chat.id, readiness = ProviderReadiness(configured = true))
        render { state }
        compose.waitForIdle()
        val opening = compose.runOnIdle { reads }
        val samples = listOf(1_500, 1_000, 500, 0, 1_200).map { index ->
            compose.runOnIdle { reads = 0 }
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
            compose.onNodeWithText("Entry $index", useUnmergedTree = true).assertIsDisplayed()
            compose.runOnIdle { reads }
        }
        println("ORBIT_SCROLL rows=${rows.size} opening=$opening jumpReads=$samples")
        assertTrue("Exceeded 512 row reads per jump: $samples", samples.all { it <= 512 })
    }

    @Test fun openMenuTracksTheCurrentChatAndUsesTheFirstMatchingId() {
        // Keep the duplicate well outside the viewport: only the policy sees both rows.
        val rows = List(501) { i ->
            ChatMessage("m$i", "m$i", if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                "Entry $i", i.toLong())
        }
        val chat = Conversation("thread", "Long chat", 1, 2, messages = rows)
        val normal = ChatUiState(isLoading = false, conversations = listOf(chat),
            activeConversationId = chat.id, readiness = ProviderReadiness(configured = true))
        val duplicate = rows.first().copy(id = "m500", role = MessageRole.ASSISTANT)
        val blocked = rows.last().copy(hasSideEffectsInProgress = true)
        val screen = mutableStateOf(normal)
        val edited = mutableListOf<String>()
        render(edit = { edited.add(it) }) { screen.value }
        compose.onNodeWithText("Entry 500").performClick()
        val action = compose.onNodeWithText("Edit and resend")
        action.assertIsDisplayed()
        for (readOnly in listOf(
            normal.copy(isSending = true),
            normal.copy(importingPhotoChats = setOf(chat.id)),
            normal.copy(conversations = listOf(chat.copy(messages = rows.dropLast(1) + blocked))),
            normal.copy(conversations = listOf(chat.copy(messages = listOf(duplicate) + rows.drop(1))))
        )) {
            compose.runOnIdle { screen.value = readOnly }
            compose.onNodeWithText("Copy").assertIsDisplayed()
            action.assertDoesNotExist()
            compose.runOnIdle { screen.value = normal }
            action.assertIsDisplayed()
        }
        action.performClick()
        compose.runOnIdle { assertEquals(listOf("m500"), edited) }
    }

    private fun render(edit: (String) -> Unit = {}, state: () -> ChatUiState) {
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                ChatBodyContent(
                    modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = state(),
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {},
                    onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                    onDraftChange = {}, onFollowUp = {}, onEditMessage = edit, onSetSystemPrompt = { _, _ -> },
                    onAskPcAction = { _, _ -> }
                )
            }
        }
    }
}
