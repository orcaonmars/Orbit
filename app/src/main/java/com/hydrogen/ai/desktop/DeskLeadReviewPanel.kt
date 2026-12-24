package com.hydrogen.ai.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.OrbitMenu
import com.hydrogen.ai.ui.OrbitMenuItem
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Every change of a finished run. Approving applies exactly this result to the owner's branch on the PC. */
@Composable
internal fun DeskLeadReviewPanel(
    review: DeskLeadReview, run: DeskLeadRun, session: Any, ready: Boolean, problem: String?, dismiss: () -> Unit, approve: () -> Unit,
    comment: (file: String, line: Int?, note: String) -> Unit, sendBack: (task: DeskLeadTask, note: String, output: Boolean) -> Unit
) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val patches = remember(review) { review.files.map { file -> file.patch?.let(::deskPatch) } }
    var place by remember(review) { mutableStateOf<Pair<Int, Int?>?>(null) }
    // Kept above the list, so scrolling away never drops what was written.
    var note by remember(review) { mutableStateOf("") }
    var confirming by remember(review) { mutableStateOf(false) }
    val back = remember(review) { DeskLeadBackDraft() }
    val pick = { file: Int, line: Int? -> if (place != file to line) { place = file to line; note = "" } }
    val box = @Composable { file: Int, line: Int? ->
        DeskLeadComment(session, review.files[file].path to line, line, note, ready, { note = it }, { place = null }) { comment(review.files[file].path, line, note) }
    }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = colors.bg) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth().padding(horizontal = space.s), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = dismiss) { Icon(OrbitIcons.ArrowBack, uiResources.getString(R.string.fleet_lead_review_close)) }
                    DeskHeading(uiResources.getString(R.string.fleet_lead_review_title))
                }
                if (problem != null) Text(deskProblemCopy(uiResources, problem),
                    Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth().padding(horizontal = space.l, vertical = space.s).semantics { liveRegion = LiveRegionMode.Polite },
                    style = type.bodyMedium, color = colors.negative)
                LazyColumn(Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth().weight(1f), contentPadding = PaddingValues(space.l)) {
                    item(key = "summary") {
                        Column(Modifier.padding(bottom = space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                            Text(run.goal, style = type.titleMedium, color = colors.text)
                            DeskHint(uiResources.getString(R.string.fleet_lead_review_into, review.files.size, review.branch, review.from, review.to))
                            if (review.moved) DeskHint(uiResources.getString(R.string.fleet_lead_review_moved))
                            DeskHint(uiResources.getString(R.string.fleet_lead_review_help))
                        }
                    }
                    review.files.forEachIndexed { file, shown ->
                        val patch = patches[file]
                        item(key = "file-$file") {
                            Column(Modifier.fillMaxWidth().padding(vertical = space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                HorizontalDivider(color = colors.line)
                                DeskHeading(shown.path)
                                if (patch == null) Text(uiResources.getString(R.string.fleet_lead_review_hidden), style = type.bodyMedium, color = colors.warning)
                                else if (patch.added || patch.removed) DeskHint(uiResources.getString(
                                    if (patch.added) R.string.fleet_lead_review_added else R.string.fleet_lead_review_removed))
                                if (place == file to null) box(file, null)
                                else OrbitButton(uiResources.getString(R.string.fleet_lead_comment), { pick(file, null) }, enabled = ready, style = OrbitButtonStyle.Secondary)
                            }
                        }
                        if (patch != null) items(patch.lines.size, key = { "$file-$it" }) { index ->
                            val line = patch.lines[index]
                            DeskLeadLine(line, ready) { pick(file, line.line) }
                            if (line.line != null && place == file to line.line) box(file, line.line)
                        }
                    }
                    item(key = "decide") {
                        Column(Modifier.fillMaxWidth().padding(top = space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
                            HorizontalDivider(color = colors.line)
                            if (review.tested == "passed" && review.touched.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                Text(uiResources.getString(R.string.fleet_lead_review_touched), style = type.bodyMedium, color = colors.warning)
                                review.touched.forEach { DeskHint(it) }
                            }
                            if (review.review != null) {
                                DeskHint(uiResources.getString(if (review.tested == "passed") R.string.fleet_lead_review_passed else R.string.fleet_lead_review_untested))
                                // A comment that is still open contradicts an approval.
                                OrbitButton(uiResources.getString(R.string.fleet_lead_review_approve), { confirming = true }, enabled = ready && place == null, leadingIcon = OrbitIcons.Check)
                            } else Text(uiResources.getString(if (review.tested == "needed" && !review.partial) R.string.fleet_lead_review_needed else R.string.fleet_lead_review_pc),
                                style = type.bodyMedium, color = colors.warning)
                            DeskLeadBack(run, session, ready, back, sendBack)
                        }
                    }
                }
            }
        }
        if (confirming) OrbitDialog(
            title = uiResources.getString(R.string.fleet_lead_review_confirm, review.branch),
            onDismiss = { confirming = false },
            confirm = OrbitDialogAction(uiResources.getString(R.string.fleet_lead_review_apply), enabled = ready) { confirming = false; approve() },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { confirming = false }
        ) {
            Text(uiResources.getString(R.string.fleet_lead_review_confirm_help))
        }
    }
}

