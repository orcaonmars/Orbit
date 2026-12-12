package com.hydrogen.ai.desktop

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.OrbitIcons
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
        Text(lines, Modifier.padding(OrbitTheme.space.m), fontFamily = FontFamily.Monospace, style = OrbitTheme.type.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskReviewPanel(
    review: DeskReview,
    current: DeskTask,
    busy: Boolean,
    dismiss: () -> Unit,
    decide: (approve: Boolean, confirmedRisk: Boolean, note: String) -> Unit
) {
    val step = review.step
    val valid = review.task == current.summary.id && current.steps.any { it == step && it.pending }
    var confirming by remember(review) { mutableStateOf(false) }
    var rejecting by remember(review) { mutableStateOf(false) }
    var note by remember(review) { mutableStateOf("") }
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
                    IconButton(onClick = dismiss) { Icon(OrbitIcons.ArrowBack, "Return to task") }
                    DeskHeading("Review step")
                }
                LazyColumn(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth(), contentPadding = PaddingValues(space.l),
                    verticalArrangement = Arrangement.spacedBy(space.m)
                ) {
                    item {
                        DeskHint("${current.summary.folder}  /  ${step.kind.replace('_', ' ')}")
                        if (step.title != step.command) Text(step.title.take(500), style = OrbitTheme.type.titleMedium)
                    }
                    if (!valid) item {
                        Text("This step changed. Return to the task and review the current version.", color = OrbitTheme.colors.warning)
                    } else {
                        if (step.risks.isNotEmpty()) item {
                            Text("Risky step", color = OrbitTheme.colors.warning, style = OrbitTheme.type.titleMedium)
                            step.risks.forEach { Text(it, color = OrbitTheme.colors.warning) }
                        }
                        if (step.command != null) item { DeskCode(step.command.take(16_000)) }
                        if (step.diff != null) item { DeskCode(step.diff.take(60_000), diff = true) }
                        if (!step.reviewable) item {
                            Text("A complete, readable preview is required. Review this step on your PC to approve it.",
                                color = OrbitTheme.colors.warning)
                        }
                        if (rejecting) item {
                            OutlinedTextField(
                                value = note, onValueChange = { if (it.length <= 2000) note = it },
                                modifier = Modifier.fillMaxWidth(), maxLines = 5,
                                label = { Text("Reason for rejection (optional)") }, shape = OrbitTheme.shapes.l
                            )
                        }
                        item {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                                if (rejecting) {
                                    OutlinedButton({ rejecting = false }, shape = OrbitButtonShape) { Text("Cancel") }
                                    Button({ decide(false, false, note) }, enabled = !busy, shape = OrbitButtonShape) {
                                        Text("Send rejection")
                                    }
                                } else {
                                    OutlinedButton({ rejecting = true }, enabled = !busy, shape = OrbitButtonShape) { Text("Reject") }
                                    if (step.reviewable) Button(
                                        onClick = { if (step.risks.isEmpty()) decide(true, false, "") else confirming = true },
                                        enabled = !busy, shape = OrbitButtonShape
                                    ) { Text(if (step.risks.isEmpty()) "Approve step" else "Review risks") }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (confirming && valid) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Approve this risky step?") },
            text = { LazyColumn { item { Text(step.risks.joinToString("\n\n")) } } },
            confirmButton = { TextButton({ decide(true, true, "") }, enabled = !busy) { Text("Approve risky step") } },
            dismissButton = { TextButton({ confirming = false }) { Text("Cancel") } }
        )
    }
}
