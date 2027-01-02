package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.ui.theme.lightTick
import androidx.compose.ui.platform.LocalHapticFeedback
import com.hydrogen.ai.ui.components.OrbitNotices
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hydrogen.ai.R
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.ui.ChatUiState
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.MessageSpeaker
import com.hydrogen.ai.ui.appendDictation
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.rememberMessageSpeaker
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Dictation and voice chat for the chat screen. Voice runs inside Pagoda with the phone's own recognizer (on-device when
 * the phone can do it). No system popup. Pagoda gets text back from the recognizer and never stores audio.
 */
internal class ChatVoice(
    private val context: Context,
    private val viewModel: ChatViewModel,
    val speech: InAppSpeech,
    /** One speaker for the whole screen: message "Read aloud" buttons and hands-free voice chat share it. */
    val speaker: MessageSpeaker,
    val manualTurn: ManualVoiceTurn,
    private val resources: () -> Resources,
    /** Says why voice chat ended. */
    private val tell: (String) -> Unit,
    /** Felt when dictation or voice chat starts and when it ends. */
    private val tick: () -> Unit = {},
    val live: LiveVoice = LiveVoice(context, viewModel, resources, tell, tick)
) {
    val available = speech.available
    /** The phone's own recognizer, or a live model when the service has one. */
    val canChat get() = available || live.offered.isNotEmpty()
    var micNeeded by mutableStateOf(false)
    internal lateinit var askForMic: () -> Unit
    private var afterMicGranted by mutableStateOf<(() -> Unit)?>(null)

    // Dictation: words appear in the message box as you talk; the check keeps them unsent. If it stops early, the
    // words heard so far are still kept, and a note above the composer offers to keep talking.
    var dictationNote by mutableStateOf<Pair<String, Boolean>?>(null)

    // Only hands-free sessions restart the microphone after playback.
    var choosingMode by mutableStateOf(false)
        private set
    var manual by mutableStateOf(false)
        private set
    var chatting by mutableStateOf(false)
        private set
    private var target by mutableStateOf<String?>(null)
    private var awaitFrom by mutableStateOf<Int?>(null)
    var muted by mutableStateOf(false)
        private set
    private var spoken by mutableStateOf<String?>(null)
    /** [spoken] is already a message in the chat, so the bar under it need not repeat it. */
    private var spokenInChat by mutableStateOf(false)
    private var quietTurns by mutableIntStateOf(0)

    val phase: VoiceConversation.Phase?
        get() = when {
            live.session != null -> live.session?.phase
            !chatting -> null
            speaker.speakingId != null -> VoiceConversation.Phase.SPEAKING
            awaitFrom != null -> VoiceConversation.Phase.THINKING
            else -> VoiceConversation.Phase.LISTENING
        }
    val listening get() = chatting && speech.active && speech.mode == InAppSpeech.Mode.TURN
    val dictating get() = speech.active && speech.mode == InAppSpeech.Mode.DICTATION
    val caption: String?
        get() = if (listening) Dictation.transcript(speech.committed, speech.partial) ?: spoken else manualTurn.preview ?: spoken
    /** What the bar shows above itself: words that are not in the chat yet, or why the microphone stopped. */
    val pendingCaption: String?
        get() = caption?.takeIf { phase == VoiceConversation.Phase.LISTENING && (it != spoken || !spokenInChat) }
    val privacy get() = speechPrivacy(resources(), speech.usesOnDevice)

    fun micAnswered(granted: Boolean) {
        val next = afterMicGranted
        afterMicGranted = null
        if (next != null && speech.inForeground) {
            if (granted) next() else micNeeded = true
        }
    }

    private fun withMic(action: () -> Unit) {
        val target = viewModel.uiState.value.activeConversationId
        val stillHere = {
            if (speech.inForeground && target == viewModel.uiState.value.activeConversationId) action()
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            stillHere()
        } else if (afterMicGranted == null) {
            afterMicGranted = stillHere
            try {
                askForMic()
            } catch (_: RuntimeException) {
                afterMicGranted = null
                micNeeded = true
            }
        }
    }

    fun startDictation() {
        if (available) withMic {
            val target = viewModel.uiState.value.activeConversationId
            speaker.stop()
            dictationNote = null
            val sameChat = { viewModel.uiState.value.activeConversationId == target }
            speech.start(
                InAppSpeech.Mode.DICTATION,
                onResult = { heard ->
                    tick()
                    // Words stay with the chat they were spoken in, even if another one is open by now.
                    if (heard != null) viewModel.appendDictation(target, heard)
                    else if (sameChat()) dictationNote = Dictation.NO_SPEECH_MESSAGE to true
                },
                onFailure = { message -> if (sameChat()) dictationNote = message to true },
                onInterrupted = { message -> if (sameChat()) dictationNote = message to true },
                onNotice = { message -> if (sameChat()) dictationNote = message to false }
            )
            if (dictating) tick()
        }
    }

    fun startChat() {
        if (canChat && !chatting && live.session == null && afterMicGranted == null) {
            speaker.stop()
            speech.cancel()
            if (available) choosingMode = true else live.choosing = true
        }
    }

    fun dismissModes() { choosingMode = false }

    fun chooseLive() {
        choosingMode = false
        live.choosing = true
    }

    fun startLive(model: LiveModel) {
        if (live.choosing) {
            live.choosing = false
            withMic { live.start(model) }
        }
    }

    fun chooseMode(manual: Boolean) {
        if (choosingMode) {
            choosingMode = false
            withMic {
                target = viewModel.uiState.value.activeConversationId
                this.manual = manual
                chatting = true
                tick()
                if (!manual) listenTurn()
            }
        }
    }

    fun endChat(reason: String?) {
        if (chatting) {
            chatting = false
            target = null
            awaitFrom = null
            muted = false
            spoken = null
            quietTurns = 0
            manualTurn.cancel()
            if (speech.mode == InAppSpeech.Mode.TURN) speech.cancel()
            speaker.stop()
            tick()
            reason?.let(tell)
        }
    }

    /** End immediately on stop: a backgrounded screen may not recompose until it is visible again. */
    fun clearSession() {
        choosingMode = false
        afterMicGranted = null
        live.end()
        endChat(null)
        // Runs before the recognizer's own stop observer, so cancelling here would throw dictated words away.
        speech.stopKeepingWords()
    }

    private fun receiveTurn(heard: String) {
        if (!chatting || muted || !speech.inForeground || awaitFrom != null) return
        if (!viewModel.uiState.value.acceptsVoiceTurn(target)) {
            endChat("The chat changed. Check your draft before sending.")
            return
        }
        if (VoiceConversation.isStopPhrase(heard)) {
            endChat(null)
            return
        }
        quietTurns = 0
        spoken = heard
        spokenInChat = true
        val before = viewModel.uiState.value.activeConversation?.messages?.size ?: 0
        viewModel.updateDraft(heard)
        viewModel.sendMessage()
        val after = viewModel.uiState.value.activeConversation?.messages?.size ?: 0
        if (after > before) awaitFrom = before
        else if (viewModel.uiState.value.photoJobPrompt != null) endChat("This send needs your OK first, so voice chat ended.")
        else if (viewModel.uiState.value.needsConnectionChoice) endChat("Choose a model for this chat first. Nothing was sent.")
        else endChat("Couldn't send that, so voice chat ended.")
    }

    fun startManualTurn(held: Boolean): ((Boolean) -> Unit)? {
        if (!chatting || !manual || muted || awaitFrom != null || speaker.speakingId != null ||
            manualTurn.active || !speech.inForeground
        ) return null
        if (!viewModel.uiState.value.acceptsVoiceTurn(target)) {
            endChat("The chat changed. Check your draft before sending.")
            return null
        }
        spoken = null
        return manualTurn.begin(held, ::receiveTurn) { error ->
            spoken = error
            spokenInChat = false
            if (error == Dictation.MIC_PERMISSION_MESSAGE) micNeeded = true
        }
    }

    private fun listenTurn() {
        if (!chatting || manual || muted || !speech.inForeground) return
        if (!viewModel.uiState.value.acceptsVoiceTurn(target)) {
            endChat("The chat changed. Check your draft before sending.")
            return
        }
        speech.start(
            InAppSpeech.Mode.TURN,
            onResult = { heard ->
                if (heard != null) receiveTurn(heard)
                else if (chatting && !muted && !manual && speech.inForeground) {
                    // Two quiet turns in a row leave the mic off.
                    quietTurns++
                    if (quietTurns < 2) listenTurn() else notice(Dictation.NO_SPEECH_MESSAGE)
                }
            },
            onFailure = { message -> if (chatting) notice(message) }
        )
    }

    private fun notice(message: String) {
        spoken = speechNotice(resources(), message)
        spokenInChat = false
    }

    /** The person moved on to something else in the chat, or a page covers it. The microphone must not stay on unseen. */
    fun leave(reason: String? = null) {
        if (live.session != null) reason?.let(tell)
        live.end()
        choosingMode = false
        endChat(reason)
    }

    /** Only hands-free turns may request a new microphone session here. */
    fun spokenReplyEnded(finished: Boolean) {
        if (chatting && !manual && awaitFrom == null) {
            if (finished) listenTurn() else endChat("Couldn't read the reply aloud, so voice chat ended.")
        }
    }

    fun toggleMute() {
        if (muted) {
            muted = false
            quietTurns = 0
            if (!manual && phase == VoiceConversation.Phase.LISTENING) withMic { listenTurn() }
        } else {
            val wasListening = listening
            muted = true
            manualTurn.cancel()
            if (wasListening) speech.cancel()
        }
    }

    fun tapOrb() {
        if (!chatting) return
        if (manual) {
            when {
                speaker.speakingId != null -> speaker.stop()
                manualTurn.active -> manualTurn.finishTap()
                else -> startManualTurn(held = false)
            }
        } else when (val tap = orbTap(speaker.speakingId != null, awaitFrom != null, listening, muted)) {
            OrbTap.STOP_READING -> speaker.stop()
            OrbTap.WAIT -> Unit
            OrbTap.FINISH -> speech.finish()
            OrbTap.INTERRUPT_AND_TALK, OrbTap.TALK -> {
                if (tap == OrbTap.INTERRUPT_AND_TALK) speaker.stop()
                muted = false
                quietTurns = 0
                withMic { listenTurn() }
            }
        }
    }

    @Composable
    internal fun Effects(state: ChatUiState) {
        LaunchedEffect(state.activeConversationId) { dictationNote = null }
        DisposableEffect(manualTurn) { onDispose { manualTurn.cancel() } }
        if (choosingMode) VoiceModeDialog(note = privacy, onDismiss = ::dismissModes, onSelect = ::chooseMode,
            onLive = if (live.offered.isEmpty()) null else ::chooseLive)
        if (live.choosing) LiveVoiceDialog(live.offered, onStart = ::startLive, onDismiss = { live.choosing = false })
        SideEffect { speaker.onFinished = { _, finished -> spokenReplyEnded(finished) } }
        // The caption keeps Pagoda's last spoken sentence after it stops talking.
        LaunchedEffect(speaker.caption) {
            val said = speaker.caption ?: return@LaunchedEffect
            if (chatting) { spoken = said; spokenInChat = true }
        }
        // The message being changed is in the message box, which the bar covers.
        LaunchedEffect(state.editingMessageId) {
            if (state.editingMessageId != null && phase != null) leave("The chat changed. Check your draft before sending.")
        }
        val messages = state.activeConversation?.messages.orEmpty()
        LaunchedEffect(awaitFrom, messages, state.isSending) {
            val from = awaitFrom ?: return@LaunchedEffect
            if (!speech.inForeground || target != state.activeConversationId) return@LaunchedEffect
            when (val next = VoiceConversation.afterSend(messages, state.isSending, from)) {
                VoiceConversation.Next.Wait -> Unit
                is VoiceConversation.Next.Speak -> {
                    awaitFrom = null
                    val reply = PdfMarkdown.plainText(AskPcProposals.displayText(next.message.content))
                    if (!speaker.speak(next.message.id, reply) && !manual) listenTurn()
                }
                is VoiceConversation.Next.End -> endChat(next.reason)
            }
        }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
            if ((chatting && manual) || live.session != null) clearSession()
        }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
            speech.stopForBackground()
            clearSession()
        }
        LaunchedEffect(state.activeConversationId) { clearSession() }
    }
}

