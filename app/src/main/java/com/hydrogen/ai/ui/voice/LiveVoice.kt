package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.ui.components.OrbitNote
import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.network.LiveDial
import com.hydrogen.ai.network.OpenAiLiveDial
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.addLiveTurn
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.startLiveTalk
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay

/** Talking with a speech model directly, as a choice beside the phone's own speech recognition. Off until chosen, every time. */
internal class LiveVoice(
    private val viewModel: ChatViewModel,
    private val resources: () -> Resources,
    private val tell: (String) -> Unit,
    private val dial: LiveDial,
    private val audio: () -> LiveAudio,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val post: (() -> Unit) -> Unit = Handler(Looper.getMainLooper()).let { main -> { work -> main.post(work) } },
    /** Felt when a conversation starts and when it ends. */
    private val tick: () -> Unit = {}
) {
    constructor(context: Context, viewModel: ChatViewModel, resources: () -> Resources, tell: (String) -> Unit, tick: () -> Unit) :
        this(viewModel, resources, tell, OpenAiLiveDial(), { PhoneLiveAudio(context) }, tick = tick)

    var choosing by mutableStateOf(false)
    var session by mutableStateOf<LiveSession?>(null)
        private set

    val offered: List<LiveModel> get() = LiveModel.offered(viewModel.uiState.value.relayConfig)

    /** Call only with the microphone allowed. */
    fun start(model: LiveModel) {
        if (session != null) return
        val talk = viewModel.startLiveTalk() ?: return
        session = LiveSession(model, talk, dial, audio(), now, post, resources().getString(R.string.live_unwritten),
            { viewModel.addLiveTurn(talk.chatId, model, it) }) { reason, error ->
            session = null
            tick()
            val words = when (reason) {
                LiveEnd.PERSON -> null
                LiveEnd.QUIET -> R.string.live_ended_quiet
                LiveEnd.CAP -> R.string.live_ended_cap
                LiveEnd.SOUND -> R.string.live_ended_sound
                LiveEnd.NO_ANSWER -> R.string.live_ended_no_answer
                LiveEnd.CHAT_GONE -> R.string.live_ended_chat
                LiveEnd.SERVICE_ENDED -> R.string.live_ended_service
                LiveEnd.REFUSED, LiveEnd.FAILED -> null
            }
            (error?.userMessage ?: words?.let { resources().getString(it) })?.let(tell)
        }
        tick()
    }

    fun end() {
        choosing = false
        session?.end(LiveEnd.PERSON)
    }
}

/** Says who hears the person, what goes along and what it costs, before anything is sent. */
@Composable
internal fun LiveVoiceDialog(models: List<LiveModel>, onStart: (LiveModel) -> Unit, onDismiss: () -> Unit) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    OrbitDialog(
        title = uiResources.getString(R.string.live_title),
        onDismiss = onDismiss,
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { onDismiss() }
    ) {
        OrbitNote(uiResources.getString(R.string.live_what_goes), uiResources.getString(R.string.live_what_goes_details), color = colors.text, style = OrbitTheme.type.bodyMedium)
        models.forEach { model ->
            VoiceChoice(uiResources.getString(if (model == LiveModel.MINI) R.string.live_mini else R.string.live_full),
                uiResources.getString(R.string.live_price, centsUp(model.minuteNanoUsd))) { onStart(model) }
        }
        Text(uiResources.getString(R.string.live_price_note), Modifier.fillMaxWidth(), color = colors.muted, style = OrbitTheme.type.bodySmall)
    }
}

/** Rounds up to a whole cent, so the price shown is never too low because of rounding. */
internal fun centsUp(nanoUsd: Long): String = PhotoJobCost.dollars((nanoUsd + 9_999_999) / 10_000_000 * 10_000_000)

@Composable
internal fun LiveVoiceScreen(session: LiveSession, docked: Boolean = false, backEnabled: Boolean = true, onEnd: () -> Unit) {
    val uiResources = LocalResources.current
    LaunchedEffect(session) {
        while (true) {
            session.tick()
            delay(TICK_MS)
        }
    }
    val spent = uiResources.getString(R.string.live_spent, PhotoJobCost.dollars(session.costNanoUsd))
    val hint = remember(session.headphones, uiResources) { if (session.headphones) null else uiResources.getString(R.string.live_headphones) }
    val look = LiveLook(spent, hint, if (session.connecting) uiResources.getString(R.string.live_connecting) else null)
    val tapRing = { if (session.speaking) session.interrupt() else if (session.muted) session.toggleMute() }
    if (docked) VoiceBar(
        phase = session.phase,
        listening = !session.muted,
        level = session.level,
        muted = session.muted,
        caption = session.caption ?: hint,
        onRingTap = tapRing,
        onToggleMute = session::toggleMute,
        onEnd = onEnd,
        backEnabled = backEnabled,
        live = look
    ) else VoiceChatScreen(
        phase = session.phase,
        listening = !session.muted,
        level = session.level,
        muted = session.muted,
        caption = session.caption,
        note = "",
        onOrbTap = tapRing,
        onToggleMute = session::toggleMute,
        onEnd = onEnd,
        live = look
    )
}

/** How the voice screen differs in a live conversation: the line at the top, and a status of its own while connecting. */
internal class LiveLook(val spent: String, hint: String?, val status: String?) {
    val header = listOfNotNull(spent, hint).joinToString("\n")
}

private const val TICK_MS = 80L
