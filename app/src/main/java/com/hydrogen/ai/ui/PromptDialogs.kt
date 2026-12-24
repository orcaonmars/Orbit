package com.hydrogen.ai.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.PromptLibrary
import com.hydrogen.ai.model.PromptPackCodec
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.SavedPrompt
import com.hydrogen.ai.model.SharedPersona
import com.hydrogen.ai.ui.components.OrbitSearchField
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Opens the share sheet with a one-line persona code anyone can paste into Hydrogen's Import. */
internal fun sharePersona(context: Context, persona: Persona) {
    val resources = context.resources
    val text = personaShareText(resources, persona) ?: return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.share_persona_subject, persona.name))
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, resources.getString(R.string.ui_share, persona.name))) }
}

/** Opens the share sheet with a one-line prompt-pack code (up to 20 saved prompts) anyone can import into Orbit. */
internal fun sharePromptPack(context: Context, prompts: List<SavedPrompt>) {
    val shared = PromptPackCodec.fromSaved(prompts).take(PromptPackCodec.MAX_PROMPTS)
    if (shared.isEmpty()) return
    val resources = context.resources
    val text = promptPackShareText(resources, shared)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.share_prompts_subject))
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, resources.getString(R.string.share_prompts_title))) }
}

/** Paste a prompt-pack code (or a whole message containing one); shows why a code cannot be read. */
@Composable
internal fun ImportPromptPackDialog(onDismiss: () -> Unit, onImport: (List<PromptPackCodec.SharedPrompt>) -> Unit) {
    val uiResources = LocalResources.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    val preview = remember(text) { PromptPackCodec.decode(text).getOrNull() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiResources.getString(R.string.ui_import_a_prompt_pack)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    uiResources.getString(R.string.locale_paste_an_orbit_prompt_pack_someone_shared_with),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(OrbitTheme.space.m))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("orbit-prompts:v1:…") },
                    isError = error != null,
                    supportingText = (error?.let { copy.message(it) } ?: preview?.let {
                        uiResources.getQuantityString(R.plurals.locale_prompt_pack_preview, it.size, it.size, it.joinToString { p -> p.title })
                    })
                        ?.let { { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = uiResources.getString(R.string.ui_prompt_pack_code)
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    PromptPackCodec.decode(text)
                        .onSuccess(onImport)
                        .onFailure { error = it.message ?: "This code can't be read." }
                }
            ) { Text(uiResources.getString(R.string.ui_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

/** Paste a persona code (or a whole message containing one); shows why a code cannot be read. */
@Composable
internal fun ImportPersonaDialog(
    onDismiss: () -> Unit,
    saving: Boolean,
    saveError: String?,
    onImport: (SharedPersona) -> Unit
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(OrbitIcons.Person, contentDescription = null) },
        title = { Text(uiResources.getString(R.string.ui_import_a_persona)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    uiResources.getString(R.string.locale_paste_an_orbit_persona_code_someone_shared_with),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(OrbitTheme.space.m))
                OutlinedTextField(
                    value = text,
                    enabled = !saving,
                    onValueChange = { text = it; error = null },
                    placeholder = { Text("orbit-persona:v1:…") },
                    isError = error != null || saveError != null,
                    supportingText = (error ?: saveError)?.let { message ->
                        { Text(copy.message(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = uiResources.getString(R.string.ui_persona_code)
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && text.isNotBlank(),
                onClick = {
                    PersonaShareCodec.decode(text)
                        .onSuccess(onImport)
                        .onFailure { error = it.message ?: "This code can't be read." }
                }
            ) { Text(if (saving) uiResources.getString(R.string.ui_saving) else uiResources.getString(R.string.ui_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PromptLibraryDialog(
    prompts: List<SavedPrompt>,
    canSaveDraft: Boolean,
    onInsert: (SavedPrompt) -> Unit,
    onSaveDraft: () -> Unit,
    onDelete: (SavedPrompt) -> Unit,
    onDismiss: () -> Unit,
    onAddExamples: () -> Unit = {},
    onShare: () -> Unit = {},
    onImport: () -> Unit = {},
    ready: Boolean = true,
    busy: Boolean = false,
    error: String? = null,
    onReload: () -> Unit = {}
) {
    val uiResources = LocalResources.current
    var search by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SavedPrompt?>(null) }
    val filtered = remember(prompts, search) { PromptLibrary.search(prompts, search) }
    val editable = ready && !busy
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiResources.getString(R.string.ui_saved_prompts)) },
        text = {
            val listState = rememberLazyListState()
            LaunchedEffect(filtered.firstOrNull()?.id, search) { listState.scrollToItem(0) }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                        if (ready && error == null) Text(
                            text = uiResources.getString(R.string.ui_tap_a_prompt_to_insert_it_use_topic_for),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (busy) Text(stringResource(if (ready) R.string.saved_prompts_saving else R.string.saved_prompts_loading),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall)
                        error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        if ((!ready || error != null) && !busy) TextButton(onClick = onReload) { Text(stringResource(R.string.saved_prompts_retry)) }
                        if (prompts.isNotEmpty() || search.isNotBlank()) {
                            OrbitSearchField(search, { search = it }, stringResource(R.string.saved_prompts_search),
                                stringResource(R.string.saved_prompts_clear_search))
                        }
                        if (ready && !busy && error == null && filtered.isEmpty()) {
                            Text(if (prompts.isEmpty()) uiResources.getString(R.string.ui_no_saved_prompts_yet_save_a_message_or_add) else stringResource(R.string.saved_prompts_no_results),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        val missingExamples = PromptTemplate.EXAMPLES.any { ex -> prompts.none { it.text.trim() == ex.trim() } }
                        if (ready && missingExamples) {
                            TextButton(onClick = onAddExamples, enabled = editable) { Text(uiResources.getString(R.string.ui_add_fill_in_the_blank_templates)) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                            TextButton(onClick = onShare, enabled = ready && prompts.isNotEmpty()) {
                                Text(if (prompts.size > PromptPackCodec.MAX_PROMPTS) uiResources.getString(R.string.ui_share_first, PromptPackCodec.MAX_PROMPTS) else uiResources.getString(R.string.ui_share_all))
                            }
                            TextButton(onClick = onImport, enabled = editable) { Text(uiResources.getString(R.string.ui_import_pack)) }
                        }
                    }
                }
                items(filtered, key = { it.id }, contentType = { "prompt" }) { prompt ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { onInsert(prompt) },
                            enabled = ready,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)) {
                                Text(prompt.title, style = OrbitTheme.type.titleSmall)
                                Text(PromptLibrary.preview(prompt),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { deleteTarget = prompt }, enabled = editable) {
                            Icon(
                                imageVector = OrbitIcons.Delete,
                                contentDescription = uiResources.getString(R.string.ui_delete_prompt, prompt.title)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSaveDraft, enabled = editable && canSaveDraft) {
                Text(uiResources.getString(R.string.ui_save_current_message))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.ui_close)) }
        }
    )
    deleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.saved_prompts_delete_title)) },
            text = { Text(target.title) },
            confirmButton = { TextButton(onClick = { deleteTarget = null; onDelete(target) }, enabled = editable) {
                Text(stringResource(R.string.saved_prompts_delete))
            } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.saved_prompts_cancel)) } })
    }
}
