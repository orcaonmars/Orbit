package com.hydrogen.ai.ui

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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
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
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Before any text goes to another service: who, why, and the exact text. Dismissing counts as No. */
@Composable
internal fun RelayHandoffDialog(prompt: RelayReviewPrompt, answer: (Boolean) -> Unit) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    var showText by remember(prompt) { mutableStateOf(false) }
    Dialog(onDismissRequest = { answer(false) }, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn
    )) {
        Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(space.l),
            color = colors.surface, contentColor = colors.text, shape = OrbitTheme.shapes.xl) {
            Column {
                Text(uiResources.getString(R.string.ui_continue_with, prompt.to), Modifier.fillMaxWidth().padding(start = space.l, end = space.l, top = space.l)
                    .semantics { heading() }, style = type.titleMedium)
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(space.l),
                    verticalArrangement = Arrangement.spacedBy(space.s)) {
                    item {
                        Text("${prompt.from}: ${prompt.reason}. Orbit can send this chat as text to ${prompt.to} " +
                            "(${prompt.toModel}) instead. Nothing goes there unless you choose Send.", style = type.bodyMedium)
                    }
                    item {
                        val parts = buildList {
                            add("${prompt.carry} handoff")
                            add(if (prompt.previousTurns == 1) "1 earlier turn" else "${prompt.previousTurns} earlier turns")
                            if (prompt.summarized) add("older turns shortened on this phone")
                            if (prompt.photoCount > 0) add("${prompt.photoCount} photos as text notes, no images")
                            add("about ${prompt.estimatedTokens} tokens")
                        }
                        Text(parts.joinToString(", ", postfix = "."), style = type.bodySmall, color = colors.muted)
                    }
                    if (prompt.continuing) item {
                        Text(uiResources.getString(R.string.ui_the_reply_so_far_stays_continues_it, prompt.to), style = type.bodySmall, color = colors.muted)
                    }
                    item {
                        Text("Your profile, memory, project files, hidden reasoning and other versions are not included. " +
                            "Earlier replies can still mention private details.", style = type.bodySmall, color = colors.muted)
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
                                }, style = type.labelLarge, color = colors.muted)
                                Text(text.take(4_000) + if (text.length > 4_000) "…" else "", style = type.bodySmall)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = space.l, vertical = space.m),
                    horizontalArrangement = Arrangement.spacedBy(space.s, Alignment.End)) {
                    TextButton(onClick = { answer(false) }) { Text(uiResources.getString(R.string.ui_not_now)) }
                    Button(onClick = { answer(true) }) { Text(uiResources.getString(R.string.ui_send_to, prompt.to)) }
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
        Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(space.l),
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
                        Row(Modifier.fillMaxWidth().toggleable(value = order.enabled, role = Role.Switch,
                            onValueChange = { save(order.copy(enabled = it)) }),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(uiResources.getString(R.string.ui_offer_another_service_when_one_is_busy), Modifier.weight(1f), style = type.bodyLarge)
                            Switch(checked = order.enabled, onCheckedChange = null)
                        }
                    }
                    item {
                        Text("When your model hits a limit, runs out of credit or is down, Orbit asks before sending the " +
                            "chat as text to the next service below. Each service uses its own saved key. Temporary chats, " +
                            "project chats and web searches never switch.", style = type.bodySmall, color = colors.muted)
                    }
                    item { Text(uiResources.getString(R.string.ui_order), Modifier.semantics { heading() }, style = type.labelLarge) }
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
                            Row(Modifier.weight(1f).toggleable(value = chosen, enabled = !full, role = Role.Checkbox,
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
                    item { Text(uiResources.getString(R.string.ui_how_much_of_the_chat_to_send), Modifier.padding(top = space.s).semantics { heading() }, style = type.labelLarge) }
                    item {
                        Column(Modifier.selectableGroup()) {
                            listOf(
                                "LIGHT" to "Light: the last 4 turns, with short notes on older ones",
                                "BALANCED" to "Balanced: the last 10 turns, with short notes on older ones",
                                "FULL" to "Full: every turn"
                            ).forEach { (value, label) ->
                                Row(Modifier.fillMaxWidth().selectable(selected = order.carry == value, role = Role.RadioButton,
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
