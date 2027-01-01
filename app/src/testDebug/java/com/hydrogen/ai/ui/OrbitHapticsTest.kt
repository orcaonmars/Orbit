package com.hydrogen.ai.ui

import android.Manifest
import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.desktop.DeskSummary
import com.hydrogen.ai.desktop.DeskTask
import com.hydrogen.ai.desktop.stage
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.Project
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.components.OrbitFilterChip
import com.hydrogen.ai.ui.components.orbitChoice
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.GatedHapticFeedback
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.RunCue
import com.hydrogen.ai.ui.theme.RunFeedback
import com.hydrogen.ai.ui.theme.RunStage
import com.hydrogen.ai.ui.theme.RunWatch
import com.hydrogen.ai.ui.theme.confirm
import com.hydrogen.ai.ui.theme.lightTick
import com.hydrogen.ai.ui.theme.longPress
import com.hydrogen.ai.ui.theme.reject
import com.hydrogen.ai.ui.theme.segmentTick
import com.hydrogen.ai.ui.theme.toggled
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer

/** Which moments can be felt, and which stay still. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class OrbitHapticsTest {
    @get:Rule val compose = createNamedComposeRule()
    private val felt = mutableListOf<HapticFeedbackType>()
    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { felt.add(hapticFeedbackType) }
    }

    private fun feels(first: HapticFeedbackType? = null, second: HapticFeedbackType? = null) {
        compose.waitForIdle()
        assertEquals(listOfNotNull(first, second), felt.toList())
        felt.clear()
    }

    @Test fun olderPhonesStayStillExceptForAConfirmation() {
        recorder.toggled(true, 34); recorder.toggled(false, 34); recorder.segmentTick(34); recorder.reject(30)
        assertEquals(listOf(HapticFeedbackType.ToggleOn, HapticFeedbackType.ToggleOff, HapticFeedbackType.SegmentTick,
            HapticFeedbackType.Reject), felt)
        felt.clear()
        recorder.toggled(true, 33); recorder.toggled(false, 33); recorder.segmentTick(33); recorder.reject(29)
        assertEquals(emptyList<HapticFeedbackType>(), felt)
        recorder.confirm(30); recorder.confirm(29); recorder.longPress()
        assertEquals(listOf(HapticFeedbackType.Confirm, HapticFeedbackType.LongPress, HapticFeedbackType.LongPress), felt)
    }

    @Test fun aBrokenHapticServiceNeverStopsTheAction() {
        val broken = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = error("No service")
        }
        broken.lightTick(); broken.segmentTick(); broken.toggled(true); broken.longPress(); broken.confirm(); broken.reject()
    }

    @Test fun switchesAndChoicesAreFeltOnlyWhenTheyChange() {
        val on = mutableStateOf(false)
        val picked = mutableStateOf("A")
        compose.setContent { HydrogenAITheme { CompositionLocalProvider(LocalHapticFeedback provides recorder) {
            Column {
                Text("Switch", Modifier.orbitToggle(on.value) { on.value = it })
                listOf("A", "B").forEach { Text(it, Modifier.orbitChoice(picked.value == it) { picked.value = it }) }
                OrbitFilterChip(false, {}, { Text("Chip") })
            }
        } } }
        compose.onNodeWithText("Switch").performClick()
        compose.onNodeWithText("Switch").performClick()
        feels(HapticFeedbackType.ToggleOn, HapticFeedbackType.ToggleOff)
        compose.onNodeWithText("A").performClick()
        feels()
        compose.onNodeWithText("B").performClick()
        feels(HapticFeedbackType.SegmentTick)
        compose.onNodeWithText("Chip").performClick()
        feels(HapticFeedbackType.SegmentTick)
    }

    @Test fun turningHapticsOnIsFeltOnceTheyAreOn() {
        val prefs = mutableStateOf(AppearancePrefs(haptics = false))
        compose.setContent { HydrogenAITheme {
            CompositionLocalProvider(LocalHapticFeedback provides GatedHapticFeedback(recorder, prefs.value.haptics)) {
                AppearancePanel(AppearanceController(prefs.value) { prefs.value = it }, Modifier.verticalScroll(rememberScrollState()))
            }
        } }
        fun tap() = compose.onNode(hasText("Haptics") and hasClickAction()).performScrollTo().performClick()
        tap()
        feels(HapticFeedbackType.ToggleOn)
        tap()
        feels(HapticFeedbackType.ToggleOff)
    }

    private val reply = ChatMessage("reply", "ask", MessageRole.ASSISTANT, "", 1L, status = MessageStatus.STREAMING)
    private val host = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private fun show(first: ChatMessage, reading: Boolean = false): (ChatMessage) -> Unit {
        val message = mutableStateOf(first)
        compose.setContent { HydrogenAITheme { CompositionLocalProvider(
            LocalHapticFeedback provides recorder, LocalLifecycleOwner provides host
        ) { MessageItem(message.value, isSending = false, onRetry = {}, canEdit = { false }, readingPhotos = reading) } } }
        feels()
        return { compose.runOnIdle { message.value = it } }
    }

    @Test fun aLongReplyThatFinishesOnScreenIsFeltAndItsWordsAreNot() {
        val update = show(reply)
        update(reply.copy(content = "First words"))
        feels()
        update(reply.copy(content = "All words", status = MessageStatus.COMPLETED, replyMs = 60_001))
        feels(HapticFeedbackType.Confirm)
    }

    @Test fun aShortReplyIsNot() {
        show(reply)(reply.copy(content = "Quick", status = MessageStatus.COMPLETED, replyMs = 60_000))
        feels()
    }

    @Test fun aBatchOfPhotosIsFeltHoweverFast() {
        show(reply, reading = true)(reply.copy(content = "Receipts", status = MessageStatus.COMPLETED, replyMs = 9_000))
        feels(HapticFeedbackType.Confirm)
    }

    @Test fun aFailedSendIsFelt() {
        show(reply)(reply.copy(status = MessageStatus.FAILED))
        feels(HapticFeedbackType.Reject)
    }

    @Test fun aReplyThatEndedInTheBackgroundStaysQuiet() {
        val update = show(reply)
        compose.runOnUiThread { host.lifecycle.currentState = Lifecycle.State.CREATED }
        update(reply.copy(content = "Done", status = MessageStatus.COMPLETED, replyMs = 90_000))
        compose.runOnUiThread { host.lifecycle.currentState = Lifecycle.State.RESUMED }
        feels()
    }

    @Test fun runsOnThePcCountFromWhenTheyWereSeenRunning() {
        var now = 0L
        val watch = RunWatch { now }
        assertNull("Already done", watch.update(mapOf("a" to RunStage.DONE)))
        assertNull(watch.update(mapOf("a" to RunStage.RUNNING, "b" to RunStage.RUNNING)))
        now = 30_000
        assertNull("Short", watch.update(mapOf("a" to RunStage.RUNNING, "b" to RunStage.DONE)))
        assertNull(watch.update(mapOf("a" to RunStage.WAITING)))
        now = 60_001
        assertEquals("A question in between does not reset it", RunCue.FINISHED, watch.update(mapOf("a" to RunStage.DONE)))
        assertNull("Once", watch.update(mapOf("a" to RunStage.DONE)))
        watch.update(mapOf("a" to RunStage.RUNNING, "b" to RunStage.RUNNING, "c" to RunStage.RUNNING))
        now = 200_000
        assertEquals("One cue", RunCue.FAILED, watch.update(mapOf("a" to RunStage.DONE, "b" to RunStage.FAILED, "c" to RunStage.STOPPED)))
        watch.update(mapOf("a" to RunStage.RUNNING))
        now = 400_000
        watch.leave()
        assertNull("Ended while away", watch.update(mapOf("a" to RunStage.DONE)))
    }

    @Test fun aFailedPcTaskIsFeltOnScreen() {
        fun task(state: String, pending: Int = 0, error: String? = null) = DeskTask(
            DeskSummary("task_1", "Demo task", "Demo", "act", state, pending), 1L, emptyList(), emptyList(), emptyList(), false, error = error)
        assertEquals(listOf(RunStage.RUNNING, RunStage.WAITING, RunStage.WAITING, RunStage.DONE, RunStage.FAILED, RunStage.STOPPED),
            listOf(task("working"), task("working", pending = 1), task("waiting"), task("finished"), task("idle", error = "Lost"), task("idle")).map { it.stage })
        val shown = mutableStateOf(task("working"))
        compose.setContent { CompositionLocalProvider(LocalHapticFeedback provides recorder) {
            RunFeedback(mapOf("task_1" to shown.value.stage))
        } }
        feels()
        compose.runOnIdle { shown.value = task("idle", error = "The service said no") }
        feels(HapticFeedbackType.Reject)
    }

    @Test fun openingAChatOrProjectFromTheListIsFelt() {
        val opened = mutableListOf<String>()
        val state = ChatUiState(
            conversations = listOf(Conversation("chat", "Garden plan", 1L, 1L,
                messages = listOf(ChatMessage("ask", "ask", MessageRole.USER, "Tulips", 1L)))),
            projects = listOf(Project("project", "Museum"))
        )
        compose.setContent { HydrogenAITheme { CompositionLocalProvider(LocalHapticFeedback provides recorder) {
            ConversationDrawerContent(state, view = DrawerView.MAIN, backEnabled = false, onViewChange = { opened += it }, onNewChat = {},
                onNewChatInProject = {}, onSelect = { opened += it }, onDelete = {}, onRename = { _, _ -> }, onTogglePin = {},
                onArchive = { _, _ -> }, onMoveToProject = { _, _ -> }, onEditProject = {}, onNewProject = {}, onRetryProjects = {}, onOpenSettings = {})
        } } }
        compose.onNodeWithText("Garden plan").performClick()
        feels(HapticFeedbackType.TextHandleMove)
        compose.onNodeWithText("Museum").performClick()
        feels(HapticFeedbackType.TextHandleMove)
        assertEquals(listOf("chat", DrawerView.project("project")), opened)
    }

    @Test fun dictationAndVoiceChatAreFeltWhenTheyStartAndEnd() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val vm = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(Conversation("chat", "Chat", 1L, 1L))
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = error("Nothing is sent")
            }
        )
        compose.setContent { HydrogenAITheme { CompositionLocalProvider(LocalHapticFeedback provides recorder) { ChatScreen(vm) } } }
        compose.onNodeWithContentDescription("Dictate").performClick()
        feels(HapticFeedbackType.TextHandleMove)
        val engine = compose.runOnIdle { shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()) }
        val words = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf("Painted sundial")) }
        compose.runOnIdle { engine.triggerOnPartialResults(words) }
        feels()
        compose.onNodeWithContentDescription("Stop and keep the text").performClick()
        compose.runOnIdle { engine.triggerOnResults(words) }
        feels(HapticFeedbackType.TextHandleMove)
        compose.runOnIdle { vm.updateDraft("") }
        compose.onNodeWithContentDescription("Start voice chat").performClick()
        feels()
        compose.onNodeWithText("Push to talk").performScrollTo().performClick()
        feels(HapticFeedbackType.TextHandleMove)
        compose.onNodeWithContentDescription("End voice chat").performClick()
        feels(HapticFeedbackType.TextHandleMove)
        vm.viewModelScope.cancel()
    }
}
