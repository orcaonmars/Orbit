package com.hydrogen.ai.ui.voice

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.ui.SunButton
import com.hydrogen.ai.ui.drawThinOrbitMark
import com.hydrogen.ai.ui.rememberOrbitAngle
import com.hydrogen.ai.ui.rememberReducedMotion
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.accentEdge

private val BarWidth = 3.dp
private val BarGap = 3.dp
private val WaveformWidth = BarWidth * Dictation.BAR_COUNT + BarGap * (Dictation.BAR_COUNT - 1)

/**
 * The live mic level: 28 rounded accent bars, newest on the right, scrolling left as you talk.
 * Quiet bars stay as short dots so the strip never looks empty.
 */
@Composable
fun DictationWaveform(levels: List<Float>, modifier: Modifier = Modifier) {
    val color = OrbitTheme.colors.accent
    val bars = Dictation.bars(levels)
    Canvas(modifier.width(WaveformWidth).height(28.dp)) { drawVoiceBars(bars, color) }
}

internal fun DrawScope.drawVoiceBars(bars: List<Float>, color: Color) {
    // The timer and buttons take priority when text is large. Fit every bar into what remains.
    val scale = (size.width / WaveformWidth.toPx()).coerceIn(0f, 1f)
    val barPx = BarWidth.toPx() * scale
    val step = (BarWidth + BarGap).toPx() * scale
    bars.forEachIndexed { index, level ->
        val h = (size.height * level).coerceAtLeast(barPx)
        drawRoundRect(
            color = color,
            topLeft = Offset(index * step, (size.height - h) / 2f),
            size = Size(barPx, h),
            cornerRadius = CornerRadius(barPx / 2f)
        )
    }
}

/**
 * The composer's toolbar while dictating: cancel, the waveform, the timer and the check. The check stops
 * listening and keeps the words in the box without sending them.
 */
@Composable
fun DictationToolbar(speech: InAppSpeech, onCancel: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onCancel) {
            Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_cancel_recording), tint = colors.muted)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = localizedRecordingLabel(uiResources, speech.elapsedMs) },
            contentAlignment = Alignment.Center
        ) {
            DictationWaveform(speech.levels)
        }
        Text(
            text = Dictation.formatElapsed(speech.elapsedMs),
            color = colors.faint,
            style = OrbitTheme.type.labelMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(horizontal = OrbitTheme.space.s)
        )
        SunButton(
            icon = OrbitIcons.Check,
            contentDescription = uiResources.getString(R.string.ui_stop_and_keep_the_text),
            onClick = onDone,
            enabled = !speech.finishing
        )
    }
}

private val OrbSize = 168.dp

/**
 * The voice chat orb: the Pagoda mark as a thin line.
 * Listening: it breathes with your voice, with the dot at rest. Thinking: it turns.
 * Speaking: the ring turns accent and two faint rings ripple out. Reduced motion keeps everything still.
 */
@Composable
fun VoiceOrb(
    phase: VoiceConversation.Phase,
    listening: Boolean,
    level: Float,
    modifier: Modifier = Modifier,
    /** Across the ring. The ripples need half as much again. */
    size: Dp = OrbSize
) {
    val colors = OrbitTheme.colors
    val reducedMotion = rememberReducedMotion()
    val speaking = phase == VoiceConversation.Phase.SPEAKING
    val ringColor by animateColorAsState(if (speaking) colors.accent else colors.line, OrbitTheme.motion.panel(), label = "orb-ring")
    val targetScale = if (!reducedMotion && listening && phase == VoiceConversation.Phase.LISTENING) {
        1f + 0.10f * level.coerceIn(0f, 1f)
    } else {
        1f
    }
    val orbScale by animateFloatAsState(targetScale, OrbitTheme.motion.tap(), label = "orb-scale")
    val degrees by rememberOrbitAngle(
        spinning = phase == VoiceConversation.Phase.THINKING,
        reducedMotion = reducedMotion
    )
    val ripple = if (speaking && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "orb-ripple")
        val p = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(OrbitTheme.motion.cycleMs, easing = LinearEasing), RepeatMode.Restart),
            label = "ripple"
        )
        p
    } else {
        null
    }
    val dotColor = colors.accentEdge
    // Room around the ring for the ripples.
    val dotSize = if (size < OrbSize) 3.dp else 7.dp
    Canvas(modifier.size(size * 1.5f)) {
        val ringRadius = this.size.minDimension / 3f
        val stroke = 2.dp.toPx()
        val dotRadius = dotSize.toPx()
        if (ripple != null) {
            repeat(2) { i ->
                val p = (ripple.value + i * 0.5f) % 1f
                drawCircle(
                    color = colors.accent.copy(alpha = 0.32f * (1f - p)),
                    radius = ringRadius * (1f + 0.42f * p),
                    style = Stroke(width = stroke)
                )
            }
        }
        scale(orbScale) {
            drawThinOrbitMark(ringColor, dotColor, degrees, ringRadius, stroke, dotRadius)
        }
    }
}

