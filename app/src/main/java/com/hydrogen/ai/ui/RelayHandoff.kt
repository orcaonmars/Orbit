package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.orbitChoice
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.components.OrbitButton
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.data.RelayOrder
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.network.RelayCarry
import com.hydrogen.ai.network.RelayReason
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Before any text goes to another service: who, why, and the exact text. Dismissing counts as No. */
@Composable
internal fun RelayHandoffDialog(prompt: RelayReviewPrompt, answer: (Boolean) -> Unit) {
    val uiResources = LocalResources.current
    // The prompt holds Orbit’s existing typed-state labels. Only match these fixed
    // values; preserve any unknown display value verbatim.
    val transferReason = when (prompt.reason) {
        RelayReason.RATE.label -> uiResources.getString(R.string.ui_request_limit_reached)
        RelayReason.QUOTA.label -> uiResources.getString(R.string.ui_daily_quota_reached)
        RelayReason.CREDITS.label -> uiResources.getString(R.string.ui_out_of_credits)
        RelayReason.OUTAGE.label -> uiResources.getString(R.string.ui_service_unavailable)
        RelayReason.CONTEXT.label -> uiResources.getString(R.string.ui_this_chat_needs_a_larger_context_window)
        else -> prompt.reason
    }
    val transferCarry = when (prompt.carry) {
        RelayCarry.LIGHT.label -> uiResources.getString(R.string.ui_light)
        RelayCarry.BALANCED.label -> uiResources.getString(R.string.ui_balanced)
        RelayCarry.FULL.label -> uiResources.getString(R.string.ui_full)
        else -> prompt.carry
    }
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    var showText by remember(prompt) { mutableStateOf(false) }
    Dialog(onDismissRequest = { answer(false) }, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn
    )) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column {
                Text(uiResources.getString(R.string.ui_continue_with, prompt.to), Modifier.fillMaxWidth().padding(start = space.l, end = space.l, top = space.l)
                    .semantics { heading() }, style = type.titleMedium)
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(space.l),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    item {
                        Text(uiResources.getString(R.string.ui_orbit_can_send_this_chat_as_text_to_instead, prompt.from, transferReason, prompt.to, prompt.toModel), style = type.bodyMedium)
                    }
                    prompt.spendReview?.let { review ->
                        item { Text(uiResources.getString(R.string.photo_job_title_cap), style = type.titleSmall) }
                        item { Text(uiResources.sendReviewText(review), style = type.bodyMedium) }
                    }
                    item {
                        val parts = buildList {
                            add(uiResources.getString(R.string.ui_handoff, transferCarry))
                            add(if (prompt.previousTurns == 1) uiResources.getString(R.string.ui_1_earlier_turn) else uiResources.getString(R.string.ui_1_d_earlier_turns, prompt.previousTurns))
                            if (prompt.summarized) add(uiResources.getString(R.string.ui_older_turns_shortened_on_this_phone))
                            if (prompt.photoCount > 0) add(uiResources.getQuantityString(
                                R.plurals.relay_handoff_photo_notes, prompt.photoCount, prompt.photoCount
                            ))
                            add(uiResources.getString(R.string.ui_about_1_d_tokens, prompt.estimatedTokens))
                        }
                        Text(parts.joinToString(uiResources.getString(R.string.ui_join_comma), postfix = uiResources.getString(R.string.ui_sentence_period)), style = type.bodySmall, color = colors.muted)
                    }
                    if (prompt.continuing) item {
                        Text(uiResources.getString(R.string.ui_the_reply_so_far_stays_continues_it, prompt.to), style = type.bodySmall, color = colors.muted)
                    }
                    item {
                        OrbitNote(uiResources.getString(R.string.ui_your_profile_memory_project_files_hidden_reasoning_and_other), uiResources.getString(R.string.ui_your_profile_memory_project_files_hidden_reasoning_and_other_details))
                    }
                    item {
                        TextButton(onClick = { showText = !showText }) {
                            Text(if (showText) uiResources.getString(R.string.ui_hide_the_text) else uiResources.getString(R.string.ui_show_the_exact_text_messages, prompt.messages.size))
                        }
                    }
                    if (showText) items(prompt.messages) { (role, text) ->
                        Surface(color = colors.surface2, shape = OrbitTheme.shapes.m) {
                            Column(Modifier.fillMaxWidth().padding(space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                Text(when (role) {
                                    MessageRole.USER -> uiResources.getString(R.string.ui_you)
                                    MessageRole.ASSISTANT -> uiResources.getString(R.string.ui_assistant)
                                    else -> uiResources.getString(R.string.ui_instructions)
                                }, style = type.labelMedium, color = colors.muted)
                                Text(text.take(4_000) + if (text.length > 4_000) "…" else "", style = type.bodySmall)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = space.l, vertical = space.m),
                    horizontalArrangement = Arrangement.spacedBy(space.s, Alignment.End)) {
                    TextButton(onClick = { answer(false) }) { Text(uiResources.getString(R.string.ui_not_now)) }
                    OrbitButton(uiResources.getString(R.string.ui_send_to, prompt.to), onClick = { answer(true) })
                }
            }
        }
    }
}

