package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.Personal
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * Settings → Personal: what Orbit calls you, what it should know about you and how it should reply. Nothing is
 * saved until Save, so backing out of the sheet leaves the old profile as it was.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonalSheet(
    profile: PersonalProfile,
    onSave: (PersonalProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val uiResources = LocalResources.current
    // The sheet's open flag survives rotation and process restore (rememberSaveable in ChatScreen), so the
    // unsaved draft must too; with plain remember the reopened sheet silently reset to the saved profile.
    // Still nothing is saved to the profile until Save.
    var name by rememberSaveable { mutableStateOf(profile.name) }
    var about by rememberSaveable { mutableStateOf(profile.about) }
    var style by rememberSaveable { mutableStateOf(profile.replyStyle) }

    val draft = PersonalProfile(name = name, about = about, replyStyle = style)
    val changed = Personal.clean(draft) != Personal.clean(profile)
    val anything = !draft.isEmpty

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
            Text(
                uiResources.getString(R.string.studio_settings_personal),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                uiResources.getString(R.string.locale_orbit_saves_your_profile_on_this_phone_and),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OrbitTextField(
                value = name,
                // One line, and no more than the limit: a pasted newline becomes a space.
                onValueChange = { name = it.replace('\n', ' ').take(Personal.MAX_NAME) },
                label = uiResources.getString(R.string.locale_what_should_orbit_call_you),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = about,
                onValueChange = { about = it.take(Personal.MAX_FIELD) },
                label = { Text(uiResources.getString(R.string.locale_what_should_orbit_know_about_you)) },
                placeholder = { Text(uiResources.getString(R.string.locale_your_work_what_you_re_learning_anything_that)) },
                minLines = 3,
                maxLines = 8,
                supportingText = { FieldCount(about.length) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                uiResources.getString(R.string.locale_how_should_orbit_reply),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = OrbitTheme.space.xs)
            )
            Text(
                uiResources.getString(R.string.locale_quick_picks),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s),
                verticalArrangement = Arrangement.Top
            ) {
                val colors = MaterialTheme.colorScheme
                Personal.STYLE_CHIPS.forEach { chip ->
                    val selected = Personal.hasChip(style, chip)
                    // The theme's secondaryContainer sits close to the sheet colour, so a picked
                    // chip used to look like it had lost its outline. Accent fill, accent edge and
                    // a check mark make "on" read at a glance, and not by colour alone.
                    FilterChip(
                        selected = selected,
                        onClick = { style = Personal.toggleChip(style, chip) },
                        label = { Text(personalChipLabel(uiResources, chip)) },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    OrbitIcons.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.primaryContainer,
                            selectedLabelColor = colors.onPrimaryContainer,
                            selectedLeadingIconColor = colors.primary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            selectedBorderColor = colors.primary,
                            selectedBorderWidth = 1.dp
                        )
                    )
                }
            }
            OutlinedTextField(
                value = style,
                onValueChange = { style = it.take(Personal.MAX_FIELD) },
                placeholder = { Text(uiResources.getString(R.string.locale_or_write_your_own)) },
                minLines = 3,
                maxLines = 8,
                supportingText = { FieldCount(style.length) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = uiResources.getString(R.string.locale_how_should_orbit_reply)
                }
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
            ) {
                TextButton(
                    onClick = {
                        name = ""
                        about = ""
                        style = ""
                    },
                    enabled = anything
                ) { Text(uiResources.getString(R.string.ui_clear_all)) }
                Button(
                    shape = com.hydrogen.ai.ui.OrbitButtonShape,
                    onClick = { onSave(Personal.clean(draft)) },
                    enabled = changed
                ) { Text(uiResources.getString(R.string.reply_code_save)) }
            }
        }
    }
}

@Composable
private fun FieldCount(length: Int) {
    Text("$length / ${Personal.MAX_FIELD}")
}

/** Labels only. The chip's saved instructions and the user's own text are never translated. */
internal fun personalChipLabel(resources: android.content.res.Resources, chip: Personal.StyleChip): String =
    when (chip.label) {
        "Short" -> resources.getString(R.string.locale_short)
        "Detailed" -> resources.getString(R.string.locale_detailed)
        "Casual" -> resources.getString(R.string.locale_casual)
        "Professional" -> resources.getString(R.string.locale_professional)
        "Direct" -> resources.getString(R.string.locale_direct)
        "Examples" -> resources.getString(R.string.locale_examples)
        "No emojis" -> resources.getString(R.string.locale_no_emojis)
        else -> chip.label
    }
