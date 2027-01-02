package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import com.hydrogen.ai.ui.components.OrbitSheet
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitTextField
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme

/** The word the user must type before "Delete all local data" runs. */
const val DELETE_ALL_CONFIRM_WORD = "DELETE"

/**
 * Privacy & data: what Pagoda keeps on the phone, where messages go, and a way to wipe everything.
 * All wording comes from [PrivacySummary], which is unit-tested.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySheet(
    facts: PrivacyFacts?,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit,
    otherProfiles: Boolean = false
) {
    val uiResources = LocalResources.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    var policyFailed by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }

    OrbitSheet(onDismiss = onDismiss) {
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
                if (loadFailed) OrbitProblem(uiResources.getString(R.string.ui_couldn_t_check_what_s_saved_on_this_phone))
                else Text(
                    uiResources.getString(R.string.ui_checking_what_s_saved_on_this_phone),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = OrbitTheme.colors.muted,
                    style = OrbitTheme.type.bodyMedium
                )
                if (loadFailed) TextButton(onClick = onRetry) { Text(uiResources.getString(R.string.reply_try_again)) }
            } else PrivacySummary.sections(facts, uiResources).forEach { section ->
                Surface(
                    shape = OrbitTheme.shapes.m,
                    color = MaterialTheme.colorScheme.surfaceVariant,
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

            OrbitButton(
                uiResources.getString(R.string.privacy_read_policy),
                onClick = { policyFailed = !openWebPage(context, com.hydrogen.ai.model.AboutOrbit.PRIVACY_POLICY_URL) },
                modifier = Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Secondary
            )
            if (policyFailed) Text(
                uiResources.getString(R.string.privacy_policy_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                uiResources.getString(R.string.ui_delete_all_local_data),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = OrbitTheme.space.s).semantics { heading() }
            )
            OrbitNote(
                uiResources.getString(R.string.privacy_delete_local_data_disclosure) +
                    if (otherProfiles) " " + uiResources.getString(R.string.profile_privacy_note) else "",
                uiResources.getString(R.string.privacy_delete_local_data_disclosure_details),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OrbitButton(
                uiResources.getString(R.string.ui_delete_all_local_data),
                onClick = { typed = ""; confirming = true },
                modifier = Modifier.fillMaxWidth(),
                style = OrbitButtonStyle.Danger
            )
        }
    }

    if (confirming) {
        val matches = typed.trim() == DELETE_ALL_CONFIRM_WORD
        OrbitDialog(
            title = uiResources.getString(R.string.ui_delete_everything_on_this_phone),
            onDismiss = { confirming = false },
            confirm = OrbitDialogAction(uiResources.getString(R.string.ui_delete_everything), enabled = matches, destructive = true) {
                confirming = false
                onDeleteAll()
            },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { confirming = false }
        ) {
            Text(uiResources.getString(R.string.ui_this_can_t_be_undone_export_any_chats_you, DELETE_ALL_CONFIRM_WORD))
            OrbitTextField(
                value = typed,
                onValueChange = { typed = it.take(20) },
                singleLine = true,
                label = uiResources.getString(R.string.ui_type, DELETE_ALL_CONFIRM_WORD),
                // Done closes the keyboard, so the buttons it covered come back into view.
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
