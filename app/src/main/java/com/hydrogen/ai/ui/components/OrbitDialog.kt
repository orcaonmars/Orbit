package com.hydrogen.ai.ui.components

import com.hydrogen.ai.ui.components.OrbitNote
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.DialogProperties
import com.hydrogen.ai.ui.theme.LocalOrbitPalette
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Danger text is reserved for destructive confirms; ordinary confirms use the accent. */
internal fun dialogConfirmColor(destructive: Boolean, accent: Color, negative: Color): Color =
    if (destructive) negative else accent

/** One button of an [OrbitDialog]. The label is a verb, never "OK". */
class OrbitDialogAction(
    val label: String,
    val enabled: Boolean = true,
    /** Deletes or gives up something, so it is drawn in the negative color. */
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

/** The heading of a dialog. Only a dialog whose own list has to scroll it places it by hand. */
@Composable
fun OrbitDialogTitle(text: String, announce: Boolean = false) {
    Text(
        text,
        Modifier.fillMaxWidth().semantics { heading(); if (announce) liveRegion = LiveRegionMode.Polite },
        style = OrbitTheme.type.titleMedium,
        color = OrbitTheme.colors.text
    )
}

/**
 * Every dialog in the app. The title and [content] scroll together, so at large text sizes the title never squeezes
 * out a field, and the buttons stay in reach below.
 *
 * - [onDismiss] runs on a tap outside and on back. The [dismiss] button has its own action.
 * - [confirm] is drawn in the accent, or in the negative color when it is destructive. The others are muted.
 * - [scrolls] is false for content that brings its own lazy list. The title then stays in place, or is null and
 *   part of that list.
 * - [buttons] replaces the button row where full-width buttons are needed.
 */
@Composable
fun OrbitDialog(
    title: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirm: OrbitDialogAction? = null,
    dismiss: OrbitDialogAction? = null,
    extra: OrbitDialogAction? = null,
    scrolls: Boolean = true,
    announceTitle: Boolean = false,
    properties: DialogProperties = DialogProperties(),
    buttons: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = OrbitTheme.colors
    AlertDialog(
        modifier = modifier,
        containerColor = colors.raised,
        titleContentColor = colors.text,
        textContentColor = colors.muted,
        shape = OrbitTheme.shapes.xl,
        properties = properties,
        onDismissRequest = onDismiss,
        confirmButton = {
            if (buttons != null) buttons()
            else if (confirm != null) DialogButton(confirm, dialogConfirmColor(confirm.destructive, colors.accent, colors.negative))
        },
        dismissButton = if (dismiss == null && extra == null) null else {
            {
                Row {
                    if (extra != null) DialogButton(extra, colors.muted)
                    if (dismiss != null) DialogButton(dismiss, colors.muted)
                }
            }
        },
        text = {
            Column(
                modifier = if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier,
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                if (title != null) {
                    OrbitDialogTitle(title, announceTitle)
                    Spacer(Modifier.height(OrbitTheme.space.xs))
                }
                content()
            }
        }
    )
}

@Composable
private fun DialogButton(action: OrbitDialogAction, color: Color) {
    TextButton(onClick = action.onClick, enabled = action.enabled, colors = ButtonDefaults.textButtonColors(contentColor = color)) {
        Text(action.label)
    }
}

/**
 * A question with one sentence or two.
 *
 * - The dialog is shown only while [visible] is true; the caller owns that state.
 * - [onDismiss] fires on the dismiss button, a tap outside and back. For the last two [onDismissRequest] runs first.
 * - [dismissLabel] is null when a single button is enough.
 * - [details] stands behind **Details**, for what doesn't have to be read before answering.
 */
@Composable
fun OrbitDialog(
    visible: Boolean,
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    destructive: Boolean = false,
    details: String? = null,
    onDismissRequest: (() -> Unit)? = null
) {
    if (!visible) return
    OrbitDialog(
        title = title,
        onDismiss = {
            onDismissRequest?.invoke()
            onDismiss()
        },
        modifier = modifier,
        confirm = OrbitDialogAction(confirmLabel, destructive = destructive, onClick = onConfirm),
        dismiss = dismissLabel?.let { OrbitDialogAction(it, onClick = onDismiss) }
    ) {
        if (details == null) Text(message, style = OrbitTheme.type.bodyMedium)
        else OrbitNote(message, details, style = OrbitTheme.type.bodyMedium)
    }
}

@Preview(name = "Paper dialog", showBackground = true)
@Composable
private fun PaperDialogPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        DialogPreview(destructive = false)
    }
}

@Preview(name = "Night dialog", showBackground = true)
@Composable
private fun NightDialogPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Night) {
        DialogPreview(destructive = false)
    }
}

@Preview(name = "Large font dialog", fontScale = 1.5f, showBackground = true)
@Composable
private fun LargeTextDialogPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        DialogPreview(destructive = false)
    }
}

@Preview(name = "Destructive dialog", showBackground = true)
@Composable
private fun DestructiveDialogPreview() {
    CompositionLocalProvider(LocalOrbitPalette provides OrbitPalettes.Paper) {
        DialogPreview(destructive = true)
    }
}

/**
 * Renders the real [OrbitDialog] so previews show the shipped surface instead of a sketch.
 * Preview callbacks are intentionally inert; screens wire [OrbitDialog] to state.
 */
@Composable
private fun DialogPreview(destructive: Boolean) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    Column(
        modifier = Modifier.background(colors.bg).padding(OrbitTheme.space.l),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        Text(
            text = "Behind the dialog",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        OrbitDialog(
            visible = true,
            title = if (destructive) uiResources.getString(R.string.ui_delete_this_chat) else uiResources.getString(R.string.ui_move_to_project_8c6b2e),
            message = if (destructive) {
                "This removes the conversation from this device. It cannot be undone."
            } else {
                "Choose where this conversation should live. You can move it again later."
            },
            onConfirm = {},
            onDismiss = {},
            confirmLabel = if (destructive) uiResources.getString(R.string.saved_prompts_delete) else uiResources.getString(R.string.ui_move),
            dismissLabel = uiResources.getString(R.string.saved_prompts_cancel),
            destructive = destructive
        )
    }
}
