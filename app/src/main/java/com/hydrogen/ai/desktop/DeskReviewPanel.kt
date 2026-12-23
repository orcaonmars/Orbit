package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Untrusted program output is shown literally, never interpreted as Markdown, a link or an app action. */
@Composable
internal fun DeskCode(text: String, diff: Boolean = false) {
    val colors = OrbitTheme.colors
    val lines = remember(text, diff, colors) {
        buildAnnotatedString {
            text.splitToSequence('\n').forEachIndexed { index, line ->
                if (index != 0) append('\n')
                val color = when {
                    diff && line.startsWith("+") -> colors.positive
                    diff && line.startsWith("-") -> colors.negative
                    diff && line.startsWith("@@") -> colors.accent
                    else -> colors.text
                }
                withStyle(SpanStyle(color)) { append(line) }
            }
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = OrbitTheme.shapes.m, color = colors.code) {
        Text(lines, Modifier.padding(OrbitTheme.space.m), style = OrbitCodeStyle)
    }
}

@Composable
internal fun DeskReviewPanel(
    review: DeskReview,
    current: DeskTask,
    busy: Boolean,
    dismiss: () -> Unit,
    decide: (approve: Boolean, confirmedRisk: Boolean, note: String) -> Unit
) {
    val step = review.step
    DeskStepPanel(
        step, valid = review.task == current.summary.id && current.steps.any { it == step && it.pending },
        heading = LocalResources.current.getString(R.string.ui_review_step), about = "${current.summary.folder}  /  ${step.kind.replace('_', ' ')}",
        busy = busy, withNote = true, dismiss = dismiss, decide = decide
    )
}

/** Shows one proposed step whole and takes one answer. `withNote` offers a reason with a no. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskStepPanel(
    step: DeskStep,
    valid: Boolean,
    heading: String,
    about: String,
    busy: Boolean,
    withNote: Boolean,
    dismiss: () -> Unit,
    decide: (approve: Boolean, confirmedRisk: Boolean, note: String) -> Unit
) {
    val uiResources = LocalResources.current
    var confirming by remember(step) { mutableStateOf(false) }
    var rejecting by remember(step) { mutableStateOf(false) }
    var note by remember(step) { mutableStateOf("") }
    val space = OrbitTheme.space
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = space.s),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = dismiss) { Icon(OrbitIcons.ArrowBack, uiResources.getString(R.string.ui_return_to_task)) }
                    DeskHeading(heading)
                }
                LazyColumn(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth(), contentPadding = PaddingValues(space.l),
                    verticalArrangement = Arrangement.spacedBy(space.m)
                ) {
                    if (!valid) item {
                        Text(uiResources.getString(R.string.ui_this_step_changed_go_back_to_the_task_and), color = OrbitTheme.colors.warning)
                    } else {
                        item {
                            DeskHint(about)
                            if (step.title != step.command) Text(step.title.take(500), style = OrbitTheme.type.titleMedium)
                        }
                        if (step.risks.isNotEmpty()) item {
                            Text(uiResources.getString(R.string.ui_risky_step), color = OrbitTheme.colors.warning, style = OrbitTheme.type.titleMedium)
                            step.risks.forEach { Text(it, color = OrbitTheme.colors.warning) }
                        }
                        if (step.command != null) item { DeskCode(step.command.take(16_000)) }
                        if (step.diff != null) item { DeskCode(step.diff.take(60_000), diff = true) }
                        if (!step.reviewable) item {
                            Text(uiResources.getString(R.string.ui_there_s_no_full_preview_of_this_step_here),
                                color = OrbitTheme.colors.warning)
                        }
                        if (rejecting) item {
                            OutlinedTextField(
                                value = note, onValueChange = { if (it.length <= 2000) note = it },
                                modifier = Modifier.fillMaxWidth(), maxLines = 5,
                                label = { Text(uiResources.getString(R.string.ui_reason_for_rejection_optional)) }, shape = OrbitTheme.shapes.l
                            )
                        }
                        item {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                                if (rejecting) {
                                    OutlinedButton({ rejecting = false }, shape = OrbitButtonShape) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
                                    Button({ decide(false, false, note) }, enabled = !busy, shape = OrbitButtonShape) {
                                        Text(uiResources.getString(R.string.ui_send_rejection))
                                    }
                                } else {
                                    OutlinedButton({ if (withNote) rejecting = true else decide(false, false, "") }, enabled = !busy, shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_reject)) }
                                    if (step.reviewable) Button(
                                        onClick = { if (step.risks.isEmpty()) decide(true, false, "") else confirming = true },
                                        enabled = !busy, shape = OrbitButtonShape
                                    ) { Text(if (step.risks.isEmpty()) uiResources.getString(R.string.ui_approve_step) else uiResources.getString(R.string.ui_review_risks)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (confirming && valid) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(uiResources.getString(R.string.ui_approve_this_risky_step)) },
            text = { LazyColumn { item { Text(step.risks.joinToString("\n\n")) } } },
            confirmButton = { TextButton({ decide(true, true, "") }, enabled = !busy) { Text(uiResources.getString(R.string.ui_approve_risky_step)) } },
            dismissButton = { TextButton({ confirming = false }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
        )
    }
}
