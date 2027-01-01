package com.hydrogen.ai.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.ui.theme.GatedHapticFeedback
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitIcons
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class TurnMotionTest {
    @get:Rule val compose = createNamedComposeRule()
    private val ticks = mutableListOf<HapticFeedbackType>()
    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            ticks.add(hapticFeedbackType)
        }
    }

    // Robolectric queues global snapshot writes on Android's looper, separate from the
    // paused Compose frame clock. Deliver them before advancing a precise part of a spring.
    private fun advance(ms: Long = 32) {
        compose.runOnUiThread { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(ms)
    }

    @Test fun springsAreCalmOutsideTheSentMessageAndDisabledTogether() {
        for (fast in listOf(false, true)) {
            val spec = OrbitMotionTokens().spatial(fast) as SpringSpec<Float>
            assertEquals(.9f, spec.dampingRatio, 0f)
            assertEquals(if (fast) 1_400f else 700f, spec.stiffness, 0f)
            assertTrue(OrbitMotionTokens(reduced = true).spatial(fast) is SnapSpec<*>)
        }
        val sent = OrbitMotionTokens().arrival() as SpringSpec<Float>
        assertEquals(.8f, sent.dampingRatio, 0f)
        assertEquals(380f, sent.stiffness, 0f)
        assertTrue(OrbitMotionTokens(reduced = true).arrival() is SnapSpec<*>)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun tabLeavesTheMessageWithoutChangingTheDraft() {
        val draft = mutableStateOf("A note")
        val requester = FocusRequester()
        lateinit var inputMode: InputModeManager
        compose.atLargeType {
            inputMode = LocalInputModeManager.current
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                ComposerBar(
                    maxImagesPerRequest = 4, draftText = draft.value, stagedAttachments = emptyList(),
                    isSending = false, importingPhotos = false, onDraftChange = { draft.value = it },
                    onPickImages = {}, onTakePhoto = null, onPickFile = {}, voiceAvailable = false,
                    onVoiceInput = {}, composerFocus = requester, onRemoveAttachment = {}, onClearAttachments = {},
                    onSend = { fail("Tab must not send the draft") }, onCancelSend = {}
                )
            }
        }
        compose.runOnIdle {
            inputMode.requestInputMode(InputMode.Keyboard)
            requester.requestFocus()
        }
        val field = compose.onNodeWithContentDescription("Message")
        field.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        compose.runOnIdle { assertEquals("A note", draft.value) }
        val add = compose.onNodeWithContentDescription("Add photos and files")
        add.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithContentDescription("Send message").assertIsFocused()
            .performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        add.assertIsFocused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        field.assertIsFocused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        field.assertIsNotFocused()
        compose.runOnIdle { assertEquals("A note", draft.value) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun sendAndStopShareOneFocusedTargetEvenMidMorph() {
        val sending = mutableStateOf(false)
        val muted = mutableStateOf(false)
        val events = mutableListOf<String>()
        lateinit var inputMode: InputModeManager
        val requester = FocusRequester()
        compose.atLargeType {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(
                LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = muted.value),
                LocalHapticFeedback provides GatedHapticFeedback(recorder, !muted.value)
            ) {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    ComposerBar(
                        maxImagesPerRequest = 4, draftText = "A note", stagedAttachments = emptyList(),
                        isSending = sending.value, importingPhotos = false, onDraftChange = {},
                        onPickImages = {}, onTakePhoto = null, onPickFile = {}, voiceAvailable = false,
                        onVoiceInput = {}, composerFocus = requester, onRemoveAttachment = {}, onClearAttachments = {},
                        onSend = { events.add("send"); sending.value = true },
                        onCancelSend = { events.add("stop"); sending.value = false }
                    )
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        val send = compose.onNodeWithContentDescription("Send message")
        val stop = compose.onNodeWithContentDescription("Stop reply")
        send.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        val original = send.assertIsDisplayed().fetchSemanticsNode().id
        compose.mainClock.autoAdvance = false
        send.performKeyInput { pressKey(Key.Enter) }
        advance(48)
        compose.runOnIdle { assertEquals(listOf("send"), events) }
        send.assertDoesNotExist()
        assertEquals(original, stop.assertIsFocused().assertIsDisplayed().fetchSemanticsNode().id)
        stop.performKeyInput { pressKey(Key.Enter) }
        advance()
        stop.assertDoesNotExist()
        send.assertIsFocused()
        // A held key belongs to the action it started on, just like a held finger.
        send.performKeyInput { keyDown(Key.Enter) }
        compose.runOnIdle { sending.value = true }
        advance()
        stop.performKeyInput { keyUp(Key.Enter) }
        compose.runOnIdle {
            assertEquals(listOf("send", "stop"), events)
            sending.value = false
            muted.value = true
        }
        advance()
        send.performClick()
        advance()
        stop.performClick()
        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            assertEquals(listOf("send", "stop", "send", "stop"), events)
            // One tick to send and one to stop. The second pair was tapped with haptics off.
            assertEquals(List(2) { HapticFeedbackType.TextHandleMove }, ticks)
        }
    }

    @Test fun queueButtonOffersSendNowWithoutChangingItsNormalClick() {
        val choices = mutableListOf<Boolean>()
        val requester = FocusRequester()
        compose.atLargeType {
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                ComposerBar(
                    maxImagesPerRequest = 4, draftText = "A note", stagedAttachments = emptyList(),
                    isSending = true, importingPhotos = false, onDraftChange = {},
                    onPickImages = {}, onTakePhoto = null, onPickFile = {}, voiceAvailable = false,
                    onVoiceInput = {}, composerFocus = requester, onRemoveAttachment = {}, onClearAttachments = {},
                    onSend = {}, onCancelSend = {}, onQueue = { choices.add(it) }
                )
            }
        }
        val button = compose.onNodeWithContentDescription("Send after this reply")
        val config = button.fetchSemanticsNode().config
        assertEquals("Send now", config[SemanticsActions.OnLongClick].label)
        val sendNow = config[SemanticsActions.CustomActions].single { it.label == "Send now" }
        button.performClick()
        compose.runOnIdle {
            assertEquals(listOf(false), choices)
            assertTrue(sendNow.action())
            assertEquals(listOf(false, true), choices)
        }
    }

    @Test fun liftingAFingerFromStopAfterAReplyEndsCannotSubmitAnotherDraft() {
        val sending = mutableStateOf(true)
        val events = mutableListOf<String>()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                val stop = sending.value
                SunButton(
                    icon = OrbitIcons.ArrowUpward,
                    contentDescription = if (stop) "Stop" else "Send",
                    stopping = stop,
                    onClick = { events.add(if (stop) "stop" else "send") }
                )
            }
        }
        compose.onNodeWithContentDescription("Stop").performTouchInput { down(center) }
        compose.runOnIdle { sending.value = false }
        val send = compose.onNodeWithContentDescription("Send")
        send.performTouchInput { up() }
        compose.runOnIdle { assertTrue("A lifted finger submitted a different action: $events", events.isEmpty()) }
        send.performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("send"), events) }
    }

    @Test fun onlyAnAppendedTurnMovesAndStreamingDoesNotReplayIt() {
        val chat = mutableStateOf("a")
        val open = ChatMessage("first", "1", MessageRole.USER, "First", 1)
        val send = ChatMessage("second", "2", MessageRole.USER, "Second", 2)
        val reply = ChatMessage("answer", "2", MessageRole.ASSISTANT, "", 3)
        val messages = mutableStateOf(listOf(open))
        val reduced = mutableStateOf(false)
        lateinit var incoming: IncomingTurn
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced.value)) {
                incoming = rememberIncomingTurn(chat.value, messages.value, sending = true)
            }
        }
        compose.mainClock.autoAdvance = false
        fun update(rows: List<ChatMessage>) {
            compose.runOnIdle { messages.value = rows }
            advance()
        }
        compose.runOnIdle { assertSame(IncomingTurn.None, incoming) }
        update(listOf(open, send, reply))
        val arrival = compose.runOnIdle {
            assertSame(Modifier, Modifier.turnArrival(incoming, 0))
            assertNotSame(Modifier, Modifier.turnArrival(incoming, 1))
            assertSame(Modifier.turnArrival(incoming, 1), Modifier.turnArrival(incoming, 2))
            incoming
        }
        update(listOf(open, send, reply.copy(content = "First word")))
        compose.runOnIdle { assertSame(arrival, incoming) }
        advance(800)
        update(listOf(open, send, reply.copy(content = "Done")))
        compose.runOnIdle { assertSame(IncomingTurn.None, incoming); chat.value = "b" }
        update(listOf(open, send, reply, open.copy(id = "third")))
        compose.runOnIdle { assertSame(IncomingTurn.None, incoming); reduced.value = true }
        update(messages.value + reply.copy(id = "last"))
        compose.runOnIdle { assertSame(IncomingTurn.None, incoming) }
        compose.mainClock.autoAdvance = true
    }

    @Test fun aSheetOrMenuCanSettleOnceAndDropItsLayerWhenMotionIsTurnedOff() {
        val open = mutableStateOf(false)
        val reduced = mutableStateOf(false)
        var sheet: Modifier = Modifier
        var menu: Modifier = Modifier
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced.value)) {
                if (open.value) {
                    sheet = Modifier.orbitLift()
                    menu = Modifier.orbitLift(fast = true)
                }
            }
        }
        compose.mainClock.autoAdvance = false
        fun change(block: () -> Unit) {
            compose.runOnIdle(block)
            advance()
        }
        fun checkTransient(active: Boolean) {
            compose.runOnIdle {
                assertEquals(active, sheet !== Modifier)
                assertEquals(active, menu !== Modifier)
            }
        }
        change { open.value = true }
        checkTransient(true)
        change { reduced.value = true }
        checkTransient(false)
        change { reduced.value = false }
        checkTransient(false)
        change { open.value = false }
        change { open.value = true }
        checkTransient(true)
        advance(800)
        checkTransient(false)
        compose.mainClock.autoAdvance = true
    }

    @Test fun menuAndSheetKeepOneReachableActionAtLargeType() {
        val showMenu = mutableStateOf(true)
        val showSheet = mutableStateOf(false)
        val actions = mutableListOf<String>()
        compose.atLargeType {
            OrbitMenu(showMenu.value, onDismissRequest = { showMenu.value = false }) {
                OrbitMenuItem(text = { Text("Report") }, onClick = {
                    actions.add("menu")
                    showMenu.value = false
                    showSheet.value = true
                })
            }
            if (showSheet.value) DiagnosticsSheet(emptyList(), onClear = {}, onDismiss = {
                actions.add("sheet")
                showSheet.value = false
            })
        }
        compose.onNodeWithText("Report").assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithText("Done").performScrollTo().assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(listOf("menu", "sheet"), actions) }
    }

    @Test fun explicitCopyTicksOnlyAfterSuccessAndHonoursTheAppearanceSwitch() {
        val context = RuntimeEnvironment.getApplication()
        val noClipboard = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.CLIPBOARD_SERVICE) null else super.getSystemService(name)
        }
        assertFalse(copyOrbitText(noClipboard, "Sample", "No clipboard", recorder))
        assertTrue(copyOrbitText(context, "Sample", "Muted", GatedHapticFeedback(recorder, false)))
        assertTrue(ticks.isEmpty())
        compose.atLargeType {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                MarkdownMessage("```txt\nA note\n```")
            }
        }
        compose.onNodeWithText("Copy").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf(HapticFeedbackType.TextHandleMove), ticks)
            assertEquals("A note", context.getSystemService(ClipboardManager::class.java)!!
                .primaryClip!!.getItemAt(0).text.toString().trim())
        }
    }
}
