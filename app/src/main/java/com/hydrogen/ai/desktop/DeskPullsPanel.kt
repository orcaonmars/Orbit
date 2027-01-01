package com.hydrogen.ai.desktop

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

private fun Resources.pullStep(step: String) = getString(when (step) {
    "waiting" -> R.string.pc_pulls_step_waiting
    "checks" -> R.string.pc_pulls_step_checks
    "fixing" -> R.string.pc_pulls_step_fixing
    "review" -> R.string.pc_pulls_step_review
    "pushing" -> R.string.pc_pulls_step_pushing
    "asking" -> R.string.pc_pulls_step_asking
    "merging" -> R.string.pc_pulls_step_merging
    "confirming" -> R.string.pc_pulls_step_confirming
    "merged" -> R.string.pc_pulls_step_merged
    "passed" -> R.string.pc_pulls_step_passed
    else -> R.string.pc_pulls_step_other
})

/** One piece of work on the PC. Starting, stopping and changing it stays there. */
@Composable
internal fun DeskPullCard(work: DeskPullWork, mayAllow: Boolean, ready: Boolean, open: () -> Unit) {
    val uiResources = LocalResources.current
    DeskCard(highlight = work.asks != null) {
        Text(uiResources.getString(R.string.pc_pulls_place, work.folder, work.repo), style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.muted)
        DeskHeading(uiResources.getString(R.string.pc_pulls_item, work.current.number, work.current.title))
        if (work.items.size > 1) DeskHint(uiResources.getString(R.string.pc_pulls_list, work.at + 1, work.items.size))
        Text(if (work.state == "stopped") uiResources.getString(R.string.pc_pulls_stopped) else uiResources.pullStep(work.current.step),
            style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
        if (work.attempt != null && work.attempts != null) DeskHint(uiResources.getString(R.string.pc_pulls_attempt, work.attempt, work.attempts))
        if (work.problem != null) OrbitProblem(work.problem, warning = true)
        if (work.asks != null) {
            if (mayAllow) OrbitButton(uiResources.getString(if (work.asks == DeskPullAsk.Push) R.string.pc_pulls_open_push else R.string.pc_pulls_open_merge),
                open, Modifier.fillMaxWidth(), OrbitButtonStyle.Secondary, enabled = ready)
            else DeskHint(uiResources.getString(R.string.pc_pulls_off))
        }
    }
}

/** The whole question. Back only closes the page: the work keeps waiting on the PC. */
@Composable
internal fun DeskPullPanel(review: DeskPullReview, ready: Boolean, problem: String?, dismiss: () -> Unit, allow: () -> Unit) {
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) { DeskPullPage(review, ready, problem, dismiss, allow) }
    }
}

@Composable
internal fun DeskPullPage(review: DeskPullReview, ready: Boolean, problem: String?, dismiss: () -> Unit, allow: () -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val colors = OrbitTheme.colors
    val push = review.ask == DeskPullAsk.Push
    val patches = remember(review) { review.files.map { file -> file.patch?.let(::deskPatch) } }
    var confirming by remember(review) { mutableStateOf(false) }
    val wide = Modifier.widthIn(max = OrbitTheme.width.chat).fillMaxWidth()
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(wide.padding(horizontal = space.s), verticalAlignment = Alignment.CenterVertically) {
            OrbitIconButton(OrbitIcons.ArrowBack, uiResources.getString(R.string.desk_decide_later), dismiss)
            DeskHeading(uiResources.getString(if (push) R.string.pc_pulls_open_push else R.string.pc_pulls_open_merge))
        }
        if (problem != null) OrbitProblem(deskProblemCopy(uiResources, problem), wide.padding(horizontal = space.l, vertical = space.s))
        LazyColumn(wide.weight(1f), contentPadding = PaddingValues(space.l)) {
            item(key = "summary") {
                Column(Modifier.padding(bottom = space.m), verticalArrangement = Arrangement.spacedBy(space.s)) {
                    Text(uiResources.getString(R.string.pc_pulls_item, review.number, review.title), style = type.titleMedium, color = colors.text)
                    DeskHint(review.repo)
                    if (push) DeskHint(uiResources.getString(R.string.pc_pulls_push_into, review.files.size, review.branch, review.from, review.commit))
                    else {
                        DeskHint(uiResources.getString(R.string.pc_pulls_merge_into, review.branch, review.base, review.commit))
                        pullMethod(review.method)?.let { DeskHint(uiResources.getString(it)) }
                        if (review.checks == "passed") DeskHint(uiResources.getString(R.string.pc_pulls_step_passed))
                        if (review.checks == "none") OrbitProblem(uiResources.getString(R.string.pc_pulls_no_checks), warning = true)
                        if (review.deletes) OrbitProblem(uiResources.getString(R.string.pc_pulls_deletes, review.branch), warning = true)
                    }
                    if (review.conflicts.isNotEmpty()) {
                        Text(uiResources.getString(R.string.pc_pulls_conflicts, review.base), style = type.bodyMedium, color = colors.text)
                        review.conflicts.forEach { DeskHint(it) }
                    }
                    if (review.touched.isNotEmpty()) {
                        OrbitProblem(uiResources.getString(R.string.pc_pulls_touched), warning = true)
                        review.touched.forEach { DeskHint(it) }
                    }
                }
            }
            review.files.forEachIndexed { file, shown ->
                val patch = patches[file]
                item(key = "file-$file") {
                    Column(Modifier.fillMaxWidth().padding(vertical = space.m), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                        HorizontalDivider(color = colors.line)
                        DeskHeading(shown.path)
                        if (patch == null) OrbitProblem(uiResources.getString(R.string.fleet_lead_review_hidden), warning = true)
                        else if (patch.added || patch.removed) DeskHint(uiResources.getString(
                            if (patch.added) R.string.fleet_lead_review_added else R.string.fleet_lead_review_removed))
                    }
                }
                if (patch != null) items(patch.lines.size, key = { "$file-$it" }) { DeskPatchRow(patch.lines[it]) }
            }
            item(key = "decide") {
                Column(Modifier.fillMaxWidth().padding(top = space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
                    HorizontalDivider(color = colors.line)
                    if (review.review == null) OrbitProblem(uiResources.getString(R.string.pc_pulls_on_pc), warning = true)
                    else OrbitButton(uiResources.getString(if (push) R.string.pc_pulls_push else R.string.pc_pulls_merge), { confirming = true },
                        Modifier.fillMaxWidth(), enabled = ready)
                }
            }
        }
    }
    if (confirming && review.review != null) OrbitDialog(
        title = if (push) uiResources.getString(R.string.pc_pulls_push_question, review.branch)
            else uiResources.getString(R.string.pc_pulls_merge_question, review.number, review.base),
        onDismiss = { confirming = false },
        confirm = OrbitDialogAction(uiResources.getString(if (push) R.string.pc_pulls_push_now else R.string.pc_pulls_merge_now), enabled = ready) { confirming = false; allow() },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { confirming = false }
    ) {
        Text(uiResources.getString(if (push) R.string.pc_pulls_push_help else R.string.pc_pulls_merge_help))
    }
}
