package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import com.hydrogen.ai.model.PromptTemplate
import com.hydrogen.ai.model.SavedPrompt
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Asks for each {{blank}} in a saved prompt, then hands back the filled-in text. */
@Composable
fun PromptTemplateDialog(
    prompt: SavedPrompt,
    onDismiss: () -> Unit,
    onUse: (String) -> Unit
) {
    val uiResources = LocalResources.current
    val variables = remember(prompt.text) { PromptTemplate.variables(prompt.text) }
    val values = remember(prompt.id) { mutableStateMapOf<String, String>() }
    val complete = variables.all { values[it].orEmpty().isNotBlank() }
    OrbitDialog(
        title = PromptTemplate.blanked(prompt.text),
        onDismiss = onDismiss,
        confirm = OrbitDialogAction(uiResources.getString(R.string.ui_use_prompt), enabled = complete) { onUse(PromptTemplate.fill(prompt.text, values.mapValues { it.value.trim() })) },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { onDismiss() }
    ) {
        Text(
            uiResources.getString(R.string.ui_fill_in_the_blanks_for_this_prompt),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        variables.forEach { name ->
            OrbitTextField(
                value = values[name].orEmpty(),
                onValueChange = { values[name] = it },
                label = PromptTemplate.label(name),
                singleLine = false
            )
        }
    }
}
