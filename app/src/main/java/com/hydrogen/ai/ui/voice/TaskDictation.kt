package com.hydrogen.ai.ui.voice

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.VoiceInputPolicy
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Trailing icon for a task prompt, goal, question or guidance draft. [target] includes the
 * connection and task or question identity. Changing any of them discards the pending session.
 * This control has no access to sending, approving, or the desktop connection.
 */
@Composable
internal fun TaskDictation(
    target: Any,
    field: String,
    value: String,
    limit: Int,
    enabled: Boolean,
    onValueChange: (String) -> Unit
) {
    val uiResources = LocalResources.current
    var open by remember(target, field, value, limit, enabled) { mutableStateOf(false) }
    IconButton(
        onClick = { open = true },
        modifier = Modifier.size(OrbitTheme.space.touch),
        enabled = enabled && value.length < limit
    ) {
        Icon(OrbitIcons.Mic, contentDescription = uiResources.getString(R.string.ui_dictate_52520b, field))
    }
    if (open) {
        TaskDictationDialog(
            field, value, limit,
            dismiss = { open = false },
            add = { draft -> if (open) { open = false; onValueChange(draft) } }
        )
    }
}

private enum class DraftAction(val label: Int) {
    FINISH(R.string.ui_finish), SETTINGS(R.string.studio_settings), RETRY(R.string.reply_try_again), ADD(R.string.ui_add_to_draft)
}

@Composable
private fun TaskDictationDialog(
    field: String, value: String, limit: Int, dismiss: () -> Unit, add: (String) -> Unit
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val speech = rememberInAppSpeech()
    var error by remember { mutableStateOf<String?>(null) }
    var words by remember { mutableStateOf<String?>(null) }

    fun record() {
        if (!speech.inForeground || speech.active) return
        words = null
        error = null
        speech.start(
            InAppSpeech.Mode.DICTATION,
            onResult = { heard ->
                if (heard == null) error = Dictation.NO_SPEECH_MESSAGE else words = heard
            },
            onFailure = { error = it }
        )
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) record() else error = Dictation.MIC_PERMISSION_MESSAGE
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { dismiss() }
    LaunchedEffect(Unit) {
        when {
            !speech.inForeground -> dismiss()
            !speech.available -> error = Dictation.UNAVAILABLE_MESSAGE
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> record()
            else -> try {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            } catch (_: RuntimeException) {
                error = Dictation.MIC_PERMISSION_MESSAGE
            }
        }
    }
    val draft = words?.let { VoiceInputPolicy.mergeIntoDraft(value, it) }
    val tooLong = draft != null && draft.length > limit
    val action = when {
        speech.active -> DraftAction.FINISH
        error == Dictation.MIC_PERMISSION_MESSAGE -> DraftAction.SETTINGS
        error == Dictation.UNAVAILABLE_MESSAGE -> null
        error != null || tooLong -> DraftAction.RETRY
        draft != null -> DraftAction.ADD
        else -> null
    }
    fun close() {
        speech.release()
        dismiss()
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = ::close,
        title = { Text(uiResources.getString(R.string.ui_dictate_52520b, field), style = OrbitTheme.type.titleMedium) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                val status = when {
                    speech.finishing -> uiResources.getString(R.string.ui_finishing)
                    speech.active -> uiResources.getString(R.string.ui_listening)
                    tooLong -> uiResources.getString(R.string.ui_this_won_t_fit_try_a_shorter_message)
                    draft != null -> uiResources.getString(R.string.ui_check_your_words_nothing_has_been_sent)
                    else -> when (error) {
                        Dictation.NO_SPEECH_MESSAGE -> uiResources.getString(R.string.ui_didn_t_catch_that_try_again)
                        Dictation.MIC_PERMISSION_MESSAGE -> uiResources.getString(R.string.ui_orbit_needs_the_microphone_to_hear_you)
                        Dictation.UNAVAILABLE_MESSAGE -> uiResources.getString(R.string.ui_this_phone_has_no_speech_service_orbit_can_use)
                        else -> error ?: uiResources.getString(R.string.ui_waiting_for_microphone_permission)
                    }
                }
                Text(status, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
                if (speech.active) DictationWaveform(speech.levels)
                val text = words ?: Dictation.transcript(speech.committed, speech.partial)
                if (text != null) Text(text, Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyLarge)
                if (speech.active) Text(
                    if (speech.usesOnDevice) uiResources.getString(R.string.ui_speech_is_turned_into_text_on_this_phone)
                    else uiResources.getString(R.string.ui_your_phone_s_speech_service_turns_speech_into_text),
                    modifier = Modifier.fillMaxWidth(),
                    color = OrbitTheme.colors.muted,
                    style = OrbitTheme.type.bodySmall
                )
            }
        },
        confirmButton = {
            if (action != null) TextButton(onClick = {
                if (!speech.inForeground) close() else when (action) {
                    DraftAction.FINISH -> speech.finish()
                    DraftAction.SETTINGS -> {
                        try {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)))
                            close()
                        } catch (_: RuntimeException) {
                            error = uiResources.getString(R.string.ui_couldn_t_open_settings_allow_microphone_access_in_your)
                        }
                    }
                    DraftAction.ADD -> if (draft != null && !tooLong) add(draft)
                    DraftAction.RETRY -> record()
                }
            }, enabled = !speech.finishing) { Text(uiResources.getString(action.label)) }
        },
        dismissButton = { TextButton(onClick = ::close) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}
