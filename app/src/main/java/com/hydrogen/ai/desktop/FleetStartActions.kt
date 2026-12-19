package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme

/** No default folder, no persisted selection, and no Start action on the choice list. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FleetStartActions(
    review: FleetFolderReview?, ready: Boolean, complete: Boolean,
    loadFolders: () -> Unit, useText: () -> Unit, startText: () -> Unit, startShared: (DeskFolder) -> Unit
) {
    val uiResources = LocalResources.current
    val wide = Modifier.fillMaxWidth()
    val space = OrbitTheme.space
    val focus = LocalFocusManager.current
    val picker = remember { BringIntoViewRequester() }
    var reveal by remember { mutableStateOf(false) }
    val showFolders = {
        focus.clearFocus()
        reveal = true
        loadFolders()
    }
    // At large type the list can appear below both the keyboard and the viewport.
    // Scroll only after a deliberate request, never on a stale grant or during a retry.
    LaunchedEffect(review, ready) {
        if (reveal && ready && review != null) {
            reveal = false
            if (review.choices.isNotEmpty() && review.selected == null) {
                withFrameNanos { }
                picker.bringIntoView()
            }
        }
    }
    if (review == null) {
        OrbitButton(uiResources.getString(R.string.ui_use_a_pc_folder), showFolders, wide, style = OrbitButtonStyle.Secondary, enabled = ready)
        OrbitButton(uiResources.getString(R.string.ui_start_task), startText, wide, enabled = ready && complete)
        return
    }

    val folder = review.selected
    DeskHeading(uiResources.getString(R.string.ui_shared_folder))
    when {
        !ready && folder == null -> DeskLoading(uiResources.getString(R.string.ui_checking_your_pc))
        folder != null -> {
            Text(folder.name, wide.semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodyLarge)
            DeskHint(uiResources.getString(R.string.ui_review_any_file_changes_on_your_pc))
            OrbitButton(uiResources.getString(R.string.ui_change_folder), showFolders, wide, style = OrbitButtonStyle.Secondary, enabled = ready)
        }
        else -> {
            if (review.choices.isEmpty()) {
                DeskHint(uiResources.getString(R.string.ui_no_folders_available_for_fleet_update_orbit_desktop_and))
            } else {
                DeskHint(uiResources.getString(R.string.ui_choose_one_folder_you_ll_see_its_name_again))
                LazyColumn(
                    wide.heightIn(max = space.touch * 5).bringIntoViewRequester(picker),
                    verticalArrangement = Arrangement.spacedBy(space.xs)
                ) {
                    items(review.choices, key = { it.id }) { choice ->
                        Text(
                            choice.name,
                            wide.clip(OrbitTheme.shapes.m).background(OrbitTheme.colors.surface2)
                                .clickable(role = Role.Button, onClickLabel = uiResources.getString(R.string.ui_choose_folder)) { review.choose(choice) }
                                .heightIn(min = space.touch).padding(space.m),
                            color = OrbitTheme.colors.text, style = OrbitTheme.type.bodyLarge
                        )
                    }
                }
            }
            OrbitButton(uiResources.getString(R.string.ui_refresh_folders), showFolders, wide, style = OrbitButtonStyle.Secondary, enabled = ready)
        }
    }
    OrbitButton(uiResources.getString(R.string.ui_use_text_only), useText, wide, style = OrbitButtonStyle.Secondary, enabled = ready)
    if (folder != null) {
        OrbitButton(
            uiResources.getString(R.string.ui_start_task), { startShared(folder) },
            wide.semantics { contentDescription = uiResources.getString(R.string.ui_start_task_in, folder.name) }, enabled = ready && complete
        )
    }
}
