package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.heading
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val copy = remember(context, uiResources.configuration) { ProviderCopy(context, uiResources) }
    val catalogMessage = modelList.localizedMessage(uiResources, copy)
    LaunchedEffect(Unit) {
        if (modelList.modelIds.isEmpty() && !modelList.isLoading && modelList.message == null) onLoadModels()
    }
    val choices = CompareModelsPolicy.choices(modelList.modelIds, answered)
    var selected by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    // Only a selection that is still visible as a row counts; a stale one leaves "Ask" disabled.
    val pick = CompareModelsPolicy.resolvePick(selected, typed, choices, answered)

    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                // Keep the heading in the scrolling body so a large font never crowds out the picker.
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                    Icon(OrbitIcons.Compare, contentDescription = null, tint = OrbitTheme.colors.accent)
                    Text(uiResources.getString(R.string.reply_compare), Modifier.weight(1f).semantics { heading() },
                        style = OrbitTheme.type.titleMedium, color = OrbitTheme.colors.text)
                }
                Text(
                    "Orbit sends the same question to the model you pick and shows its answer below the first, " +
                        "so you can compare. Later messages build on the first answer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                when {
                    modelList.isLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(uiResources.getString(R.string.ui_loading_models), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            style = OrbitTheme.type.bodyMedium)
                    }
                    modelList.failed -> {
                        Text(catalogMessage.orEmpty(), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            color = OrbitTheme.colors.negative, style = OrbitTheme.type.bodyMedium)
                        TextButton(onClick = onLoadModels) { Text(uiResources.getString(R.string.reply_try_again)) }
                    }
                    choices.isEmpty() && (modelList.message != null || modelList.modelIds.isNotEmpty()) -> Text(
                        if (modelList.modelIds.isEmpty()) catalogMessage.orEmpty()
                        else uiResources.getString(R.string.ui_every_listed_model_has_answered_type_another_model_name),
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted
                    )
                    else -> choices.forEach { id ->
                        val isSelected = typed.isBlank() && selected == id
                        // One radio-button node per row (the row handles the tap), not a row plus a nested button.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            // A bare radio button has no padding of its own, so the name would touch the circle.
                            horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.m),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(OrbitTheme.shapes.m)
                                .selectable(
                                    selected = isSelected,
                                    onClick = { selected = id; typed = "" },
                                    role = Role.RadioButton
                                )
                                .heightIn(min = OrbitTheme.space.touch)
                                .padding(end = OrbitTheme.space.s)
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Column(Modifier.weight(1f).padding(vertical = OrbitTheme.space.s)) {
                                Text(ModelDisplayName.of(id), style = MaterialTheme.typography.bodyLarge)
                                if (ModelDisplayName.of(id) != id) {
                                    Text(id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                OrbitTextField(
                    value = typed,
                    onValueChange = { typed = it.take(200) },
                    label = uiResources.getString(R.string.ui_model_name)
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = pick != null,
                onClick = { pick?.let(onAsk) }
            ) { Text(uiResources.getString(R.string.ui_ask)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}
