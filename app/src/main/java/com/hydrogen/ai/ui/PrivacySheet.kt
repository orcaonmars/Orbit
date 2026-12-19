package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.hydrogen.ai.model.PrivacyFacts
import com.hydrogen.ai.model.PrivacySummary
import com.hydrogen.ai.ui.theme.OrbitTheme

/** The word the user must type before "Delete all local data" runs. */
const val DELETE_ALL_CONFIRM_WORD = "DELETE"

/**
 * Privacy & data: what Orbit keeps on the phone, where messages go, and a way to wipe everything.
 * All wording comes from [PrivacySummary], which is unit-tested.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySheet(
    facts: PrivacyFacts?,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    var confirming by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }

    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(bottom = OrbitTheme.space.xxl),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(uiResources.getString(R.string.studio_settings_privacy), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

            if (facts == null) {
                Text(
                    if (loadFailed) uiResources.getString(R.string.ui_couldn_t_check_what_s_saved_on_this_phone) else uiResources.getString(R.string.ui_checking_what_s_saved_on_this_phone),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (loadFailed) OrbitTheme.colors.negative else OrbitTheme.colors.muted,
                    style = OrbitTheme.type.bodyMedium
                )
                if (loadFailed) TextButton(onClick = onRetry) { Text(uiResources.getString(R.string.reply_try_again)) }
            } else PrivacySummary.sections(facts).forEach { section ->
                Surface(
                    shape = OrbitTheme.shapes.m,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(OrbitTheme.space.m), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                        Text(
                            section.title,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() }
                        )
                        section.lines.forEach { line ->
                            Text(line, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            Text(
                uiResources.getString(R.string.ui_delete_all_local_data),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = OrbitTheme.space.s).semantics { heading() }
            )
            Text(
                "Removes every chat, unsent draft, attachment, memory note, saved prompt, persona and saved connection from this " +
                    "phone, and forgets your server settings, saved API keys and any PC pairing. Your appearance " +
                    "settings stay.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                shape = com.hydrogen.ai.ui.OrbitButtonShape,
                onClick = { typed = ""; confirming = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) { Text(uiResources.getString(R.string.ui_delete_all_local_data)) }
        }
    }

    if (confirming) {
        val matches = typed.trim() == DELETE_ALL_CONFIRM_WORD
        AlertDialog(
            onDismissRequest = { confirming = false },
            // The heading sits in the scrolling body, not the title slot. At large text sizes the dialog runs out of
            // height, and a fixed title squeezed the field until it vanished. The buttons stay pinned below.
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
                ) {
                    Text(
                        uiResources.getString(R.string.ui_delete_everything_on_this_phone),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = OrbitTheme.space.s).semantics { heading() }
                    )
                    Text(uiResources.getString(R.string.ui_this_can_t_be_undone_export_any_chats_you, DELETE_ALL_CONFIRM_WORD))
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it.take(20) },
                        singleLine = true,
                        label = { Text(uiResources.getString(R.string.ui_type, DELETE_ALL_CONFIRM_WORD)) },
                        // Done closes the keyboard, so the buttons it covered come back into view.
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = matches,
                    onClick = {
                        confirming = false
                        onDeleteAll()
                    }
                ) { Text(uiResources.getString(R.string.ui_delete_everything), color = if (matches) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
        )
    }
}