/** Tapping a line of the new file starts a comment there. The file's own button does the same for the whole file. */
@Composable
private fun DeskLeadLine(line: DeskPatchLine, ready: Boolean, pick: () -> Unit) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val color = when (line.kind) {
        '+' -> colors.positive
        '-' -> colors.negative
        '@' -> colors.accent
        '\\' -> colors.muted
        else -> colors.text
    }
    val tint = if (line.kind == '+' || line.kind == '-') color.copy(alpha = 0.09f) else Color.Transparent
    Row(Modifier.fillMaxWidth().background(colors.code).background(tint)
        .then(if (line.line == null) Modifier else Modifier.clickable(ready, uiResources.getString(R.string.fleet_lead_comment_line, line.line), onClick = pick))
        .padding(horizontal = OrbitTheme.space.s)) {
        if (line.kind != '@') Text(line.line?.toString().orEmpty(), Modifier.widthIn(min = 40.dp), style = OrbitCodeStyle, color = colors.muted)
        Text(line.text, Modifier.weight(1f), style = OrbitCodeStyle, color = color)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeskLeadComment(
    session: Any, target: Any, line: Int?, note: String, ready: Boolean, change: (String) -> Unit, cancel: () -> Unit, send: () -> Unit
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    Column(Modifier.fillMaxWidth().padding(vertical = space.s), verticalArrangement = Arrangement.spacedBy(space.s)) {
        if (line != null) Text(uiResources.getString(R.string.fleet_lead_comment_line, line), style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.accent)
        DeskDraftField(session, DeskDraft.LeadComment, target, note, ready, change)
        DeskHint(uiResources.getString(R.string.fleet_lead_comment_help))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s), verticalArrangement = Arrangement.spacedBy(space.s)) {
            OrbitButton(uiResources.getString(R.string.saved_prompts_cancel), cancel, style = OrbitButtonStyle.Secondary)
            OrbitButton(uiResources.getString(R.string.fleet_lead_comment_send), send, enabled = ready && note.isNotBlank())
        }
    }
}

private class DeskLeadBackDraft {
    var open by mutableStateOf(false)
    var task by mutableStateOf<Int?>(null)
    var note by mutableStateOf("")
    var output by mutableStateOf(true)
}

/** Sends one finished task back to a worker, with what should change. */
@Composable
private fun DeskLeadBack(run: DeskLeadRun, session: Any, ready: Boolean, draft: DeskLeadBackDraft, send: (DeskLeadTask, String, Boolean) -> Unit) {
    val tasks = run.changeable
    val task = tasks.find { it.number == draft.task } ?: tasks.firstOrNull() ?: return
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val failed = run.check == "failed"
    if (!draft.open) {
        OrbitButton(uiResources.getString(R.string.fleet_lead_back), { draft.open = true }, enabled = ready, style = OrbitButtonStyle.Secondary)
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.s)) {
        DeskHeading(uiResources.getString(R.string.fleet_lead_back))
        DeskHint(uiResources.getString(R.string.fleet_lead_back_help))
        Box {
            var choosing by remember { mutableStateOf(false) }
            OrbitButton(uiResources.getString(R.string.fleet_lead_task, task.number, task.name), { choosing = true }, enabled = ready && tasks.size > 1, style = OrbitButtonStyle.Secondary)
            OrbitMenu(choosing, { choosing = false }) {
                tasks.forEach { item ->
                    OrbitMenuItem({ Text(uiResources.getString(R.string.fleet_lead_task, item.number, item.name)) }, { choosing = false; draft.task = item.number },
                        trailingIcon = if (item.number == task.number) ({ Icon(OrbitIcons.Check, null) }) else null, enabled = ready)
                }
            }
        }
        DeskDraftField(session, DeskDraft.LeadBack, run.id to task.number, draft.note, ready) { draft.note = it }
        if (failed) Row(Modifier.fillMaxWidth().heightIn(min = space.touch).toggleable(draft.output, ready, Role.Checkbox) { draft.output = it },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
            Checkbox(draft.output, null, enabled = ready)
            Text(uiResources.getString(R.string.fleet_lead_back_output), Modifier.weight(1f), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
        }
        OrbitButton(uiResources.getString(R.string.fleet_lead_back_send), { send(task, draft.note, failed && draft.output) }, enabled = ready && draft.note.isNotBlank())
    }
}