/**
 * Full-screen voice chat. The orb in the middle shows what Pagoda is doing; the status line says it
 * in words; the caption shows the last thing said (yours while you talk, Pagoda's sentence while it reads).
 */
@Composable
internal fun VoiceChatScreen(
    phase: VoiceConversation.Phase,
    listening: Boolean,
    level: Float,
    muted: Boolean,
    caption: String?,
    note: String,
    onOrbTap: () -> Unit,
    onToggleMute: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    manual: ManualVoiceTurn? = null,
    onHold: () -> ((Boolean) -> Unit)? = { null },
    live: LiveLook? = null
) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    // The screen shrinks a little with the swipe, and springs back when the swipe is given up.
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler { progress ->
        try {
            progress.collect { backProgress = it.progress }
            onEnd()
        } catch (cancelled: CancellationException) {
            backProgress = 0f
            throw cancelled
        }
    }
    val motion = OrbitTheme.motion
    val status = voiceStatus(uiResources, phase, listening, muted, manual, live)
    Column(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1f - (1f - BACK_SCALE) * backProgress
                scaleY = scaleX
            }
            .background(colors.bg)
            // Absorb taps outside the controls without exposing a phantom full-screen button.
            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
            .semantics { paneTitle = uiResources.getString(R.string.ui_voice_chat) }
            .systemBarsPadding()
            .padding(horizontal = OrbitTheme.space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Keep the mic and end-call controls in reach. Only the conversation scrolls.
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = live?.header ?: if (manual != null) uiResources.getString(R.string.ui_push_to_talk, note) else uiResources.getString(R.string.ui_hands_free, note),
                color = colors.faint,
                style = OrbitTheme.type.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = OrbitTheme.space.l)
            )
            Spacer(Modifier.height(OrbitTheme.space.m))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    // Keep the large touch shortcut, but expose only the pinned action to TalkBack and keys.
                    .focusProperties { canFocus = false }
                    .semantics { hideFromAccessibility() }
                    .clickable(
                        enabled = phase != VoiceConversation.Phase.THINKING && (live == null || phase == VoiceConversation.Phase.SPEAKING) &&
                            (manual == null || phase == VoiceConversation.Phase.SPEAKING),
                        onClick = onOrbTap
                    ),
                contentAlignment = Alignment.Center
            ) {
                VoiceOrb(phase = phase, listening = listening, level = level)
            }
            AnimatedContent(
                targetState = status,
                transitionSpec = { fadeIn(motion.enter()) togetherWith fadeOut(motion.tap()) },
                label = "voice-status"
            ) { text ->
                Text(
                    text = text,
                    color = colors.muted,
                    style = OrbitTheme.type.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Spacer(Modifier.height(OrbitTheme.space.m))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                if (!caption.isNullOrBlank()) Text(
                    text = caption,
                    modifier = Modifier.fillMaxWidth().semantics {
                        // Announce a stopped mic's recovery prompt, not each partial word or spoken caption.
                        if (phase == VoiceConversation.Phase.LISTENING && !listening && !muted) {
                            liveRegion = LiveRegionMode.Polite
                        }
                    },
                    color = colors.text,
                    style = OrbitTheme.type.bodyLarge,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(OrbitTheme.space.s))
        if (manual != null && !muted && phase == VoiceConversation.Phase.LISTENING &&
            !manual.finishing && (!manual.active || manual.held)
        ) {
            HoldToTalk(manual.held, onHold)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OrbitTheme.space.xs, vertical = OrbitTheme.space.m),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            VoiceRoundButton(
                onClick = onToggleMute,
                label = if (muted && manual != null) uiResources.getString(R.string.ui_unmute_mic) else if (muted) uiResources.getString(R.string.ui_turn_mic_on) else uiResources.getString(R.string.ui_mute_mic),
                background = colors.surface2
            ) {
                Icon(if (muted) OrbitIcons.MicOff else OrbitIcons.Mic, contentDescription = null, tint = colors.text)
            }
            val action = voiceAction(uiResources, phase, listening, muted, manual, live)
            if (action != null) {
                VoiceRoundButton(
                    onClick = onOrbTap,
                    label = action,
                    background = colors.accentFill,
                    edge = colors.accentEdge
                ) {
                    Icon(voiceActionIcon(phase, listening, manual), contentDescription = null, tint = colors.onAccent)
                }
            }
            VoiceRoundButton(
                onClick = onEnd,
                label = uiResources.getString(R.string.ui_end_voice_chat),
                background = colors.negative.copy(alpha = 0.18f)
            ) {
                Icon(OrbitIcons.Close, contentDescription = null, tint = colors.negative)
            }
        }
    }
}

