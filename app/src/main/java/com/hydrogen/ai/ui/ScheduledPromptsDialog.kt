package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitSwitch
import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.OrbitFilterChip
import com.hydrogen.ai.ui.components.orbitToggle
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.schedule.RunNote
import com.hydrogen.ai.schedule.ScheduledPrompt
import com.hydrogen.ai.schedule.ScheduledPrompts
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.launch

/** Settings, Scheduled prompts. [chosen] is the service and model picked in the app now; a new prompt uses it. */
@Composable
internal fun ScheduledPromptsDialog(schedule: ScheduledPrompts, chosen: ChatConnectionPreference?, onDismiss: () -> Unit) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by schedule.state.collectAsStateWithLifecycle()
    // Empty means a new one, and null means the list.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<ScheduledPrompt?>(null) }
    var failed by remember { mutableStateOf(false) }
    // The prompt also runs without this. Then the answer just waits in the chats.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(schedule) { schedule.load() }
    Dialog(onDismissRequest = { if (editing != null) editing = null else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l).imePadding(),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.schedule), Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
                    OrbitIconButton(OrbitIcons.Close, stringResource(R.string.ui_close), onDismiss)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
                    if (failed) Text(stringResource(R.string.schedule_not_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = colors.negative)
                    val open = editing
                    if (!state.loaded) return@Column
                    if (open == null) {
                        OrbitNote(stringResource(R.string.schedule_note), stringResource(R.string.schedule_note_details))
                        if (state.unreadable) Text(stringResource(R.string.schedule_unreadable), style = OrbitTheme.type.bodyMedium, color = colors.negative)
                        state.prompts.forEach { prompt ->
                            PromptCard(prompt, onSwitch = { on -> scope.launch { failed = !schedule.setOn(prompt.id, on) } },
                                onEdit = { failed = false; editing = prompt.id }, onRemove = { removing = prompt })
                        }
                        OrbitButton(stringResource(R.string.schedule_add), { failed = false; editing = "" }, Modifier.fillMaxWidth(),
                            enabled = state.prompts.size < ScheduledPrompts.MAX_PROMPTS)
                    } else {
                        val old = state.prompts.firstOrNull { it.id == open }
                        PromptEditor(schedule, old, chosen, onCancel = { failed = false; editing = null }) { name, text, minute, days, use ->
                            scope.launch {
                                failed = !schedule.save(old?.id, name, text, minute, days, use)
                                if (failed) return@launch
                                editing = null
                                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                    PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }
                }
            }
        }
    }
    removing?.let { prompt ->
        OrbitDialog(
            visible = true,
            title = stringResource(R.string.schedule_remove_title, prompt.name),
            message = stringResource(R.string.schedule_remove_note),
            confirmLabel = stringResource(R.string.schedule_remove),
            dismissLabel = stringResource(R.string.saved_prompts_cancel),
            destructive = true,
            onConfirm = { removing = null; scope.launch { failed = !schedule.remove(prompt.id) } },
            onDismiss = { removing = null }
        )
    }
}

