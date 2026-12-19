package com.hydrogen.ai.ui.components

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/** A consistent, accessible 48dp icon target across Orbit screens. */
@Composable
fun OrbitIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false
) {
    val colors = OrbitTheme.colors
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.size(OrbitTheme.space.touch).background(
            if (enabled && selected) colors.surface2 else Color.Transparent,
            OrbitTheme.shapes.m
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp),
            tint = when {
                !enabled -> colors.muted.copy(alpha = 0.5f)
                selected -> colors.text
                else -> colors.muted
            }
        )
    }
}

/**
 * A controlled search field. The caller owns its value and filtering logic.
 * Clear is shown only for non-blank input and restores the empty query immediately.
 */
@Composable
fun OrbitSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    clearDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = OrbitTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // A placeholder, not a floating label: a label would cut a notch into the filled field. The
        // label stays the field's accessible name.
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        enabled = enabled,
        singleLine = true,
        placeholder = { Text(label, color = colors.muted) },
        shape = OrbitTheme.shapes.m,
        leadingIcon = {
            Icon(
                imageVector = OrbitIcons.Search,
                contentDescription = null,
                tint = if (enabled) colors.muted else colors.muted.copy(alpha = 0.5f)
            )
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                OrbitIconButton(
                    icon = OrbitIcons.Close,
                    contentDescription = clearDescription,
                    onClick = { onValueChange("") },
                    enabled = enabled
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            // Filled like the drawer's search. The outline stays: an input's edge must reach 3:1.
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            disabledBorderColor = colors.line.copy(alpha = 0.5f),
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            focusedTextColor = colors.text,
            unfocusedTextColor = colors.text,
            disabledTextColor = colors.muted,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
            disabledLabelColor = colors.muted.copy(alpha = 0.5f),
            cursorColor = colors.accent
        )
    )
}

/** Preserves IME composition and selection for callers that filter in-progress text. */
@Composable
fun OrbitSearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    clearDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = OrbitTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // A placeholder, not a floating label: a label would cut a notch into the filled field. The
        // label stays the field's accessible name.
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        enabled = enabled,
        singleLine = true,
        placeholder = { Text(label, color = colors.muted) },
        shape = OrbitTheme.shapes.m,
        leadingIcon = {
            Icon(
                imageVector = OrbitIcons.Search,
                contentDescription = null,
                tint = if (enabled) colors.muted else colors.muted.copy(alpha = 0.5f)
            )
        },
        trailingIcon = {
            if (value.text.isNotEmpty()) {
                OrbitIconButton(
                    icon = OrbitIcons.Close,
                    contentDescription = clearDescription,
                    onClick = { onValueChange(TextFieldValue()) },
                    enabled = enabled
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            // Filled like the drawer's search. The outline stays: an input's edge must reach 3:1.
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            disabledBorderColor = colors.line.copy(alpha = 0.5f),
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            focusedTextColor = colors.text,
            unfocusedTextColor = colors.text,
            disabledTextColor = colors.muted,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
            disabledLabelColor = colors.muted.copy(alpha = 0.5f),
            cursorColor = colors.accent
        )
    )
}

@Preview(name = "Paper search", showBackground = true)
@Composable
private fun PaperSearchPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        SearchControlsPreview()
    }
}

@Preview(name = "Night search", showBackground = true)
@Composable
private fun NightSearchPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Night) {
        SearchControlsPreview()
    }
}

@Preview(name = "Large font search", fontScale = 1.5f, showBackground = true)
@Composable
private fun LargeTextSearchPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        SearchControlsPreview()
    }
}

@Composable
private fun SearchControlsPreview() {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    Column(
        modifier = Modifier.background(colors.bg).padding(OrbitTheme.space.l),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        OrbitSearchField(
            value = "Example",
            onValueChange = {},
            label = uiResources.getString(R.string.ui_search_chats),
            clearDescription = uiResources.getString(R.string.ui_clear_search)
        )
        OrbitIconButton(
            icon = OrbitIcons.Close,
            contentDescription = uiResources.getString(R.string.ui_close),
            onClick = {},
            selected = true
        )
    }
}
