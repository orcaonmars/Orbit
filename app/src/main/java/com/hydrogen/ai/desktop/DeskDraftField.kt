package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.voice.TaskDictation

internal enum class DeskDraft(val label: String, val spokenLabel: String, val limit: Int, val labelRes: Int? = null) {
    Plan("What should the PC work on?", "task prompt", DESK_PROMPT_LIMIT),
    FollowUp("Follow-up message", "follow-up", DESK_PROMPT_LIMIT),
    Goal("Goal", "goal", FLEET_GOAL_LIMIT),
    Answer("Your answer", "answer", FLEET_ANSWER_LIMIT),
    Guidance("Guidance", "guidance", FLEET_GUIDANCE_LIMIT),
    LeadGoal("Goal", "goal", GOAL_DRAFT_LIMIT, R.string.fleet_goal_label),
    LeadNote("What should change? (optional)", "plan changes", LEAD_NOTE_LIMIT, R.string.fleet_lead_note_label),
    LeadGuide("What should the workers know?", "guidance", LEAD_NOTE_LIMIT, R.string.fleet_lead_guide_note),
    LeadRetry("What should be different? (optional)", "change for the next try", LEAD_NOTE_LIMIT, R.string.fleet_lead_retry_note),
    LeadBack("What should change?", "change request", LEAD_NOTE_LIMIT, R.string.fleet_lead_back_note),
    LeadComment("What should change here?", "comment", LEAD_NOTE_LIMIT, R.string.fleet_lead_comment_note)
}

/** Typing and reviewed speech share a single bounded draft. Sending is a separate control. */
@Composable
internal fun DeskDraftField(
    session: Any, field: DeskDraft, target: Any?, value: String, enabled: Boolean,
    onValueChange: (String) -> Unit
) {
    val uiResources = LocalResources.current
    val label = field.labelRes?.let { uiResources.getString(it) } ?: field.label
    // Text that is already too long can still be made shorter.
    val change: (String) -> Unit = { if (enabled && (it.length <= field.limit || it.length < value.length)) onValueChange(it) }
    Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        // Keep the label outside the input so it never competes with the mic at large type.
        Text(label, Modifier.fillMaxWidth(), style = OrbitTheme.type.labelMedium)
        OrbitTextField(
            value, change, label = null, Modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = enabled, singleLine = false, minLines = 2, maxLines = 6,
            trailingIcon = {
                TaskDictation(
                    Triple(session, field, target), field.spokenLabel, value, field.limit,
                    enabled && target != null, change
                )
            },
            supportingText = if (field == DeskDraft.Guidance) {
                uiResources.getString(R.string.ui_for_example_keep_the_public_api_as_it_is)
            } else null
        )
    }
}