@Composable
private fun PromptCard(prompt: ScheduledPrompt, onSwitch: (Boolean) -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val colors = OrbitTheme.colors
    val context = LocalContext.current
    fun moment(at: Long) = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or
        DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_TIME)
    Surface(color = colors.surface2, contentColor = colors.text, shape = OrbitTheme.shapes.m) {
        Column(Modifier.fillMaxWidth().padding(space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Row(Modifier.fillMaxWidth().orbitToggle(prompt.on, role = Role.Switch, onValueChange = onSwitch), verticalAlignment = Alignment.CenterVertically) {
                Text(prompt.name, Modifier.weight(1f).padding(end = space.s), style = type.titleSmall)
                OrbitSwitch(prompt.on)
            }
            Text(prompt.tryAt?.let { stringResource(R.string.schedule_next, moment(it)) } ?: stringResource(R.string.schedule_off), style = type.bodyMedium)
            Text(ModelDisplayName.of(prompt.connection.modelId), style = type.bodySmall, color = colors.muted)
            val last = prompt.last
            val at = prompt.lastAt
            if (last != null && at != null) Text(stringResource(when (last) {
                RunNote.ANSWERED -> R.string.schedule_last_answered
                RunNote.FAILED -> R.string.schedule_last_failed
                RunNote.MISSED -> R.string.schedule_last_missed
                RunNote.NO_KEY -> R.string.schedule_last_no_key
                RunNote.NO_CONNECTION -> R.string.schedule_last_no_connection
            }, moment(at)), style = type.bodySmall, color = if (last == RunNote.ANSWERED) colors.muted else colors.negative)
            Row(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                OrbitButton(stringResource(R.string.schedule_edit), onEdit, style = OrbitButtonStyle.Secondary)
                OrbitButton(stringResource(R.string.schedule_remove), onRemove, style = OrbitButtonStyle.Ghost)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PromptEditor(schedule: ScheduledPrompts, old: ScheduledPrompt?, chosen: ChatConnectionPreference?, onCancel: () -> Unit,
    onSave: (String, String, Int, Set<Int>, ChatConnectionPreference) -> Unit) {
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val colors = OrbitTheme.colors
    val locale: Locale = LocalResources.current.configuration.locales[0]
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(old?.text.orEmpty()) }
    var days by rememberSaveable { mutableStateOf((old?.days ?: (1..5).toSet()).sorted().joinToString("")) }
    val time = rememberTimePickerState((old?.minute ?: (8 * 60)) / 60, (old?.minute ?: 0) % 60, DateFormat.is24HourFormat(LocalContext.current))
    // A saved prompt keeps its service and model until the owner moves it to the one picked in the app now.
    var moved by rememberSaveable { mutableStateOf(false) }
    val use = if (old == null || moved) chosen else old.connection
    val problem = remember(use) { use?.let(schedule::problem) }
    OrbitTextField(text, { text = it.take(ScheduledPrompts.MAX_TEXT) }, stringResource(R.string.schedule_text), Modifier.fillMaxWidth(),
        supportingText = stringResource(R.string.schedule_text_note), singleLine = false)
    OrbitTextField(name, { name = it.take(ScheduledPrompts.MAX_NAME) }, stringResource(R.string.schedule_name), Modifier.fillMaxWidth(),
        supportingText = stringResource(R.string.schedule_name_note))
    Text(stringResource(R.string.schedule_time), Modifier.semantics { heading() }, style = type.labelMedium)
    TimeInput(time)
    Text(stringResource(R.string.schedule_days), Modifier.semantics { heading() }, style = type.labelMedium)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(space.xs)) {
        val first = WeekFields.of(locale).firstDayOfWeek
        List(7) { first.plus(it.toLong()) }.forEach { day ->
            val digit = day.value.digitToChar()
            OrbitFilterChip(selected = digit in days, onClick = { days = if (digit in days) days.filter { it != digit } else days + digit },
                label = { Text(DayOfWeek.from(day).getDisplayName(TextStyle.SHORT, locale)) })
        }
    }
    Text(use?.let { stringResource(R.string.schedule_model, ModelDisplayName.of(it.modelId)) } ?: stringResource(R.string.schedule_no_model),
        style = type.bodyMedium, color = if (use == null) colors.negative else colors.text)
    if (old != null && !moved && chosen != null && chosen != old.connection)
        OrbitButton(stringResource(R.string.schedule_move, ModelDisplayName.of(chosen.modelId)), { moved = true }, style = OrbitButtonStyle.Secondary)
    if (problem != null) Text(stringResource(R.string.schedule_needs_key), style = type.bodyMedium, color = colors.negative)
    Text(stringResource(R.string.schedule_cost), style = type.bodySmall, color = colors.muted)
    OrbitButton(stringResource(R.string.schedule_save), { onSave(name, text, time.hour * 60 + time.minute, days.map { it.digitToInt() }.toSet(), use!!) },
        Modifier.fillMaxWidth(), enabled = use != null && problem == null && text.isNotBlank() && days.isNotEmpty())
    OrbitButton(stringResource(R.string.saved_prompts_cancel), onCancel, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost)
}
