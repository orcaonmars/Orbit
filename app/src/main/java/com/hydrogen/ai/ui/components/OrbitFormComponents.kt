package com.hydrogen.ai.ui.components

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * A controlled, themed single-line form field for Orbit 0.3 screens.
 *
 * Functional contract:
 * - The caller owns [value] and receives every edit through [onValueChange].
 * - [label] is rendered as the accessible Material label (and screen-reader name).
 * - When [enabled] is false, editing stops but the field stays visible with muted colors.
 * - [singleLine] defaults to true for compact form rows; pass false for multi-line notes.
 * - Optional [placeholder] shows a hint when empty and unfocused.
 */
@Composable
fun OrbitTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    placeholder: String? = null,
    isError: Boolean = false,
    supportingText: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val colors = OrbitTheme.colors
    val errorColor = MaterialTheme.colorScheme.error
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        isError = isError,
        label = { Text(label) },
        placeholder = if (placeholder != null) ({ Text(placeholder) }) else null,
        supportingText = if (supportingText != null) {
            { Text(supportingText, Modifier.semantics { if (isError) liveRegion = LiveRegionMode.Polite }) }
        } else null,
        shape = OrbitTheme.shapes.m,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            disabledBorderColor = colors.line.copy(alpha = 0.5f),
            errorBorderColor = errorColor,
            focusedTextColor = colors.text,
            unfocusedTextColor = colors.text,
            errorTextColor = colors.text,
            disabledTextColor = colors.muted,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
            errorLabelColor = errorColor,
            errorSupportingTextColor = errorColor,
            cursorColor = colors.accent,
            errorCursorColor = errorColor
        )
    )
}

@Preview(name = "Paper form field", showBackground = true)
@Composable
private fun PaperFormFieldPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        FormFieldPreview()
    }
}

@Preview(name = "Night form field", showBackground = true)
@Composable
private fun NightFormFieldPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Night) {
        FormFieldPreview()
    }
}

@Preview(name = "Large font form field", fontScale = 1.5f, showBackground = true)
@Composable
private fun LargeTextFormFieldPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        FormFieldPreview()
    }
}

@Composable
private fun FormFieldPreview() {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    Column(
        modifier = Modifier.background(colors.bg).padding(OrbitTheme.space.l),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        OrbitTextField(
            value = "Example",
            onValueChange = {},
            label = uiResources.getString(R.string.ui_display_name)
        )
        OrbitTextField(
            value = "",
            onValueChange = {},
            label = uiResources.getString(R.string.ui_email_address),
            placeholder = uiResources.getString(R.string.ui_enter_your_email),
            enabled = false
        )
    }
}
