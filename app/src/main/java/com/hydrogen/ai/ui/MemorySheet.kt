package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources

import androidx.compose.ui.semantics.contentDescription
import com.hydrogen.ai.ui.components.OrbitDialog
import androidx.compose.foundation.layout.FlowRow
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.ui.components.OrbitSearchField
import com.hydrogen.ai.ui.components.OrbitSectionHeader
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.model.MemoryItem
import com.hydrogen.ai.model.UserMemory

/**
 * "Memory you control": notes Orbit adds to every chat. Everything here stays on the phone; the notes travel
 * only inside the system message sent to the model the user is chatting with.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemorySheet(
    items: List<MemoryItem>,
    enabled: Boolean,
    onSetEnabled: (Boolean) -> Unit,
    onAdd: (String) -> Boolean,
    onUpdate: (id: String, text: String) -> Boolean,
    onRemove: (String) -> Unit,
    onSetPinned: (String, Boolean) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    var query by remember { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<MemoryItem?>(null) }
    val pinnedCount = remember(items) { items.count { it.pinned } }
    val visible = remember(items, query, editingId) { visibleMemoryItems(items, query, editingId) }
    val space = OrbitTheme.space
    val orbit = OrbitTheme.colors

    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = space.xl)
                .padding(bottom = space.xxxl),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(uiResources.getString(R.string.studio_settings_memory), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(
                "Orbit adds these notes to every chat, so you don't have to repeat yourself. They stay on this " +
                    "phone and are sent only to the model you're chatting with. Tip: type \"remember that …\" in " +
                    "any chat to add one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = OrbitTheme.shapes.m,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, orbit.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = OrbitTheme.space.row)
                        .toggleable(value = enabled, role = Role.Switch, onValueChange = onSetEnabled)
                        .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.s),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(uiResources.getString(R.string.ui_use_memory_in_chats), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            memoryStatusSummary(items.size, pinnedCount, enabled, uiResources),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // The whole row toggles; the switch itself is decorative for accessibility.
                    Switch(checked = enabled, onCheckedChange = null)
                }
            }

            val submitNew: () -> Unit = {
                if (newText.isNotBlank()) {
                    if (onAdd(newText)) {
                        newText = ""
                    } else {
                        addError = uiResources.getString(R.string.ui_that_note_could_not_be_added_check_for_duplicates)
                    }
                }
            }
            // The add action lives inside the field (and on the keyboard's Done key) so it stays
            // reachable while the keyboard covers the bottom of the sheet.
            OutlinedTextField(
                value = newText,
                onValueChange = {
                    newText = it.take(UserMemory.MAX_ITEM_CHARS)
                    addError = null
                },
                label = { Text(uiResources.getString(R.string.ui_new_note)) },
                placeholder = { Text(uiResources.getString(R.string.ui_e_g_i_prefer_metric_units)) },
                supportingText = {
                    Text(addError ?: "${newText.length} / ${UserMemory.MAX_ITEM_CHARS}")
                },
                trailingIcon = {
                    IconButton(onClick = submitNew, enabled = newText.isNotBlank()) {
                        Icon(OrbitIcons.Add, contentDescription = uiResources.getString(R.string.ui_add_note))
                    }
                },
                isError = addError != null,
                minLines = 1,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submitNew() }),
                modifier = Modifier.fillMaxWidth()
            )

            OrbitSectionHeader(
                label = memorySectionLabel(items.size, visible.size, query, uiResources)
            )
            if (items.isEmpty()) {
                Surface(
                    shape = OrbitTheme.shapes.m,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, orbit.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(OrbitTheme.space.l),
                        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
                    ) {
                        Text(
                            uiResources.getString(R.string.ui_nothing_saved_yet),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            uiResources.getString(R.string.ui_add_a_note_above_to_keep_it_on_this),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (items.size >= 2 || query.isNotEmpty()) {
                OrbitSearchField(
                    value = query,
                    onValueChange = { query = it },
                    label = stringResource(R.string.memory_search),
                    clearDescription = stringResource(R.string.memory_clear_search)
                )
            }
            if (items.isNotEmpty() && visible.isEmpty()) {
                Surface(
                    shape = OrbitTheme.shapes.m,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, orbit.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(R.string.memory_no_matches),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(OrbitTheme.space.l)
                    )
                }
            }
            visible.forEach { item ->
                Surface(
                    shape = OrbitTheme.shapes.m,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (editingId == item.id) {
                        Column(modifier = Modifier.padding(OrbitTheme.space.m), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                            OutlinedTextField(
                                value = editText,
                                onValueChange = {
                                    editText = it.take(UserMemory.MAX_ITEM_CHARS)
                                    editError = null
                                },
                                label = { Text(uiResources.getString(R.string.ui_edit_note)) },
                                supportingText = { Text(editError ?: "${editText.length} / ${UserMemory.MAX_ITEM_CHARS}") },
                                isError = editError != null,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            FlowRow(modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(space.s, Alignment.End)) {
                                TextButton(onClick = { editingId = null; editError = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
                                TextButton(
                                    enabled = editText.isNotBlank(),
                                    onClick = {
                                        val unchanged = UserMemory.clean(editText) == item.text
                                        if (unchanged || onUpdate(item.id, editText)) {
                                            editingId = null
                                            editError = null
                                        } else {
                                            editError = uiResources.getString(R.string.ui_another_note_already_says_that)
                                        }
                                    }
                                ) { Text(uiResources.getString(R.string.reply_code_save)) }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().padding(space.m)) {
                            Text(item.text, modifier = Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyMedium)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(space.xs, Alignment.End)
                            ) {
                                val label = stringResource(if (item.pinned) R.string.memory_unpin else R.string.memory_pin)
                                TextButton(
                                    onClick = { onSetPinned(item.id, !item.pinned) },
                                    modifier = Modifier.heightIn(min = OrbitTheme.space.touch)
                                        .semantics { contentDescription = "$label: ${item.text.take(40)}" }
                                ) { Text(label) }
                                IconButton(onClick = {
                                    editingId = item.id
                                    editText = item.text
                                    editError = null
                                }) {
                                    Icon(OrbitIcons.Edit, contentDescription = uiResources.getString(R.string.ui_edit_note_b8f531, item.text.take(40)))
                                }
                                IconButton(onClick = { pendingDelete = item }) {
                                    Icon(OrbitIcons.Delete, contentDescription = uiResources.getString(R.string.ui_delete_note, item.text.take(40)))
                                }
                            }
                        }
                    }
                }
            }
            if (items.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirmClear = true }) {
                        Text(uiResources.getString(R.string.ui_forget_everything), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    OrbitDialog(
        visible = confirmClear,
        title = uiResources.getString(R.string.ui_forget_all_notes, items.size),
        message = uiResources.getString(R.string.ui_this_deletes_every_memory_note_from_this_phone_it),
        confirmLabel = uiResources.getString(R.string.ui_forget_everything),
        dismissLabel = uiResources.getString(R.string.saved_prompts_cancel),
        destructive = true,
        onConfirm = {
            confirmClear = false
            editingId = null
            pendingDelete = null
            onClearAll()
        },
        onDismiss = { confirmClear = false }
    )

    pendingDelete?.let { item ->
        OrbitDialog(
            visible = true,
            title = uiResources.getString(R.string.ui_delete_this_note),
            message = uiResources.getString(R.string.ui_remove_from_saved_memory_on_this_phone, item.text),
            confirmLabel = uiResources.getString(R.string.saved_prompts_delete),
            dismissLabel = uiResources.getString(R.string.saved_prompts_cancel),
            destructive = true,
            onConfirm = {
                if (editingId == item.id) editingId = null
                pendingDelete = null
                onRemove(item.id)
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

internal fun visibleMemoryItems(
    items: List<MemoryItem>,
    query: String,
    editingId: String?
): List<MemoryItem> {
    val matches = UserMemory.search(items, query)
    return items
        .filter { it in matches || it.id == editingId }
        .sortedByDescending { it.pinned }
}

internal fun memoryStatusSummary(itemCount: Int, pinnedCount: Int, enabled: Boolean, resources: Resources? = null): String {
    if (resources != null) {
        if (itemCount == 0) return if (enabled) resources.getString(R.string.ui_on_no_notes_saved_yet) else resources.getString(R.string.ui_off_paused_and_no_notes_saved)
        val notes = if (itemCount == 1) resources.getString(R.string.ui_1_note) else resources.getString(R.string.ui_1_d_notes, itemCount)
        val pinned = if (pinnedCount > 0) resources.getString(R.string.ui_1_d_pinned, pinnedCount) else ""
        return if (enabled) resources.getString(R.string.ui_on_added_to_every_chat, notes, pinned)
            else resources.getString(R.string.ui_off_kept_on_device_not_sent, notes, pinned)
    }
    val state = if (enabled) "On" else "Off"
    if (itemCount == 0) {
        return if (enabled) "$state: no notes saved yet." else "$state: paused and no notes saved."
    }
    val noteLabel = if (itemCount == 1) "1 note" else "$itemCount notes"
    val pinnedPart = if (pinnedCount > 0) " ($pinnedCount pinned)" else ""
    return if (enabled) {
        "$state: $noteLabel$pinnedPart added to every chat."
    } else {
        "$state: $noteLabel$pinnedPart kept on device, not sent."
    }
}

internal fun memorySectionLabel(totalCount: Int, visibleCount: Int, query: String, resources: Resources? = null): String =
    if (query.isNotBlank()) {
        resources?.getString(R.string.ui_matching_notes_1_d_of_2_d, visibleCount, totalCount) ?: "Matching notes ($visibleCount of $totalCount)"
    } else {
        resources?.getString(R.string.ui_saved_notes_1_d_of_2_d, totalCount, UserMemory.MAX_ITEMS) ?: "Saved notes ($totalCount of ${UserMemory.MAX_ITEMS})"
    }