/** What Pagoda is doing, in words. */
internal fun voiceStatus(
    uiResources: android.content.res.Resources,
    phase: VoiceConversation.Phase, listening: Boolean, muted: Boolean, manual: ManualVoiceTurn?, live: LiveLook?
): String = live?.status ?: when {
    manual == null -> uiResources.getString(when (phase) {
        VoiceConversation.Phase.SPEAKING -> R.string.ui_speaking_tap_to_interrupt
        VoiceConversation.Phase.THINKING -> R.string.ui_thinking
        VoiceConversation.Phase.LISTENING -> when {
            muted -> R.string.ui_mic_off
            listening -> R.string.ui_listening
            else -> R.string.ui_tap_to_talk
        }
    })
    phase == VoiceConversation.Phase.SPEAKING -> uiResources.getString(R.string.ui_speaking_tap_to_stop)
    phase == VoiceConversation.Phase.THINKING -> uiResources.getString(R.string.ui_thinking_mic_off)
    muted -> uiResources.getString(R.string.ui_mic_muted)
    manual.finishing -> uiResources.getString(R.string.ui_finishing)
    manual.preview != null -> uiResources.getString(R.string.ui_mic_off_ready_to_send)
    listening -> uiResources.getString(R.string.ui_listening)
    else -> uiResources.getString(R.string.ui_push_to_talk_mic_off)
}

/** What a tap on the ring does now, or null when it does nothing. */
internal fun voiceAction(
    uiResources: android.content.res.Resources,
    phase: VoiceConversation.Phase, listening: Boolean, muted: Boolean, manual: ManualVoiceTurn?, live: LiveLook?
): String? = when {
    // A live model hears for itself when a turn is over.
    live != null && phase == VoiceConversation.Phase.LISTENING && !muted -> null
    manual == null -> orbActionLabel(phase, muted, listening)?.let { uiResources.getString(it) }
    phase == VoiceConversation.Phase.SPEAKING -> uiResources.getString(R.string.reply_stop_reading)
    phase == VoiceConversation.Phase.THINKING || muted || manual.held || manual.finishing -> null
    manual.active -> uiResources.getString(R.string.ui_finish_and_send)
    else -> uiResources.getString(R.string.ui_start_talking)
}

internal fun voiceActionIcon(phase: VoiceConversation.Phase, listening: Boolean, manual: ManualVoiceTurn?) = when {
    phase == VoiceConversation.Phase.SPEAKING -> OrbitIcons.Stop
    listening || manual?.active == true -> OrbitIcons.Check
    else -> OrbitIcons.Waveform
}

/** How small the voice screen gets while Back is being swiped. */
private const val BACK_SCALE = 0.92f

private fun orbActionLabel(phase: VoiceConversation.Phase, muted: Boolean, listening: Boolean): Int? = when (phase) {
    VoiceConversation.Phase.SPEAKING -> if (muted) R.string.reply_stop_reading else R.string.ui_interrupt_and_talk
    VoiceConversation.Phase.THINKING -> null
    VoiceConversation.Phase.LISTENING -> when {
        listening -> R.string.ui_done_talking
        muted -> R.string.ui_turn_mic_on_and_talk
        else -> R.string.ui_talk
    }
}

@Composable
private fun VoiceRoundButton(
    onClick: () -> Unit,
    label: String,
    background: Color,
    edge: Color = background,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(background)
            .accentEdge(background, edge, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

internal fun localizedRecordingLabel(resources: android.content.res.Resources, elapsed: Long): String {
    val seconds = (elapsed.coerceAtLeast(0L) / 1_000L).toInt()
    val minutes = seconds / 60
    val remaining = seconds % 60
    val sec = resources.getQuantityString(R.plurals.locale_recording_seconds, remaining, remaining)
    if (minutes == 0) return resources.getString(R.string.locale_recording, sec)
    val min = resources.getQuantityString(R.plurals.locale_recording_minutes, minutes, minutes)
    return if (remaining == 0) resources.getString(R.string.locale_recording, min)
    else resources.getString(R.string.locale_recording_897d7ce, min, sec)
}
