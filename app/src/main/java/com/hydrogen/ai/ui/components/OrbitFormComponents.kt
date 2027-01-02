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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.error
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Pagoda's text field: filled, with an outline that reaches 3:1 and turns accent while you type.
 *
 * - The caller owns [value] and receives every edit through [onValueChange].
 * - [label] stays inside the fill and names the field for screen readers. Pass null only with a content description.
 * - When [enabled] is false, editing stops but the field stays visible with muted colors.
 * - [singleLine] defaults to true; pass false with [minLines] and [maxLines] for longer text.
 * - [supportingText] is read out when it turns into an error, or on every change with [announceSupportingText].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrbitTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    placeholder: String? = null,
    isError: Boolean = false,
    supportingText: String? = null,
    announceSupportingText: Boolean = isError,
    trailingIcon: @Composable (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val colors = OrbitTheme.colors
    val errorColor = MaterialTheme.colorScheme.error
    val interactions = remember { MutableInteractionSource() }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surface2,
        unfocusedContainerColor = colors.surface2,
        errorContainerColor = colors.surface2,
        disabledContainerColor = colors.surface2.copy(alpha = 0.5f),
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.fieldLine,
        disabledBorderColor = colors.line.copy(alpha = 0.5f),
        errorBorderColor = errorColor,
        focusedTextColor = colors.text,
        unfocusedTextColor = colors.text,
        errorTextColor = colors.text,
        disabledTextColor = colors.muted,
        focusedPlaceholderColor = colors.muted,
        unfocusedPlaceholderColor = colors.muted,
        errorPlaceholderColor = colors.muted,
        disabledPlaceholderColor = colors.muted,
        focusedLabelColor = colors.accent,
        unfocusedLabelColor = colors.muted,
        disabledLabelColor = colors.muted,
        errorLabelColor = errorColor,
        focusedSupportingTextColor = colors.muted,
        unfocusedSupportingTextColor = colors.muted,
        disabledSupportingTextColor = colors.muted,
        errorSupportingTextColor = errorColor
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) { if (isError && supportingText != null) error(supportingText) }
            .defaultMinSize(minHeight = OrbitTheme.space.row),
        enabled = enabled,
        textStyle = LocalTextStyle.current.merge(TextStyle(color = if (enabled) colors.text else colors.muted)),
        cursorBrush = SolidColor(if (isError) errorColor else colors.accent),
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        interactionSource = interactions,
        decorationBox = { innerTextField ->
            // The filled layout keeps the label inside the fill. An outlined label would cut a notch into it.
            TextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = innerTextField,
                enabled = enabled,
                singleLine = singleLine,
                visualTransformation = visualTransformation,
                interactionSource = interactions,
                isError = isError,
                label = if (label != null) ({ Text(label) }) else null,
                placeholder = if (placeholder != null) ({ Text(placeholder) }) else null,
                trailingIcon = trailingIcon,
                supportingText = if (supportingText != null) {
                    { Text(supportingText, Modifier.semantics { if (announceSupportingText) liveRegion = LiveRegionMode.Polite }) }
                } else null,
                shape = OrbitTheme.shapes.m,
                colors = fieldColors,
                container = {
                    OutlinedTextFieldDefaults.Container(enabled, isError, interactions, colors = fieldColors, shape = OrbitTheme.shapes.m)
                }
            )
        }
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