/** The person's own order of services to offer when the current one can't answer. */
@Composable
internal fun RelayOrderDialog(
    order: RelayOrder,
    connections: List<SavedConnection>,
    save: (RelayOrder) -> Unit,
    close: () -> Unit
) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val choices = remember(connections) {
        connections.filter { it.baseUrl.startsWith("https://", true) }.map { saved ->
            saved to ChatConnectionPreference(saved.route, saved.baseUrl, saved.modelId, saved.reasoningMode,
                saved.webSearchEnabled, saved.openAiProtocol)
        }.filter { !it.second.webSearchEnabled }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(uiResources.getString(R.string.studio_settings_backups), Modifier.weight(1f).semantics { heading() }, style = type.titleMedium)
                    IconButton(onClick = close, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, contentDescription = uiResources.getString(R.string.ui_close_backup_services))
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(space.l),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    item {
                        Row(Modifier.fillMaxWidth().orbitToggle(value = order.enabled, role = Role.Switch,
                            onValueChange = { save(order.copy(enabled = it)) }),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(uiResources.getString(R.string.ui_offer_another_service_when_one_is_busy), Modifier.weight(1f), style = type.bodyLarge)
                            Switch(checked = order.enabled, onCheckedChange = null)
                        }
                    }
                    item {
                        OrbitNote(uiResources.getString(R.string.ui_when_your_model_hits_a_limit_runs_out_of), uiResources.getString(R.string.ui_when_your_model_hits_a_limit_runs_out_of_details))
                    }
                    item { Text(uiResources.getString(R.string.ui_order), Modifier.semantics { heading() }, style = type.labelMedium) }
                    if (choices.isEmpty()) item {
                        Text(uiResources.getString(R.string.ui_save_at_least_one_other_https_service_in_models), style = type.bodyMedium)
                    }
                    items(choices, key = { it.first.key }) { (saved, preference) ->
                        val position = order.backups.indexOf(preference)
                        val chosen = position >= 0
                        val full = !chosen && order.backups.size >= RelayOrder.MAX_BACKUPS
                        val name = saved.label.ifBlank {
                            ProviderPresets.serviceNameFor(saved.route, saved.baseUrl) ?: saved.baseUrl
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).orbitToggle(value = chosen, enabled = !full, role = Role.Checkbox,
                                onValueChange = { on ->
                                    save(order.copy(backups = if (on) order.backups + preference else order.backups - preference))
                                }), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = chosen, onCheckedChange = null, enabled = !full)
                                Column(Modifier.padding(start = space.s)) {
                                    Text(if (chosen) "${position + 1}. $name" else name, style = type.bodyLarge)
                                    Text(saved.modelId, style = type.bodySmall, color = colors.muted)
                                }
                            }
                            if (chosen && position > 0) IconButton(onClick = {
                                val list = order.backups.toMutableList()
                                list.removeAt(position)
                                list.add(position - 1, preference)
                                save(order.copy(backups = list))
                            }, modifier = Modifier.size(space.touch)) {
                                Icon(OrbitIcons.ArrowUpward, contentDescription = uiResources.getString(R.string.ui_move_up, name))
                            }
                        }
                    }
                    item { Text(uiResources.getString(R.string.ui_how_much_of_the_chat_to_send), Modifier.padding(top = space.s).semantics { heading() }, style = type.labelMedium) }
                    item {
                        Column(Modifier.selectableGroup()) {
                            relayCarryChoices(uiResources).forEach { (value, label) ->
                                Row(Modifier.fillMaxWidth().orbitChoice(selected = order.carry == value, role = Role.RadioButton,
                                    onClick = { save(order.copy(carry = value)) }).padding(vertical = space.xs),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = order.carry == value, onClick = null)
                                    Text(label, Modifier.padding(start = space.s), style = type.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun relayCarryChoices(resources: android.content.res.Resources): List<Pair<String, String>> = listOf(
    RelayCarry.LIGHT.name to resources.getString(R.string.locale_light_the_last_4_turns_with_short_notes),
    RelayCarry.BALANCED.name to resources.getString(R.string.locale_balanced_the_last_10_turns_with_short_notes),
    RelayCarry.FULL.name to resources.getString(R.string.locale_full_every_turn),
)
