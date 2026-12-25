package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.confirm
import com.hydrogen.ai.ui.theme.reject
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitPalette
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Untrusted program output is shown literally, never interpreted as Markdown, a link or an app action. */
@Composable
internal fun DeskCode(text: String, diff: Boolean = false) {
    val colors = OrbitTheme.colors
    // The two lines that name the file start with --- and +++ without being a change.
    val first = remember(text, diff) { if (diff && text.startsWith("--- ")) text.indexOf("\n@@") else -1 }
    val lines = remember(text, diff, colors) {
        buildAnnotatedString {
            var at = 0
            text.splitToSequence('\n').forEachIndexed { index, line ->
                if (index != 0) append('\n')
                withStyle(SpanStyle(if (diff && (at < first || line.startsWith("@@"))) colors.faint else colors.text)) { append(line) }
                at += line.length + 1
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // One text, so a long change stays quick to scroll and can be read in one go. The bands are drawn behind it.
    val bands = if (!diff) Modifier else Modifier.drawBehind {
        val shown = layout ?: return@drawBehind
        val words = shown.layoutInput.text.text
        for (row in 0 until shown.lineCount) {
            val from = words.lastIndexOf('\n', shown.getLineStart(row) - 1) + 1
            val tint = words.getOrNull(from)?.takeIf { from > first }?.let(colors::changed) ?: continue
            val top = shown.getLineTop(row)
            drawRect(tint, Offset(0f, top), Size(size.width, shown.getLineBottom(row) - top))
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = OrbitTheme.shapes.m, color = colors.code) {
        Text(lines, Modifier.padding(vertical = OrbitTheme.space.m).then(bands).padding(horizontal = OrbitTheme.space.m),
            style = OrbitCodeStyle, onTextLayout = { layout = it })
    }
}

/** What lies behind a line of a change that starts with [mark], or null when nothing changed there. */
internal fun OrbitPalette.changed(mark: Char): Color? = when (mark) {
    '+' -> diffAdd
    '-' -> diffRemove
    else -> null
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
        heading = LocalResources.current.getString(R.string.studio_settings_desktop), about = current.summary.folder,
        busy = busy, withNote = true, dismiss = dismiss, decide = decide
    )
}

/** The two answers a step takes, in the words of what it does. The phone never offers more than this one time. */
internal enum class DeskAnswers(val question: Int, val yes: Int, val no: Int) {
    RUN(R.string.desk_ask_run, R.string.desk_run_once, R.string.desk_dont_run),
    EDIT(R.string.desk_ask_edit, R.string.desk_edit_once, R.string.desk_dont_edit),
    ALLOW(R.string.desk_ask_allow, R.string.desk_allow_once, R.string.desk_dont_allow);

    companion object {
        fun of(step: DeskStep) = when (step.kind) {
            "run_command" -> RUN
            "write_file", "edit_file" -> EDIT
            else -> ALLOW
        }
    }
}

/**
 * Asks for one answer to one proposed step, shown whole. The answers stay in reach below while the step scrolls.
 * Back only closes it: the step keeps waiting. `withNote` offers a few words with a no.
 */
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
    val haptics = LocalHapticFeedback.current
    val answers = DeskAnswers.of(step)
    var confirming by remember(step) { mutableStateOf(false) }
    var rejecting by remember(step) { mutableStateOf(false) }
    var note by remember(step) { mutableStateOf("") }
    val space = OrbitTheme.space
    val yes = { risky: Boolean -> haptics.confirm(); decide(true, risky, "") }
    val no = { haptics.reject(); decide(false, false, note) }
    val wide = Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth()
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(wide.padding(horizontal = space.s), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = dismiss) { Icon(OrbitIcons.ArrowBack, uiResources.getString(R.string.desk_decide_later)) }
                    Text(heading, style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.muted)
                }
                LazyColumn(
                    wide.weight(1f), contentPadding = PaddingValues(space.l),
                    verticalArrangement = Arrangement.spacedBy(space.m)
                ) {
                    if (!valid) item {
                        OrbitProblem(uiResources.getString(R.string.ui_this_step_changed_go_back_to_the_task_and), warning = true)
                    } else {
                        item {
                            DeskHeading(uiResources.getString(answers.question))
                            DeskHint(about)
                            if (step.title.isNotBlank() && step.title != step.command) Text(step.title.take(500), style = OrbitTheme.type.bodyMedium)
                        }
                        if (step.risks.isNotEmpty()) item {
                            // Rewind brings files back, never what a command did.
                            val lasting = if (answers == DeskAnswers.RUN) listOf(uiResources.getString(R.string.desk_cant_undo)) else emptyList()
                            DeskWarning((step.risks + lasting).joinToString("\n"))
                        }
                        if (step.command != null) item { DeskCode(step.command.take(16_000)) }
                        if (step.diff != null) item { DeskCode(step.diff.take(60_000), diff = true) }
                        if (!step.reviewable) item { DeskWarning(uiResources.getString(R.string.ui_there_s_no_full_preview_of_this_step_here)) }
                    }
                }
                if (valid) Column(wide.padding(horizontal = space.l, vertical = space.s), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    val full = Modifier.fillMaxWidth()
                    if (rejecting) {
                        // Beside the answers, so a long diff never hides it.
                        OrbitTextField(
                            value = note, onValueChange = { if (it.length <= 2000) note = it },
                            modifier = full, singleLine = false, maxLines = 3,
                            label = uiResources.getString(R.string.desk_instead)
                        )
                        OrbitButton(uiResources.getString(answers.no), no, full, enabled = !busy)
                        OrbitButton(uiResources.getString(R.string.saved_prompts_cancel), { rejecting = false }, full, OrbitButtonStyle.Ghost)
                    } else {
                        if (step.reviewable) OrbitButton(uiResources.getString(answers.yes),
                            { if (step.risks.isEmpty()) yes(false) else confirming = true }, full, enabled = !busy)
                        OrbitButton(uiResources.getString(answers.no), { if (withNote) rejecting = true else no() }, full,
                            OrbitButtonStyle.Ghost, enabled = !busy)
                    }
                }
            }
        }
        if (confirming && valid) OrbitDialog(
            title = uiResources.getString(answers.question),
            onDismiss = { confirming = false },
            confirm = OrbitDialogAction(uiResources.getString(answers.yes), enabled = !busy, destructive = true) { yes(true) },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { confirming = false }
        ) {
            Text(step.risks.joinToString("\n\n"))
        }
    }
}

