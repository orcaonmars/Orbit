package com.hydrogen.ai.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.VoiceInputPolicy
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.lightTick

/**
 * Hold to record, let go to put the words after what is already in the field. Nothing here can send.
 *
 * It keeps listening through pauses for as long as it is held. A slip of the finger or a lost recording keeps the
 * words that were heard, because they can still be edited. [speech] belongs to the caller, who waits for it before
 * offering to send. The mic in the field does the same without holding, also with TalkBack.
 */
@Composable
internal fun HoldToDictate(speech: InAppSpeech, target: Any, value: String, enabled: Boolean, onValueChange: (String) -> Unit) {
    if (!speech.available) return
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val focus = remember(context) { SpeechFocus(context) }
    val draft by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val open by rememberUpdatedState(enabled)
    var notice by remember(target) { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notice = if (granted) null else Dictation.MIC_PERMISSION_MESSAGE
    }
    // Words for another target, or for a field that closed, are dropped with the recording.
    DisposableEffect(target, enabled) {
        onDispose {
            speech.release()
            focus.release()
        }
    }

    fun ended(message: String?) {
        focus.release()
        notice = message
    }

    fun start(): ((Boolean) -> Unit)? {
        if (!open || speech.active || !speech.inForeground) return null
        notice = null
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            // The question takes the finger off the button, so the next hold records.
            try {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            } catch (_: RuntimeException) {
                notice = Dictation.MIC_PERMISSION_MESSAGE
            }
            return null
        }
        if (!focus.acquire { speech.stopKeepingWords(); focus.release() }) {
            notice = "Another app is using audio. Try again when it’s finished."
            return null
        }
        speech.start(
            InAppSpeech.Mode.DICTATION,
            onResult = { heard ->
                ended(if (heard == null) Dictation.NO_SPEECH_MESSAGE else null)
                if (heard != null) change(VoiceInputPolicy.mergeIntoDraft(draft, heard))
            },
            onFailure = { ended(it) },
            onInterrupted = { ended(it) }
        )
        if (!speech.active) return null
        haptics.lightTick()
        return { released ->
            if (speech.active) {
                haptics.lightTick()
                if (released) speech.finish() else {
                    speech.stopKeepingWords()
                    focus.release()
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        HoldToTalk(speech.active && !speech.finishing, ::start, R.string.voice_release_to_add)
        if (speech.active) {
            Text(uiResources.getString(if (speech.finishing) R.string.ui_finishing else R.string.ui_listening),
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
            DictationWaveform(speech.levels)
            Dictation.transcript(speech.committed, speech.partial)?.let {
                Text(it, Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyLarge, color = OrbitTheme.colors.text)
            }
        }
        notice?.let { OrbitProblem(speechNotice(uiResources, it), warning = true) }
        Text(uiResources.getString(if (speech.usesOnDevice) R.string.ui_speech_is_turned_into_text_on_this_phone
            else R.string.ui_your_phone_s_speech_service_turns_speech_into_text), Modifier.fillMaxWidth(),
            style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
    }
}