@Composable
internal fun rememberChatVoice(viewModel: ChatViewModel, state: ChatUiState, tell: (String) -> Unit): ChatVoice {
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val say by rememberUpdatedState(tell)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val speech = rememberInAppSpeech()
    val speaker = rememberMessageSpeaker()
    val voice = remember(speech, viewModel) {
        ChatVoice(context, viewModel, speech, speaker, ManualVoiceTurn(context, speech), { resources }, tell = { say(it) },
            tick = { if (speech.inForeground) haptics.lightTick() })
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), voice::micAnswered)
    voice.askForMic = { microphone.launch(Manifest.permission.RECORD_AUDIO) }
    voice.Effects(state)
    return voice
}

/** The full-screen voice chat, over the chat while one is running. */
@Composable
internal fun VoiceChatOverlay(voice: ChatVoice) {
    val phase = voice.phase
    AnimatedVisibility(
        visible = phase != null,
        enter = fadeIn(OrbitTheme.motion.enter()),
        exit = fadeOut(OrbitTheme.motion.tap())
    ) {
        val live = voice.live.session
        if (live != null) LiveVoiceScreen(live, onEnd = voice.live::end)
        else VoiceChatScreen(
            phase = phase ?: VoiceConversation.Phase.LISTENING,
            listening = voice.listening,
            level = voice.speech.level,
            muted = voice.muted,
            manual = voice.manualTurn.takeIf { voice.manual },
            onHold = { voice.startManualTurn(held = true) },
            caption = voice.caption,
            note = voice.privacy,
            onOrbTap = voice::tapOrb,
            onToggleMute = voice::toggleMute,
            onEnd = { voice.endChat(null) }
        )
    }
}

