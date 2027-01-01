package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaDraft
import com.hydrogen.ai.model.PersonaEditor
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.SharedPersona
import com.hydrogen.ai.ui.components.OrbitProblem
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
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    var error by remember(editing) { mutableStateOf<String?>(null) }
    val sentence = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

    OrbitDialog(
        title = uiResources.getString(if (editing == null) R.string.ui_create_an_assistant else R.string.ui_edit_assistant),
        onDismiss = { if (!saving) onDismiss() },
        confirm = OrbitDialogAction(uiResources.getString(if (saving) R.string.ui_saving else if (editing == null) R.string.ui_create else R.string.reply_code_save), enabled = !saving && name.isNotBlank() && instructions.isNotBlank()) {
            PersonaEditor.build(PersonaDraft(name, tagline, greeting, instructions, starters))
                .onSuccess { shared -> error = onSave(shared) }
                .onFailure { error = it.message ?: "Check the fields and try again." }
        },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel), enabled = !saving) { onDismiss() }
    ) {
        Text(
            uiResources.getString(R.string.ui_give_it_a_name_and_tell_it_how_to),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OrbitTextField(
            enabled = !saving,
            value = name,
            onValueChange = { name = it.take(PersonaShareCodec.MAX_NAME); error = null },
            label = uiResources.getString(R.string.ui_name),
            placeholder = uiResources.getString(R.string.ui_chef),
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth()
        )
        OrbitTextField(
            enabled = !saving,
            value = instructions,
            onValueChange = { instructions = it.take(PersonaShareCodec.MAX_INSTRUCTIONS); error = null },
            label = uiResources.getString(R.string.ui_instructions),
            placeholder = uiResources.getString(R.string.ui_you_are_a_friendly_chef_suggest_simple_recipes_with),
            minLines = 3,
            maxLines = 8,
            keyboardOptions = sentence,
            supportingText = "${instructions.length} / ${PersonaShareCodec.MAX_INSTRUCTIONS}",
            modifier = Modifier.fillMaxWidth(),
            singleLine = false
        )
        OrbitTextField(
            enabled = !saving,
            value = tagline,
            onValueChange = { tagline = it.take(PersonaShareCodec.MAX_TAGLINE); error = null },
            label = uiResources.getString(R.string.ui_short_description_optional),
            placeholder = uiResources.getString(R.string.ui_recipes_from_your_fridge),
            singleLine = true,
            keyboardOptions = sentence,
            modifier = Modifier.fillMaxWidth()
        )
        OrbitTextField(
            enabled = !saving,
            value = greeting,
            onValueChange = { greeting = it.take(PersonaShareCodec.MAX_GREETING); error = null },
            label = uiResources.getString(R.string.ui_greeting_optional),
            placeholder = uiResources.getString(R.string.ui_what_s_in_your_fridge),
            singleLine = true,
            keyboardOptions = sentence,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            uiResources.getString(R.string.ui_conversation_starters_optional),
            style = MaterialTheme.typography.labelMedium
        )
        starters.forEachIndexed { index, value ->
            OrbitTextField(
                enabled = !saving,
                label = null,
                value = value,
                onValueChange = { text ->
                    starters = starters.toMutableList().also {
                        it[index] = text.take(PersonaShareCodec.MAX_STARTER_PROMPT)
                    }
                    error = null
                },
                placeholder = if (index == 0) uiResources.getString(R.string.ui_suggest_a_dinner_with) else uiResources.getString(R.string.ui_starter, index + 1),
                singleLine = true,
                keyboardOptions = sentence,
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = uiResources.getString(R.string.ui_starter, index + 1)
                }
            )
        }
        (error ?: saveError)?.let {
            OrbitProblem(copy.message(it))
        }
        if (onImportInstead != null) {
            TextButton(onClick = onImportInstead, enabled = !saving) { Text(uiResources.getString(R.string.ui_have_a_code_import_an_assistant)) }
        }
    }
}
