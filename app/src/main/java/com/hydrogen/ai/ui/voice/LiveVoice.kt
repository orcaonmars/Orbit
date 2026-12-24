package com.hydrogen.ai.ui.voice

import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.network.LiveDial
import com.hydrogen.ai.network.OpenAiLiveDial
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.addLiveTurn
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
    private val post: (() -> Unit) -> Unit = Handler(Looper.getMainLooper()).let { main -> { work -> main.post(work) } }
) {
    constructor(context: Context, viewModel: ChatViewModel, resources: () -> Resources, tell: (String) -> Unit) :
        this(viewModel, resources, tell, OpenAiLiveDial(), { PhoneLiveAudio(context) })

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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = OrbitTheme.shapes.xl,
        title = {
            Text(uiResources.getString(R.string.live_title), Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium)
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
                Text(uiResources.getString(R.string.live_what_goes), Modifier.fillMaxWidth(), color = colors.text, style = OrbitTheme.type.bodyMedium)
                models.forEach { model ->
                    VoiceChoice(uiResources.getString(if (model == LiveModel.MINI) R.string.live_mini else R.string.live_full),
                        uiResources.getString(R.string.live_price, centsUp(model.minuteNanoUsd))) { onStart(model) }
                }
                Text(uiResources.getString(R.string.live_price_note), Modifier.fillMaxWidth(), color = colors.muted, style = OrbitTheme.type.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

/** Rounds up to a whole cent, so the price shown is never too low because of rounding. */
internal fun centsUp(nanoUsd: Long): String = PhotoJobCost.dollars((nanoUsd + 9_999_999) / 10_000_000 * 10_000_000)

@Composable
internal fun LiveVoiceScreen(session: LiveSession, onEnd: () -> Unit) {
    val uiResources = LocalResources.current
    LaunchedEffect(session) {
        while (true) {
            session.tick()
            delay(TICK_MS)
        }
    }
    val spent = uiResources.getString(R.string.live_spent, PhotoJobCost.dollars(session.costNanoUsd))
    val hint = remember(session.headphones, uiResources) { if (session.headphones) null else uiResources.getString(R.string.live_headphones) }
    VoiceChatScreen(
        phase = session.phase,
        listening = !session.muted,
        level = session.level,
        muted = session.muted,
        caption = session.caption,
        note = "",
        onOrbTap = { if (session.speaking) session.interrupt() else if (session.muted) session.toggleMute() },
        onToggleMute = session::toggleMute,
        onEnd = onEnd,
        live = LiveLook(listOfNotNull(spent, hint).joinToString("\n"),
            if (session.connecting) uiResources.getString(R.string.live_connecting) else null)
    )
}

/** How the voice screen differs in a live conversation: the line at the top, and a status of its own while connecting. */
internal class LiveLook(val header: String, val status: String?)

private const val TICK_MS = 80L