/** Voice chat under the chat, in place of the message box. */
@Composable
internal fun VoiceDock(voice: ChatVoice, backEnabled: Boolean) {
    val live = voice.live.session
    if (live != null) LiveVoiceScreen(live, docked = true, backEnabled = backEnabled, onEnd = voice.live::end)
    else voice.phase?.let { phase ->
        VoiceBar(
            phase = phase,
            listening = voice.listening,
            level = voice.speech.level,
            muted = voice.muted,
            manual = voice.manualTurn.takeIf { voice.manual },
            onHold = { voice.startManualTurn(held = true) },
            caption = voice.pendingCaption,
            onRingTap = voice::tapOrb,
            onToggleMute = voice::toggleMute,
            onEnd = { voice.endChat(null) },
            backEnabled = backEnabled
        )
    }
}

/** Shown when the microphone permission is off: what it is for, and the way to the phone's settings. */
@Composable
internal fun MicrophoneOffDialog(voice: ChatVoice) {
    if (!voice.micNeeded) return
    val context = LocalContext.current
    val uiResources = LocalResources.current
    OrbitDialog(
        title = uiResources.getString(R.string.ui_microphone_is_off),
        onDismiss = { voice.micNeeded = false },
        confirm = OrbitDialogAction(uiResources.getString(R.string.ui_open_settings)) {
            voice.micNeeded = false
            try {
                context.startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                )
            } catch (_: ActivityNotFoundException) {
                OrbitNotices.show(uiResources.getString(R.string.ui_couldn_t_open_settings))
            }
        },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.ui_not_now)) { voice.micNeeded = false }
    ) {
        Text(
            uiResources.getString(R.string.dictation_permission_and_privacy, speechNotice(uiResources, Dictation.MIC_PERMISSION_MESSAGE),
                voice.privacy)
        )
    }
}
