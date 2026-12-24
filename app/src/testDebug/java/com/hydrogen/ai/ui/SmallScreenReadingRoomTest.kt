package com.hydrogen.ai.ui

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole chat screen on a small phone: with 200% text there must still be room to read the newest reply. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class SmallScreenReadingRoomTest {
    @get:Rule val compose = createNamedComposeRule()

    private val latestText = "End of the observatory log"
    private val reminder = "Answers can be wrong. Double-check anything important."
    private val contextNote = "Older messages may be left out"
    private val rows = List(1_000) { i ->
        ChatMessage("row-$i", "turn-${i / 2}", if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
            if (i == 999) latestText else "Observatory entry $i", i + 1L)
    }
    private val dispatched = AtomicInteger()
    private val configSaves = AtomicInteger()
    private val inUse = hasText("Scroll Fixture") and hasContentDescription("In use")
    private var model: ChatViewModel? = null

    @After fun stop() { model?.viewModelScope?.cancel() }

    @Test fun theNewestReplyIsReadableWhenALongChatOpens() {
        open(rows, largeType = true)
        compose.onNodeWithText(latestText, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Message").assertIsDisplayed()
        // The reminder gives way to the conversation; the composer keeps its controls.
        compose.onNodeWithText(reminder).assertDoesNotExist()
        val room = transcript().getUnclippedBoundsInRoot().height
        assertTrue("Only $room of 568 dp is left for messages", room >= 260.dp)
    }

    @Test fun theShortenedContextNoteOpensOnTap() {
        open(rows, largeType = true)
        val note = compose.onNode(hasText(contextNote, substring = true) and hasClickAction())
        note.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        val closed = note.getUnclippedBoundsInRoot().height
        note.performClick()
        note.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        assertTrue(note.getUnclippedBoundsInRoot().height > closed)
        compose.onNode(hasText(contextNote, substring = true), useUnmergedTree = true).assertTextFits()
    }

    @Test fun touchScrollAndJumpKeepAnUnsentDraft() {
        val draft = "Unsent atlas note"
        val opened = open(rows, largeType = true)
        val latest = compose.onNodeWithText(latestText, useUnmergedTree = true)
        val jump = compose.onNode(hasContentDescription("Jump to latest") and hasClickAction())
        val composer = compose.onNode(hasContentDescription("Message") and hasSetTextAction())
        val exactDraft = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(draft))
        jump.assertDoesNotExist()
        composer.performTextReplacement(draft)
        // The follow-up suggestions below the reply leave with the first swipe, the reply itself with the second.
        repeat(2) {
            transcript().performTouchInput {
                swipeDown(startY = height * 0.15f, endY = height * 0.88f, durationMillis = 320)
            }
        }
        compose.waitUntil(5_000) { jump.isDisplayed() && !latest.isDisplayed() }
        composer.assert(exactDraft)
        jump.performClick()
        compose.waitUntil(5_000) { latest.isDisplayed() && !jump.isDisplayed() }
        composer.assertIsDisplayed().assert(exactDraft)
        compose.onNodeWithContentDescription("Send message").assertIsDisplayed().assertIsEnabled()
        compose.runOnIdle {
            assertEquals(draft, opened.uiState.value.draftText)
            assertEquals(rows.map { it.id }, opened.uiState.value.activeConversation?.messages?.map { it.id })
            assertEquals(0, dispatched.get())
        }
    }

    private val photoError = "Could not import 'IMG_20261221_120000.jpg'. Check file access and available storage."

    @Test fun aLongNoticeIsNotCutThroughALineAndOpensOnTap() {
        val opened = open(rows, largeType = true)
        compose.runOnIdle {
            opened.updateDraft("Shared note\n\nSecond line")
            opened.reportAttachmentImportFailure(photoError)
        }
        val notice = compose.onNode(hasText(photoError) and hasClickAction())
        notice.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertEquals("The closed notice must be whole", notice.getUnclippedBoundsInRoot().height, notice.getBoundsInRoot().height)
        assertTrue(transcript().getUnclippedBoundsInRoot().height >= notice.getUnclippedBoundsInRoot().height)
        notice.performClick()
        notice.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNode(hasText(photoError), useUnmergedTree = true).assertTextFits()
        assertEquals("The open notice must be whole", notice.getUnclippedBoundsInRoot().height, notice.getBoundsInRoot().height)
        compose.onNodeWithContentDescription("Message").assertIsDisplayed()
        notice.performClick()
        notice.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    }

    @Test fun aPhotoErrorIsInViewEvenWhenNoModelIsConnected() {
        val opened = open(rows, largeType = true, address = "")
        compose.runOnIdle { opened.reportAttachmentImportFailure(photoError) }
        compose.onNode(hasText(photoError) and hasClickAction()).assertIsDisplayed()
        // The standing hint waits behind the newer message. A notice with a button is never shortened. It scrolls, and all of its text comes before the button.
        compose.onNodeWithText("1 more").performScrollTo().performClick()
        compose.onNodeWithText("Orbit isn't connected to a model yet. Pick a service to start chatting.", useUnmergedTree = true)
            .performScrollTo().assertTextFits()
        compose.onNodeWithText("Set up").performScrollTo().assertIsDisplayed()
    }

    /** Where the next message goes matters more than a photo that wasn't added. */
    private fun whereItGoesIsInViewBeforeThePhotoNotice(saved: ChatConnectionPreference?, notice: String) {
        val opened = open(rows, largeType = true, saved = saved)
        compose.runOnIdle {
            opened.updateDraft("Shared note\n\nSecond line")
            opened.reportAttachmentImportFailure(photoError)
        }
        val text = compose.onNodeWithText(notice, substring = true, useUnmergedTree = true)
        text.assertIsDisplayed().assertTextFits()
        // The photo message is one tap away, below the notice that matters more.
        val photo = compose.onNodeWithText(photoError)
        photo.assertDoesNotExist()
        compose.onNodeWithText("1 more").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(text.getUnclippedBoundsInRoot().bottom <= photo.getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Keep scroll-fixture for this chat").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(notice, substring = true).assertDoesNotExist()
        photo.assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, dispatched.get()) }
    }

    @Test fun aChangedModelIsNotHiddenBehindALongPhotoNotice() = whereItGoesIsInViewBeforeThePhotoNotice(
        ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "http://old.example", "old-model"),
        "Your next message goes to scroll-fixture on 127.0.0.1 instead.")

    @Test fun aChatWithNoSavedModelIsNotHiddenBehindALongPhotoNotice() = whereItGoesIsInViewBeforeThePhotoNotice(
        null, "Your next message sends this chat to scroll-fixture on 127.0.0.1.")

    @Test fun tappingTheModelInUseAtTheTopSettlesAChatWithNoSavedModel() = tappingTheModelInUseSettles(null)

    @Test fun tappingTheModelInUseAtTheTopSettlesAChatWhoseModelIsGone() = tappingTheModelInUseSettles(
        ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "http://old.example", "old-model"))

    private fun tappingTheModelInUseSettles(saved: ChatConnectionPreference?) {
        val opened = open(rows.takeLast(2), largeType = false, saved = saved)
        compose.runOnIdle { opened.updateDraft("Unsent atlas note") }
        compose.onNodeWithText("Keep scroll-fixture for this chat").assertExists()
        tapTheModelInUse()
        compose.onNodeWithText("Keep scroll-fixture for this chat").assertDoesNotExist()
        compose.runOnIdle {
            val state = opened.uiState.value
            assertEquals(ChatConnectionPreference.capture(state.relayConfig), state.activeConversation?.preferredConnection)
            assertEquals("Unsent atlas note", state.draftText)
            assertEquals(0, dispatched.get())
        }
    }

    @Test fun tappingTheModelInUseChangesNothingInAnOrdinaryChat() {
        val opened = open(rows.takeLast(2), largeType = false)
        compose.runOnIdle { opened.updateDraft("Unsent atlas note") }
        compose.waitForIdle()
        val before = opened.uiState.value
        tapTheModelInUse()
        compose.runOnIdle {
            assertEquals(before, opened.uiState.value)
            assertEquals(0, configSaves.get())
            assertEquals(0, dispatched.get())
        }
    }

    /** Opens the picker from the model name in the header and taps the row marked "In use". */
    private fun tapTheModelInUse() {
        compose.onNode(hasText("Scroll Fixture") and hasClickAction()).performClick()
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(inUse).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(inUse).performClick()
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(inUse).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun aNoticeThatFitsHasNothingToOpen() {
        val opened = open(rows, largeType = false)
        compose.runOnIdle { opened.reportAttachmentImportFailure(photoError) }
        compose.onNodeWithText(photoError).assertIsDisplayed()
        compose.onNode(hasText(photoError) and hasClickAction()).assertDoesNotExist()
    }

    @Test fun theReminderStaysAtTheUsualTextSize() {
        open(rows, largeType = false)
        compose.onNodeWithText(latestText, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(reminder).assertIsDisplayed()
        // The whole note fits as before, so it has nothing to open.
        compose.onNode(hasText(contextNote, substring = true) and hasClickAction()).assertDoesNotExist()
    }

    @Test fun theReminderStaysOnTheStartScreenWithLargeText() {
        open(emptyList(), largeType = true)
        compose.onNodeWithText(reminder).assertExists()
    }

    private fun transcript() = compose.onNode(
        hasScrollToIndexAction() and hasAnyDescendant(hasText(latestText) or hasText("Observatory entry", substring = true)),
        useUnmergedTree = true
    )

    private fun open(messages: List<ChatMessage>, largeType: Boolean, address: String = "http://127.0.0.1:11434",
        saved: ChatConnectionPreference? = ChatConnectionPreference.capture(RelayConfig(baseUrl = address, modelId = "scroll-fixture"))
    ): ChatViewModel {
        val chat = Conversation("observatory", "Observatory log", 1, 1_001, messages = messages, preferredConnection = saved)
        // The loopback address makes the composer usable; only this in-memory backend could be asked to send.
        val opened = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(chat)
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = address, modelId = "scroll-fixture")
                override fun saveConfig(config: RelayConfig) { configSaves.incrementAndGet() }
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(true, "Offline fixture")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): Nothing {
                    dispatched.incrementAndGet()
                    error("Reading history must not send a message")
                }
            },
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE)
        )
        model = opened
        val screen = @androidx.compose.runtime.Composable {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) { ChatScreen(opened) }
        }
        if (largeType) compose.atLargeType(screen) else compose.setContent { HydrogenAITheme(darkTheme = true) { screen() } }
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !opened.uiState.value.isLoading && (messages.isEmpty() || opened.uiState.value.activeConversationId == chat.id)
        }
        compose.waitForIdle()
        return opened
    }
}