@Composable
internal fun DeskWarning(text: String) {
    val space = OrbitTheme.space
    Row(
        Modifier.fillMaxWidth().background(OrbitTheme.colors.surface2, OrbitTheme.shapes.m).padding(space.m),
        horizontalArrangement = Arrangement.spacedBy(space.s)
    ) {
        Icon(OrbitIcons.Warning, null, Modifier.padding(top = space.xxs).size(OrbitTheme.icon.s), tint = OrbitTheme.colors.warning)
        Text(text, Modifier.weight(1f), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
    }
}

/** What was answered from this phone since it connected. Kept in memory only. */
internal data class DeskReceipt(val step: String, val label: String, val allowed: Boolean) {
    companion object {
        fun of(step: DeskStep, allowed: Boolean) =
            DeskReceipt(step.id, (step.command ?: step.title.ifBlank { step.kind.replace('_', ' ') }).trim().lineSequence().first().take(80), allowed)
    }
}

@Composable
internal fun DeskReceipts(receipts: List<DeskReceipt>) {
    if (receipts.isEmpty()) return
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
        receipts.takeLast(3).forEach {
            Row(horizontalArrangement = Arrangement.spacedBy(space.s), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (it.allowed) OrbitIcons.Check else OrbitIcons.Close, null, Modifier.size(OrbitTheme.icon.s),
                    tint = if (it.allowed) colors.positive else colors.faint)
                Text(uiResources.getString(if (it.allowed) R.string.desk_receipt_allowed else R.string.desk_receipt_refused, it.label),
                    style = OrbitTheme.type.bodySmall, color = colors.muted)
            }
        }
    }
}
