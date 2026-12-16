package com.hydrogen.ai.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
    val variables = remember(prompt.text) { PromptTemplate.variables(prompt.text) }
    val values = remember(prompt.id) { mutableStateMapOf<String, String>() }
    val complete = variables.all { values[it].orEmpty().isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    PromptTemplate.blanked(prompt.text),
                    modifier = Modifier.semantics { heading() },
                    style = OrbitTheme.type.titleMedium
                )
                Text(
                    "Fill in the blanks for this prompt.",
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
        },
        confirmButton = {
            TextButton(
                enabled = complete,
                onClick = { onUse(PromptTemplate.fill(prompt.text, values.mapValues { it.value.trim() })) }
            ) { Text("Use prompt") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
