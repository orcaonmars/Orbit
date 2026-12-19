package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme

enum class SavedPanel(private val label: String) {
    MEMORY("your notes"), PERSONAL("your profile"), PROJECTS("your projects"),
    DIAGNOSTICS("connection reports");

    val openError get() = "Couldn’t open $label."
    val saveError get() = "Couldn’t save changes to $label."
    fun status(issue: PanelProblem) = when (issue) {
        PanelProblem.UNREADABLE -> openError
        PanelProblem.READING -> "Opening $label…"
        PanelProblem.NOT_SAVED -> saveError
        PanelProblem.SAVING -> "Saving changes…"
    }
}

enum class PanelProblem(val read: Boolean, val busy: Boolean) {
    UNREADABLE(true, false), READING(true, true), NOT_SAVED(false, false), SAVING(false, true)
}

internal fun ChatUiState.withPanelProblem(panel: SavedPanel, issue: PanelProblem?): ChatUiState {
    if (panelProblems[panel] == issue) return this
    return copy(panelProblems = if (issue == null) panelProblems - panel else panelProblems + (panel to issue))
}

/** Preserve an open editor behind a save failure. A failed initial read must never open a blank editor. */
@Composable
internal fun SavedPanelHost(
    panel: SavedPanel,
    issue: PanelProblem?,
    onRetry: (SavedPanel) -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    val uiResources = LocalResources.current
    if (issue?.read != true) content()
    if (issue == null) return
    val title = panel.status(issue)
    AlertDialog(
        onDismissRequest = onClose,
        shape = OrbitTheme.shapes.xl,
        containerColor = OrbitTheme.colors.surface,
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
            ) {
                Text(title, Modifier.fillMaxWidth().semantics { heading(); liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.titleMedium, color = OrbitTheme.colors.text)
                if (!issue.busy) {
                    Text(
                        if (issue.read) uiResources.getString(R.string.ui_your_saved_data_hasn_t_been_changed_try_opening)
                        else uiResources.getString(R.string.ui_the_changes_are_still_in_orbit_for_now_check),
                        Modifier.fillMaxWidth(), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted
                    )
                }
            }
        },
        confirmButton = {
            if (!issue.busy) OrbitButton(uiResources.getString(R.string.reply_try_again), onClick = { onRetry(panel) })
        },
        dismissButton = { OrbitButton(uiResources.getString(R.string.ui_close), onClick = onClose, style = OrbitButtonStyle.Ghost) }
    )
}
