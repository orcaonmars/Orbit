package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaDraft
import com.hydrogen.ai.model.PersonaEditor
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.SharedPersona
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Create or edit your own assistant: a name and instructions are required; description, greeting and up
 * to four conversation starters are optional. [onSave] returns null when saved, or a message to show
 * (for example a name already in use). When [onImportInstead] is set, a link opens the import dialog.
 */
@Composable
fun PersonaEditorDialog(
    editing: Persona?,
    onDismiss: () -> Unit,
    onSave: (SharedPersona) -> String?,
    onImportInstead: (() -> Unit)? = null,
    saving: Boolean = false,
    saveError: String? = null
) {
    val uiResources = LocalResources.current
    val initial = remember(editing) { editing?.let(PersonaEditor::fromPersona) ?: PersonaDraft() }
    var name by remember(editing) { mutableStateOf(initial.name) }
    var tagline by remember(editing) { mutableStateOf(initial.tagline.takeIf { it != PersonaEditor.DEFAULT_TAGLINE }.orEmpty()) }
    var instructions by remember(editing) { mutableStateOf(initial.instructions) }
    // An automatic greeting stays automatic, so renaming the assistant renames its greeting too.
    var greeting by remember(editing) {
        mutableStateOf(initial.greeting.takeIf { !PersonaEditor.isDefaultGreeting(initial.name, it) }.orEmpty())
    }
    var starters by remember(editing) {
        mutableStateOf(List(PersonaShareCodec.MAX_STARTERS) { initial.starterPrompts.getOrElse(it) { "" } })
    }
    var error by remember(editing) { mutableStateOf<String?>(null) }
    val sentence = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(OrbitIcons.Person, contentDescription = null) },
        title = { Text(if (editing == null) uiResources.getString(R.string.ui_create_an_assistant) else uiResources.getString(R.string.ui_edit_assistant)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())
            ) {
                Text(
                    uiResources.getString(R.string.ui_give_it_a_name_and_tell_it_how_to),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    enabled = !saving,
                    value = name,
                    onValueChange = { name = it.take(PersonaShareCodec.MAX_NAME); error = null },
                    label = { Text(uiResources.getString(R.string.ui_name)) },
                    placeholder = { Text(uiResources.getString(R.string.ui_chef)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    enabled = !saving,
                    value = instructions,
                    onValueChange = { instructions = it.take(PersonaShareCodec.MAX_INSTRUCTIONS); error = null },
                    label = { Text(uiResources.getString(R.string.ui_instructions)) },
                    placeholder = { Text(uiResources.getString(R.string.ui_you_are_a_friendly_chef_suggest_simple_recipes_with)) },
                    minLines = 3,
                    maxLines = 8,
                    keyboardOptions = sentence,
                    supportingText = {
                        Text("${instructions.length} / ${PersonaShareCodec.MAX_INSTRUCTIONS}")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    enabled = !saving,
                    value = tagline,
                    onValueChange = { tagline = it.take(PersonaShareCodec.MAX_TAGLINE); error = null },
                    label = { Text(uiResources.getString(R.string.ui_short_description_optional)) },
                    placeholder = { Text(uiResources.getString(R.string.ui_recipes_from_your_fridge)) },
                    singleLine = true,
                    keyboardOptions = sentence,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    enabled = !saving,
                    value = greeting,
                    onValueChange = { greeting = it.take(PersonaShareCodec.MAX_GREETING); error = null },
                    label = { Text(uiResources.getString(R.string.ui_greeting_optional)) },
                    placeholder = { Text(uiResources.getString(R.string.ui_what_s_in_your_fridge)) },
                    singleLine = true,
                    keyboardOptions = sentence,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    uiResources.getString(R.string.ui_conversation_starters_optional),
                    style = MaterialTheme.typography.labelLarge
                )
                starters.forEachIndexed { index, value ->
                    OutlinedTextField(
                        enabled = !saving,
                        value = value,
                        onValueChange = { text ->
                            starters = starters.toMutableList().also {
                                it[index] = text.take(PersonaShareCodec.MAX_STARTER_PROMPT)
                            }
                            error = null
                        },
                        placeholder = { Text(if (index == 0) uiResources.getString(R.string.ui_suggest_a_dinner_with) else uiResources.getString(R.string.ui_starter, index + 1)) },
                        singleLine = true,
                        keyboardOptions = sentence,
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = uiResources.getString(R.string.ui_starter, index + 1)
                        }
                    )
                }
                (error ?: saveError)?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = OrbitTheme.colors.negative, style = OrbitTheme.type.bodyMedium)
                }
                if (onImportInstead != null) {
                    TextButton(onClick = onImportInstead, enabled = !saving) { Text(uiResources.getString(R.string.ui_have_a_code_import_an_assistant)) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && name.isNotBlank() && instructions.isNotBlank(),
                onClick = {
                    PersonaEditor.build(PersonaDraft(name, tagline, greeting, instructions, starters))
                        .onSuccess { shared -> error = onSave(shared) }
                        .onFailure { error = it.message ?: "Check the fields and try again." }
                }
            ) { Text(if (saving) uiResources.getString(R.string.ui_saving) else if (editing == null) uiResources.getString(R.string.ui_create) else uiResources.getString(R.string.reply_code_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}
