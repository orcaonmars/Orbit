package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.CompareModelsPolicy
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * "Ask another model": pick one of the models the server listed (loaded on open when needed) or type a model
 * name, and the latest question is answered again by it, next to the first answer.
 */
@Composable
fun CompareModelsDialog(
    modelList: ModelListUiState,
    answered: Set<String>,
    onLoadModels: () -> Unit,
    onDismiss: () -> Unit,
    onAsk: (String) -> Unit
) {
    LaunchedEffect(Unit) {
        if (modelList.modelIds.isEmpty() && !modelList.isLoading) onLoadModels()
    }
    val choices = CompareModelsPolicy.choices(modelList.modelIds, answered)
    var selected by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    // Only a selection that is still visible as a row counts; a stale one leaves "Ask" disabled.
    val pick = CompareModelsPolicy.resolvePick(selected, typed, choices, answered)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(com.hydrogen.ai.ui.OrbitIcons.Compare, contentDescription = null) },
        title = { Text("Ask another model") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Compare up to ${CompareModelsPolicy.MAX_ANSWERS} answers, one model at a time. " +
                        "Your chat continues from the first answer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Your service receives the question again and may receive earlier messages and attachments. " +
                        "Extra requests may cost money.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                when {
                    modelList.isLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Loading models…", style = MaterialTheme.typography.bodyMedium)
                    }
                    choices.isEmpty() -> Text(
                        if (modelList.modelIds.isEmpty()) {
                            (modelList.message?.let { "$it " } ?: "") + "Type a model name below."
                        } else {
                            "Every listed model has answered. Type another model name below."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> choices.forEach { id ->
                        val isSelected = typed.isBlank() && selected == id
                        // One radio-button node per row (the row handles the tap), not a row plus a nested button.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(OrbitTheme.shapes.m)
                                .selectable(
                                    selected = isSelected,
                                    onClick = { selected = id; typed = "" },
                                    role = Role.RadioButton
                                )
                                .padding(end = OrbitTheme.space.s)
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Column {
                                Text(ModelDisplayName.of(id), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (ModelDisplayName.of(id) != id) {
                                    Text(id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(200) },
                    label = { Text("Or type a model name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = pick != null,
                onClick = { pick?.let(onAsk) }
            ) { Text("Ask") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
