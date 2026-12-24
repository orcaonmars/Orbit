package com.hydrogen.ai.ui.voice

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Choose before permission or capture. A new session never silently inherits an open microphone. */
@Composable
internal fun VoiceModeDialog(note: String, onSelect: (manual: Boolean) -> Unit, onDismiss: () -> Unit, onLive: (() -> Unit)? = null) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = OrbitTheme.shapes.xl,
        title = { Text(uiResources.getString(R.string.ui_voice_chat), Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
            ) {
                VoiceChoice(uiResources.getString(R.string.ui_push_to_talk_03fc694), uiResources.getString(R.string.ui_hold_and_release_to_send_or_tap_the_center)) { onSelect(true) }
                VoiceChoice(uiResources.getString(R.string.ui_hands_free_1209697), uiResources.getString(R.string.ui_listen_now_and_after_each_reply_pausing_sends_your)) { onSelect(false) }
                Text(note, Modifier.fillMaxWidth(), color = colors.muted, style = OrbitTheme.type.bodySmall)
                if (onLive != null) VoiceChoice(uiResources.getString(R.string.live_title), uiResources.getString(R.string.live_hint), onLive)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

@Composable
internal fun VoiceChoice(title: String, detail: String, select: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(OrbitTheme.shapes.l).background(OrbitTheme.colors.surface2)
            .clickable(role = Role.Button, onClick = select).padding(OrbitTheme.space.m)
    ) {
        Text(title, Modifier.fillMaxWidth(), color = OrbitTheme.colors.accent, style = OrbitTheme.type.titleMedium)
        Text(detail, Modifier.fillMaxWidth(), color = OrbitTheme.colors.text, style = OrbitTheme.type.bodyMedium)
    }
}

/** The adjacent tap button provides the same turn without holding, including with TalkBack and keys. */
@Composable
internal fun HoldToTalk(held: Boolean, onHold: () -> ((Boolean) -> Unit)?) {
    val uiResources = LocalResources.current
    val start by rememberUpdatedState(onHold)
    val colors = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().heightIn(min = OrbitTheme.space.touch)
            .clip(OrbitTheme.shapes.l).background(if (held) colors.accentFill else colors.surface2)
            .semantics(mergeDescendants = true) { hideFromAccessibility() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val end = start() ?: return@awaitEachGesture
                    var release = false
                    try {
                        val up = waitForUpOrCancellation()
                        if (up != null && up.id == down.id) {
                            up.consume()
                            release = up.uptimeMillis - down.uptimeMillis >= android.view.ViewConfiguration.getTapTimeout()
                        }
                    } finally {
                        // Scroll, pointer cancellation, a short accidental tap or removal of the panel discards it.
                        end(release)
                    }
                }
            }.padding(OrbitTheme.space.s),
        verticalArrangement = Arrangement.Center
    ) {
        Text(if (held) uiResources.getString(R.string.ui_release_to_send) else uiResources.getString(R.string.ui_hold_to_talk), Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center, color = if (held) colors.onAccent else colors.accent,
            style = OrbitTheme.type.labelLarge)
    }
}
