package com.hydrogen.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * The one-time "What's new" sheet after updating from an older Orbit, also reachable from About. Any way out of the
 * sheet (the button, a swipe down, Back) counts as seen, so it never comes back for the same version.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(onDismiss: () -> Unit) {
    val uiResources = LocalResources.current
    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        // The list scrolls; the button stays pinned under it, so it is in reach on short screens too.
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = OrbitTheme.space.xl).padding(bottom = OrbitTheme.space.xxl)) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    uiResources.getString(R.string.ui_what_s_new_in_orbit_1_2),
                    style = MaterialTheme.typography.titleLarge,
                    color = OrbitTheme.colors.text,
                    modifier = Modifier.semantics { heading() }
                )
                Spacer(Modifier.height(OrbitTheme.space.xs))
                Text(uiResources.getString(R.string.ui_your_chats_notes_and_settings_stay_as_they_were), style = MaterialTheme.typography.bodyMedium, color = OrbitTheme.colors.muted)
                Spacer(Modifier.height(OrbitTheme.space.xl))
                Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.l)) {
                    WhatsNew.ITEMS.forEach { item ->
                        val copy = when (item.topic) {
                            WhatsNew.Topic.DESKTOP -> R.string.studio_settings_desktop to R.string.ui_pair_your_phone_with_a_pc_using_a_qr
                            WhatsNew.Topic.REVIEW -> R.string.ui_review_on_the_go to R.string.ui_start_a_plan_in_a_shared_folder_read_the
                            WhatsNew.Topic.FLEET -> R.string.ui_task_fleet to R.string.ui_start_a_text_task_check_progress_or_pause_a
                        }
                        WhatsNewRow(
                            title = uiResources.getString(copy.first),
                            body = uiResources.getString(copy.second)
                        )
                    }
                }
                Spacer(Modifier.height(OrbitTheme.space.l))
            }
            Button(shape = com.hydrogen.ai.ui.OrbitButtonShape, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(uiResources.getString(R.string.ui_start_chatting))
            }
        }
    }
}

@Composable
private fun WhatsNewRow(title: String, body: String) {
    // One node per row for TalkBack: "A new look. Night, Paper and ..." instead of two stops.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "${title}. ${body}" },
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        Box(
            modifier = Modifier
                .padding(top = OrbitTheme.space.s)
                .size(6.dp)
                .background(OrbitTheme.colors.accent, CircleShape)
        )
        Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xxs)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = OrbitTheme.colors.text)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = OrbitTheme.colors.muted)
        }
    }
}
