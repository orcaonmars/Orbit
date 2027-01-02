package com.hydrogen.ai.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.StartScreenStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The empty chat at 200% text: the screenshot stack, two recent chats, then a limits line that is true. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class EmptyChatActionsTest {
    @get:Rule val compose = createNamedComposeRule()

    private val action = "Add a stack of screenshots"
    private fun limit(photos: Int) = "Up to $photos photos per request, more in parts."

    private fun chat(id: String, updated: Long) = Conversation(
        id, "Chat $id", 1L, updated,
        messages = listOf(ChatMessage("m$id", "t$id", MessageRole.USER, "Hello", updated))
    )

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test fun theStackComesFirstThenRecentChatsThenTheLimit() {
        val events = mutableListOf<String>()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                EmptyChatPlaceholder(
                    configured = true, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {},
                    onPickPersona = {}, modelId = "gemini-2.5-flash", onHidePairing = { events += "hidden" },
                    recentChats = listOf(chat("one", 3L), chat("two", 2L)),
                    onOpenChat = { events += it }, onPickImages = { events += "photos" }, photosPerRequest = 32
                )
            }
        }
        val order = listOf(
            "Gemini 2.5 Flash", action, "Recent", "Chat one", "Chat two", limit(32),
            "Choose an assistant", "Pair Pagoda Desktop"
        ).map(::top)
        assertEquals(order.sorted(), order)
        compose.onNodeWithText(limit(32)).performScrollTo().assertTextFits()
        for (title in listOf(action, "Chat two")) {
            compose.onNodeWithText(title).performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        }
        compose.runOnIdle { assertEquals(listOf("photos", "two"), events) }
        compose.onNodeWithContentDescription("Hide pairing").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals("hidden", events.last()) }
    }

    @Test fun theLimitOnScreenIsTheOneUsedWhenSending() {
        val config = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local", maxImagesPerRequest = 3)
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = (1..4).map { chat("$it", it.toLong()) }
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = config
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ) = error("No service")
            },
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE)
        )
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) { ChatScreen(model) }
        }
        compose.waitUntil(15_000) { !model.uiState.value.isLoading }
        compose.runOnIdle { model.createNewConversation() }
        compose.waitUntil(15_000) { compose.onAllNodesWithText(limit(12)).fetchSemanticsNodes().size == 1 }
        // The closed drawer lists every chat too, but it sits to the left of the screen.
        val recent = (1..4).map { "Chat $it" }.filter { title ->
            compose.onAllNodesWithText(title).fetchSemanticsNodes().any { it.positionInRoot.x >= 0f }
        }
        assertEquals(listOf("Chat 3", "Chat 4"), recent)
        val cap = ImageLimits.batchCap(config)
        assertFalse(PhotoReadingPlan.needsReading(12, cap))
        assertTrue(PhotoReadingPlan.needsReading(13, cap))
        // "In parts" leaves nothing out, and no part is over the number shown.
        val parts = PhotoReadingPlan.rounds(500, cap)
        assertEquals((0 until 500).toList(), parts.flatten())
        assertTrue(parts.all { it.count() <= 12 })
    }

    @Test fun theClockSetsTheTimes() {
        val now = LocalDateTime.of(2026, 6, 10, 9, 14).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        compose.atLargeType {
            CompositionLocalProvider(LocalNow provides { now }, LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                EmptyChatPlaceholder(
                    configured = true, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {},
                    recentChats = listOf(chat("one", now - 12 * 60_000L), chat("two", now - 190 * 60_000L)), onOpenChat = {}
                )
            }
        }
        for (age in listOf("12 min ago", "3 h ago")) compose.onNodeWithText(age, useUnmergedTree = true).assertExists()
    }

    @Test fun pairingMovesToTheChatListForGood() {
        val store = StartScreenStore(ApplicationProvider.getApplicationContext())
        assertTrue(store.offersPairing())
        store.stopOfferingPairing()
        assertFalse(StartScreenStore(ApplicationProvider.getApplicationContext()).offersPairing())
        compose.atLargeType {
            EmptyChatPlaceholder(configured = true, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {})
        }
        compose.onNodeWithText("Pair Pagoda Desktop").assertDoesNotExist()
    }

    @Test fun theReminderShowsOnlyBeforeAModelIsSetUp() {
        val reminder = "Answers can be wrong. Double-check anything important."
        val configured = mutableStateOf(false)
        compose.atLargeType {
            EmptyChatPlaceholder(configured = configured.value, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {})
        }
        compose.onNodeWithText(reminder).performScrollTo().assertTextFits()
        compose.runOnIdle { configured.value = true }
        compose.onNodeWithText(reminder).assertDoesNotExist()
    }

    @Test fun starterChipsShowOnlyWithoutRecentChatsAndOnlyFillTheMessage() {
        val recent = mutableStateOf(emptyList<Conversation>())
        val filled = mutableListOf<String>()
        compose.atLargeType {
            EmptyChatPlaceholder(configured = true, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {},
                onUsePrompt = { filled += it }, recentChats = recent.value, onOpenChat = {})
        }
        val chips = listOf("Explain black holes in simple words", "Write a polite message to move a meeting",
            "Plan three easy dinners for this week")
        for (chip in chips) {
            compose.onNodeWithText(chip).performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        }
        compose.runOnIdle { assertEquals(chips, filled); recent.value = listOf(chat("one", 1L)) }
        for (chip in chips) compose.onNodeWithText(chip).assertDoesNotExist()
    }

    @Test fun noLimitIsShownWhenNothingCanTakePhotos() {
        assertEquals(0, PhotoReadingPlan.perRequest(ImageLimits.batchCap(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE))))
        compose.atLargeType {
            EmptyChatPlaceholder(
                configured = true, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {},
                onPickImages = {}, photosPerRequest = 0
            )
        }
        compose.onNodeWithText("photos per request", substring = true).assertDoesNotExist()
    }
}
