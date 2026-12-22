package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import com.hydrogen.ai.data.ChatCrashGuard
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h875dp-mdpi")
class PlainChatTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, ChatCrashGuard.FILE_NAME) }

    private fun chat(id: String, answer: String) = Conversation(id, id, 1, 2, messages = listOf(
        ChatMessage("$id-q", "t", MessageRole.USER, "Question for $id", 1),
        ChatMessage("$id-a", "t", MessageRole.ASSISTANT, answer, 2)
    ))

    private var state by mutableStateOf(ChatUiState(
        isLoading = false, activeConversationId = "bad",
        conversations = listOf(chat("bad", "Some **bold** words"), chat("good", "Other **bold** words")),
        readiness = ProviderReadiness(configured = true)
    ))

    private fun show(guard: ChatCrashGuard) = compose.setContent {
        HydrogenAITheme {
            CompositionLocalProvider(LocalChatCrashGuard provides guard) {
                ChatBodyContent(
                    modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = state,
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {},
                    onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                    onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> }
                )
            }
        }
    }

    @Test fun aChatThatCrashedReopensAsPlainTextAndTheOthersStayNormal() {
        ChatCrashGuard(file).apply { onScreen = "bad" }.recordCrash()

        val guard = ChatCrashGuard(file)
        show(guard)
        compose.onNodeWithText("Some **bold** words").assertExists()
        compose.onNodeWithText("Question for bad").assertExists()

        compose.runOnIdle { state = state.copy(activeConversationId = "good") }
        compose.onNodeWithText("Show normally").assertDoesNotExist()
        compose.onNodeWithText("Other bold words").assertExists()

        compose.runOnIdle { state = state.copy(activeConversationId = "bad") }
        compose.onNodeWithText("Show normally").performClick()
        compose.onNodeWithText("Some bold words").assertExists()
        assertFalse(file.exists())
    }

    private fun send(status: MessageStatus, error: ProviderError? = null, text: String = "") = compose.runOnIdle {
        state = state.copy(conversations = state.conversations.map { chat ->
            if (chat.id != "bad") chat else chat.copy(messages = chat.messages.filterNot { it.id.startsWith("new") } + listOf(
                ChatMessage("new-q", "n", MessageRole.USER, "A new question", 3),
                ChatMessage("new-a", "n", MessageRole.ASSISTANT, text, 4, status = status, error = error)
            ))
        })
    }

    @Test fun aNewMessageScrollsIntoViewAndItsReplySaysWhatHappened() {
        ChatCrashGuard(file).apply { onScreen = "bad" }.recordCrash()
        state = state.copy(conversations = listOf(chat("bad", "line\n".repeat(400))))
        show(ChatCrashGuard(file))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Question for bad"))
        compose.onNodeWithText("Question for bad").assertIsDisplayed()

        send(MessageStatus.DISPATCHED)
        compose.onNodeWithText("A new question").assertIsDisplayed()
        compose.onNodeWithText("Thinking").assertIsDisplayed()

        send(MessageStatus.STREAMING, text = "First words")
        compose.onNodeWithText("First words").assertIsDisplayed()
        compose.onNodeWithText("Thinking").assertDoesNotExist()

        send(MessageStatus.FAILED, ProviderError(ProviderErrorCategory.SERVER_5XX, userMessage = "The service had a problem."))
        compose.onNodeWithText("The service had a problem.").assertIsDisplayed()

        send(MessageStatus.CANCELLED)
        compose.onNodeWithText("Stopped").assertIsDisplayed()
    }

    @Test fun aRestoredFileIsNamedAsMissingInBothViews() {
        val file = com.hydrogen.ai.model.AttachmentManifestItem("p", "tide-table.png", "image/png", 1L, "")
        val chat = chat("bad", "Answer")
        state = state.copy(conversations = listOf(
            chat.copy(messages = listOf(chat.messages[0].copy(missingFiles = listOf(file, file.copy(id = "q", displayName = "")))) + chat.messages[1])))
        val guard = ChatCrashGuard(file = this.file).apply { onScreen = "bad"; recordCrash() }.let { ChatCrashGuard(this.file) }
        show(guard)
        compose.onNodeWithText("tide-table.png", substring = true).assertExists()
        compose.onNodeWithText("Show normally").performClick()
        compose.onNodeWithText("Not in the backup").assertExists()
        compose.onNodeWithText("tide-table.png\nFile without a name").assertExists()
    }

    @Test fun drawingAChatMarksItButATemporaryOneIsNeverWrittenDown() {
        val guard = ChatCrashGuard(file)
        show(guard)
        compose.runOnIdle { assertEquals("bad", guard.onScreen) }
        compose.runOnIdle {
            state = state.copy(conversations = state.conversations.map { it.copy(temporary = true) })
        }
        compose.runOnIdle { assertEquals(null, guard.onScreen) }
        guard.recordCrash()
        assertFalse(file.exists())
    }

    @Test fun onlyAUiThreadCrashCountsAndEveryCrashIsPassedOn() {
        val guard = ChatCrashGuard(file).apply { onScreen = "bad" }
        val passedOn = mutableListOf<Throwable>()
        val ui = Thread.currentThread()
        val handler = guard.handler(ui) { _, error -> passedOn += error }

        val background = IllegalStateException("background")
        handler.uncaughtException(Thread(), background)
        assertFalse(file.exists())

        val drawing = StackOverflowError()
        handler.uncaughtException(ui, drawing)
        assertEquals(listOf("bad"), ChatCrashGuard(file).plainChats)
        assertSame(background, passedOn[0])
        assertSame(drawing, passedOn[1])
    }

    @Test fun aDamagedMarkerFileIsIgnored() {
        file.writeText("x".repeat(20_000))
        assertTrue(ChatCrashGuard(file).plainChats.isEmpty())
    }

    @Test fun longTextIsSplitWithoutLosingOrBreakingAnything() {
        for (text in listOf("a\uD83D\uDE00".repeat(5_000), "line of text\n".repeat(3_000), "", "short")) {
            val parts = plainParts(text)
            assertEquals(text, parts.joinToString(""))
            assertTrue(parts.all { it.length <= 4_000 && it.firstOrNull()?.isLowSurrogate() != true })
        }
    }
}
