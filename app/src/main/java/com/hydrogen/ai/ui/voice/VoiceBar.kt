package com.hydrogen.ai.ui.voice

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

private val BarHeight = 64.dp
private val RingSize = 40.dp
private const val CAPTION_LINES = 3

/**
 * Voice chat in the place of the message box, so the chat stays readable while you talk. The ring shows what Pagoda is
 * doing and takes the same taps as on the full screen; [caption] is what is not in the chat yet.
 */
@Composable
internal fun VoiceBar(
    phase: VoiceConversation.Phase,
    listening: Boolean,
    level: Float,
    muted: Boolean,
    caption: String?,
    onRingTap: () -> Unit,
    onToggleMute: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    manual: ManualVoiceTurn? = null,
    onHold: () -> ((Boolean) -> Unit)? = { null },
    live: LiveLook? = null
) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    BackHandler(backEnabled, onEnd)
    Box(
        modifier.fillMaxWidth().background(colors.bg).navigationBarsPadding().imePadding()
            .semantics { paneTitle = uiResources.getString(R.string.ui_voice_chat) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth()
                .padding(start = space.m, end = space.m, top = space.xs, bottom = space.s),
            verticalArrangement = Arrangement.spacedBy(space.s)
        ) {
            if (!caption.isNullOrBlank()) {
                val tallest = with(LocalDensity.current) { type.bodyMedium.lineHeight.toDp() } * CAPTION_LINES
                Text(
                    caption,
                    // The newest words stay in view.
                    Modifier.fillMaxWidth().padding(horizontal = space.s).heightIn(max = tallest)
                        .verticalScroll(rememberScrollState(), reverseScrolling = true)
                        .semantics {
                            // Announce why the microphone stopped, not each partial word.
                            if (phase == VoiceConversation.Phase.LISTENING && !listening && !muted) liveRegion = LiveRegionMode.Polite
                        },
                    color = colors.muted,
                    style = type.bodyMedium
                )
            }
            Surface(
                color = colors.raised,
                contentColor = colors.text,
                shape = OrbitTheme.shapes.l,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = BarHeight).padding(end = space.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val action = voiceAction(uiResources, phase, listening, muted, manual, live)
                    Box(
                        Modifier.clip(CircleShape).then(
                            if (action == null) Modifier
                            else Modifier.clickable(role = Role.Button, onClick = onRingTap).semantics { contentDescription = action }
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        VoiceOrb(phase = phase, listening = listening, level = level, size = RingSize)
                        if (action != null) Icon(voiceActionIcon(phase, listening, manual), contentDescription = null,
                            tint = colors.text, modifier = Modifier.size(OrbitTheme.icon.m))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = space.xs, vertical = space.s)) {
                        Text(
                            voiceStatus(uiResources, phase, listening, muted, manual, live),
                            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            style = type.bodyMedium
                        )
                        if (live != null) Text(live.spent, Modifier.fillMaxWidth(), color = colors.muted, style = type.bodySmall)
                    }
                    IconButton(onClick = onToggleMute) {
                        Icon(
                            if (muted) OrbitIcons.MicOff else OrbitIcons.Mic,
                            contentDescription = uiResources.getString(
                                if (!muted) R.string.ui_mute_mic else if (manual != null) R.string.ui_unmute_mic else R.string.ui_turn_mic_on
                            )
                        )
                    }
                    IconButton(onClick = onEnd) {
                        Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_end_voice_chat), tint = colors.negative)
                    }
                }
            }
            // Last, so a shorter status or a new caption never moves it away from the finger that holds it.
            if (manual != null && !muted && phase == VoiceConversation.Phase.LISTENING &&
                !manual.finishing && (!manual.active || manual.held)
            ) {
                HoldToTalk(manual.held, onHold)
            }
        }
    }
}
