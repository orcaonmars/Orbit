package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.components.OrbitNote
import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.OrbitMenu
import com.hydrogen.ai.ui.OrbitMenuItem
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Date
import java.util.Locale

private val phaseText = mapOf(
    "planning" to R.string.fleet_lead_phase_planning, "plan-review" to R.string.fleet_lead_phase_plan_review,
    "running" to R.string.fleet_lead_phase_running, "interrupted" to R.string.fleet_lead_phase_interrupted,
    "ready" to R.string.fleet_lead_phase_ready, "failed" to R.string.fleet_lead_phase_failed,
    "stopped" to R.string.fleet_lead_phase_stopped, "applied" to R.string.fleet_lead_phase_applied
)
private val stateText = mapOf(
    "waiting" to R.string.fleet_lead_task_waiting, "running" to R.string.fleet_lead_task_running,
    "reviewing" to R.string.fleet_lead_task_reviewing, "done" to R.string.fleet_lead_task_done,
    "unchanged" to R.string.fleet_lead_task_unchanged, "failed" to R.string.fleet_lead_task_failed,
    "skipped" to R.string.fleet_lead_task_skipped, "asking" to R.string.fleet_lead_task_asking,
    "capped" to R.string.fleet_lead_task_capped, "entered" to R.string.fleet_lead_task_entered
)
private val checkText = mapOf(
    "running" to R.string.fleet_lead_check_running, "passed" to R.string.fleet_lead_check_passed,
    "failed" to R.string.fleet_lead_check_failed, "stopped" to R.string.fleet_lead_check_stopped
)
private val roleText = mapOf(
    "scout" to R.string.fleet_lead_role_scout, "build" to R.string.fleet_lead_role_build, "test" to R.string.fleet_lead_role_test
)
private val effortText = mapOf(
    "low" to R.string.fleet_lead_effort_low, "medium" to R.string.fleet_lead_effort_medium, "high" to R.string.fleet_lead_effort_high
)
private val actorText = mapOf(
    "owner" to R.string.fleet_lead_by_owner, "phone" to R.string.fleet_lead_by_phone,
    "lead" to R.string.fleet_lead_by_lead, "orbit" to R.string.fleet_lead_by_orbit
)
private val decisionText = mapOf(
    "goal-set" to R.string.fleet_lead_log_goal_set, "plan-drafted" to R.string.fleet_lead_log_plan_drafted,
    "plan-changes" to R.string.fleet_lead_log_plan_changes, "plan-approved" to R.string.fleet_lead_log_plan_approved,
    "plan-declined" to R.string.fleet_lead_log_plan_declined, "worker-started" to R.string.fleet_lead_log_worker_started,
    "worker-failed" to R.string.fleet_lead_log_worker_failed, "worker-retry" to R.string.fleet_lead_log_worker_retry,
    "result-accepted" to R.string.fleet_lead_log_result_accepted, "result-rejected" to R.string.fleet_lead_log_result_rejected,
    "result-unreviewed" to R.string.fleet_lead_log_result_unreviewed, "conflict" to R.string.fleet_lead_log_conflict,
    "edit-approved" to R.string.fleet_lead_log_edit_approved, "question-answered" to R.string.fleet_lead_log_question_answered,
    "task-skipped" to R.string.fleet_lead_log_task_skipped, "interrupted" to R.string.fleet_lead_log_interrupted,
    "continued" to R.string.fleet_lead_log_continued, "stopped" to R.string.fleet_lead_log_stopped,
    "budget-stop" to R.string.fleet_lead_log_budget_stop, "candidate-ready" to R.string.fleet_lead_log_candidate_ready,
    "run-failed" to R.string.fleet_lead_log_run_failed, "applied" to R.string.fleet_lead_log_applied,
    "autonomy-off" to R.string.fleet_lead_log_autonomy_off, "model-changed" to R.string.fleet_lead_log_model_changed,
    "model-raised" to R.string.fleet_lead_log_model_raised, "model-asked" to R.string.fleet_lead_log_model_asked,
    "raise-declined" to R.string.fleet_lead_log_raise_declined, "cap-asked" to R.string.fleet_lead_log_cap_asked,
    "cap-raised" to R.string.fleet_lead_log_cap_raised, "task-stopped" to R.string.fleet_lead_log_task_stopped,
    "checks-started" to R.string.fleet_lead_log_checks_started, "checks-passed" to R.string.fleet_lead_log_checks_passed,
    "checks-failed" to R.string.fleet_lead_log_checks_failed, "checks-off" to R.string.fleet_lead_log_checks_off,
    "race-set" to R.string.fleet_lead_log_race_set, "race-off" to R.string.fleet_lead_log_race_off,
    "race-entered" to R.string.fleet_lead_log_race_entered, "race-kept" to R.string.fleet_lead_log_race_kept,
    "fix-started" to R.string.fleet_lead_log_fix_started, "sent-back" to R.string.fleet_lead_log_sent_back,
    "no-changes" to R.string.fleet_lead_log_no_changes, "undone" to R.string.fleet_lead_log_undone,
    "whole-accepted" to R.string.fleet_lead_log_whole_accepted, "whole-rejected" to R.string.fleet_lead_log_whole_rejected,
    "whole-unreviewed" to R.string.fleet_lead_log_whole_unreviewed, "steered" to R.string.fleet_lead_log_steered,
    "tried-again" to R.string.fleet_lead_log_tried_again, "updated" to R.string.fleet_lead_log_updated
)

/** A word from a newer PC is shown as it came. */
private fun Resources.word(known: Map<String, Int>, value: String) = known[value]?.let { getString(it) } ?: value
private fun dollars(value: Double) = String.format(Locale.US, "%.2f", value)
/** For an amount that is a limit, so rounding never makes it look smaller. */
private fun dollarsUp(value: Double) = BigDecimal.valueOf(value).setScale(2, RoundingMode.CEILING).toPlainString()
private fun dollars(micros: Long) = dollars(micros / 1_000_000.0)

/** Every digit of an amount the owner is about to allow, so the button never shows less than it sends. */
internal fun exactDollars(micros: Long) = BigDecimal.valueOf(micros, 6).stripTrailingZeros().let { if (it.scale() < 2) it.setScale(2) else it }.toPlainString()

/** The lead's plan and progress. Nothing here starts a run or changes Full autonomy. [review] opens the finished changes. */
@Composable
internal fun DeskLeadCard(
    run: DeskLeadRun, session: Any, ready: Boolean, assign: (DeskLeadTask, Int?) -> Unit = { _, _ -> },
    allow: (DeskLeadTask, DeskLeadRaise) -> Unit = { _, _ -> }, review: () -> Unit = {},
    guide: ((DeskLeadTask?, String, () -> Unit) -> Unit)? = null, retry: ((String, () -> Unit) -> Unit)? = null, update: (() -> Unit)? = null, act: (DeskLeadAction, String, () -> Unit) -> Unit
) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val type = OrbitTheme.type
    val reviewing = run.phase == "plan-review"
    DeskCard(highlight = reviewing || run.phase == "interrupted") {
        Text(uiResources.getString(R.string.fleet_lead_title), style = type.labelMedium, color = colors.accent)
        if (run.full) {
            Text(uiResources.getString(R.string.fleet_lead_full),
                Modifier.background(colors.negative.copy(alpha = 0.12f), OrbitTheme.shapes.m).padding(horizontal = space.s, vertical = space.xs),
                style = type.labelMedium, color = colors.negative)
            DeskHint(uiResources.getString(R.string.fleet_lead_full_help))
        }
        DeskHeading(run.goal)
        Text(if (run.canReview) uiResources.getString(R.string.fleet_lead_phase_ready_here) else uiResources.word(phaseText, run.phase),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = type.bodyLarge, color = colors.text)
        if (run.shownProblem.isNotBlank()) OrbitProblem(run.shownProblem)
        if (reviewing && run.shot.isNotBlank()) {
            Text(uiResources.getString(R.string.fleet_lead_shot), style = type.titleSmall, color = colors.text)
            DeskHint(run.shot)
        }
        DeskHint(uiResources.getString(R.string.fleet_lead_project, run.folder))
        DeskHint(uiResources.getString(R.string.fleet_lead_model, run.provider, run.model))
        val spent = run.spentUsd ?: 0.0
        if (run.programs) OrbitProblem(uiResources.getString(R.string.fleet_program_plan_warning), warning = true)
        if (!run.programs || run.capUsd != null) DeskHint(when {
            run.capUsd == null -> uiResources.getString(R.string.fleet_lead_free)
            run.unknownUsd == null -> uiResources.getString(R.string.fleet_lead_spent, dollars(spent), dollars(run.capUsd))
            run.unknownUsd > 0 -> uiResources.getString(R.string.fleet_lead_spent_unknown, dollarsUp(spent), dollars(run.capUsd), dollarsUp(run.unknownUsd))
            spent > 0 -> uiResources.getString(R.string.fleet_lead_spent_open, dollarsUp(spent), dollars(run.capUsd))
            else -> uiResources.getString(R.string.fleet_lead_open, dollars(run.capUsd))
        })
        DeskHint(uiResources.getString(R.string.fleet_lead_limits, run.parallel, run.turns, run.minutes))
        DeskHint(uiResources.getString(R.string.fleet_lead_commit, run.commit))
        run.tasks.forEach { task ->
            HorizontalDivider(color = colors.line)
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(space.xs)) {
                Text(uiResources.getString(R.string.fleet_lead_task, task.number, task.name), style = type.titleSmall, color = colors.text)
                DeskHint(uiResources.getString(R.string.fleet_lead_task_folder, task.scope))
                if (task.after.isNotEmpty()) DeskHint(uiResources.getString(R.string.fleet_lead_task_after, task.after.joinToString(", ")))
                if (!reviewing) {
                    val state = uiResources.word(stateText, task.state)
                    Text(if (task.attempt > 1) uiResources.getString(R.string.fleet_lead_task_attempt, state, task.attempt) else state,
                        style = type.bodyMedium, color = colors.text)
                }
            }
            if (task.program != null) {
                DeskHint(uiResources.getString(R.string.fleet_program_plan_worker, task.program))
                if (task.why.isNotBlank()) DeskHint(task.why)
            } else DeskLeadPick(run, task, ready, assign, allow)
            task.done.forEach { DeskHint(uiResources.getString(R.string.fleet_program_plan_done, it)) }
        }
        if (run.tasks.isNotEmpty()) HorizontalDivider(color = colors.line)
        if (run.branch.isNotBlank()) DeskHint(uiResources.getString(R.string.fleet_lead_branch, run.branch))
        checkText[run.check]?.takeIf { run.phase == "ready" }?.let { DeskHint(uiResources.getString(it)) }
        if (run.notes.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(uiResources.getString(R.string.fleet_lead_notes), style = type.labelMedium, color = colors.muted)
            run.notes.forEach { DeskHint(if (it.task == null) it.text else uiResources.getString(R.string.fleet_lead_task, it.task, it.text)) }
        }
        if (run.canReview && run.clash.isNotEmpty() && update != null) {
            OrbitProblem(uiResources.getString(R.string.fleet_lead_clash), warning = true)
            run.clash.forEach { DeskHint(it) }
            DeskHint(uiResources.getString(R.string.fleet_lead_clash_help))
            OrbitButton(uiResources.getString(R.string.fleet_lead_update), update, enabled = ready)
        }
        if (run.canReview) OrbitButton(uiResources.getString(R.string.fleet_lead_review_open), review, enabled = ready,
            style = if (run.clash.isNotEmpty() && update != null) OrbitButtonStyle.Secondary else OrbitButtonStyle.Primary)
        if (guide != null && run.guidable.isNotEmpty()) key(session, run.id) { DeskLeadGuide(run, session, ready, guide) }
        if (retry != null && run.canRetry) key(session, run.id) { DeskLeadRetry(run, session, ready, retry) }
        if (reviewing) {
            // Any listed model can still be given a task or a check later, so every provider on the list counts.
            val readers = (listOf(run.provider to runsOnPc(run.provider, run.model)) + run.models.map { it.provider to it.onPc }).distinct()
            readers.forEach { (provider, local) ->
                DeskHint(uiResources.getString(if (local) R.string.fleet_lead_shared_local else R.string.fleet_lead_shared, provider))
            }
            OrbitNote(uiResources.getString(R.string.fleet_lead_edits), uiResources.getString(R.string.fleet_lead_edits_details), style = OrbitTheme.type.bodyMedium)
            if (!run.programs && run.capUsd != null) DeskHint(uiResources.getString(R.string.fleet_lead_cap_help))
        }
        if (run.reviewOnPc) OrbitProblem(uiResources.getString(R.string.fleet_lead_pc_only), warning = true)
        // A new plan starts with an empty note, never the one written about the previous plan.
        key(session, run.id, run.revision) {
            var note by remember { mutableStateOf("") }
            if (DeskLeadAction.Decline in run.actions) {
                DeskDraftField(session, DeskDraft.LeadNote, run.id to run.revision, note, ready) { note = it }
            }
            val gap = Arrangement.spacedBy(space.s)
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                run.actions.forEach { action ->
                    when (action) {
                        // Written changes and an approval contradict each other, so only one of them is offered.
                        DeskLeadAction.Approve -> OrbitButton(uiResources.getString(if (run.programs) R.string.fleet_program_plan_approve else R.string.fleet_lead_approve), { act(action, "") {} },
                            enabled = ready && note.isBlank(), leadingIcon = OrbitIcons.Check)
                        DeskLeadAction.Decline -> OrbitButton(
                            uiResources.getString(if (note.isBlank()) R.string.fleet_lead_decline else R.string.fleet_lead_replan),
                            { act(action, note) { note = "" } }, enabled = ready, style = OrbitButtonStyle.Secondary)
                        DeskLeadAction.Continue -> OrbitButton(uiResources.getString(R.string.fleet_lead_continue), { act(action, "") {} },
                            enabled = ready, leadingIcon = OrbitIcons.Play)
                        DeskLeadAction.Stop -> OrbitButton(uiResources.getString(R.string.fleet_lead_stop), { act(action, "") {} },
                            enabled = ready, style = OrbitButtonStyle.Danger, leadingIcon = OrbitIcons.Stop)
                    }
                }
            }
        }
        if (run.log.isNotEmpty()) DeskLeadLog(run)
    }
}

/** Guidance for all unfinished work or one task. It asks no model by itself. */
@Composable
private fun DeskLeadGuide(run: DeskLeadRun, session: Any, ready: Boolean, send: (DeskLeadTask?, String, () -> Unit) -> Unit) {
    val uiResources = LocalResources.current
    var open by remember { mutableStateOf(false) }
    var number by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf("") }
    if (!open) {
        OrbitButton(uiResources.getString(R.string.fleet_lead_guide), { open = true }, enabled = ready, style = OrbitButtonStyle.Secondary)
        return
    }
    val task = run.guidable.find { it.number == number }
    // The chosen task can finish while the owner writes. Its note never goes to the others instead.
    val gone = number != null && task == null
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        DeskHeading(uiResources.getString(R.string.fleet_lead_guide))
        DeskHint(uiResources.getString(R.string.fleet_lead_guide_help))
        Box {
            var choosing by remember { mutableStateOf(false) }
            OrbitButton(when {
                gone -> uiResources.getString(R.string.fleet_lead_guide_gone)
                task == null -> uiResources.getString(R.string.fleet_lead_guide_all)
                else -> uiResources.getString(R.string.fleet_lead_task, task.number, task.name)
            }, { choosing = true }, enabled = ready, style = OrbitButtonStyle.Secondary)
            OrbitMenu(choosing, { choosing = false }) {
                (listOf(null) + run.guidable).forEach { item ->
                    OrbitMenuItem({ Text(if (item == null) uiResources.getString(R.string.fleet_lead_guide_all) else uiResources.getString(R.string.fleet_lead_task, item.number, item.name)) },
                        { choosing = false; number = item?.number },
                        trailingIcon = if (item?.number == number) ({ Icon(OrbitIcons.Check, null) }) else null, enabled = ready)
                }
            }
        }
        DeskDraftField(session, DeskDraft.LeadGuide, run.id to number, note, ready) { note = it }
        OrbitButton(uiResources.getString(R.string.fleet_lead_guide_send), { send(task, note) { note = ""; open = false; number = null } }, enabled = ready && !gone && note.isNotBlank())
    }
}

/** Another try for what a run that ended left open. */
@Composable
private fun DeskLeadRetry(run: DeskLeadRun, session: Any, ready: Boolean, send: (String, () -> Unit) -> Unit) {
    val uiResources = LocalResources.current
    var note by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        DeskHint(uiResources.getString(if (run.planless) R.string.fleet_lead_retry_plan_help else R.string.fleet_lead_retry_help))
        DeskDraftField(session, DeskDraft.LeadRetry, run.id, note, ready) { note = it }
        OrbitButton(uiResources.getString(R.string.fleet_lead_retry), { send(note) { note = "" } }, enabled = ready, style = OrbitButtonStyle.Secondary)
    }
}

/** Which model does this task, why and at what rough cost. The choice stays open until the work is finished. */
@Composable
private fun DeskLeadPick(
    run: DeskLeadRun, task: DeskLeadTask, ready: Boolean, assign: (DeskLeadTask, Int?) -> Unit, allow: (DeskLeadTask, DeskLeadRaise) -> Unit
) {
    val use = run.models.getOrNull(task.model ?: return) ?: return
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val name = { item: DeskLeadModel ->
        if (item.effort.isBlank()) item.model else uiResources.getString(R.string.fleet_lead_model_effort, item.model, uiResources.word(effortText, item.effort))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
        DeskHint(uiResources.getString(R.string.fleet_lead_role_model, uiResources.word(roleText, task.role), use.provider, name(use)))
        DeskHint(when {
            use.free && use.onPc -> uiResources.getString(R.string.fleet_lead_cost_free)
            use.free || task.estimateUsd == null -> uiResources.getString(R.string.fleet_lead_cost_unknown)
            else -> uiResources.getString(R.string.fleet_lead_cost_range, dollars(task.estimateUsd.first), dollars(task.estimateUsd.second))
        })
        if (task.why.isNotBlank()) DeskHint(task.why)
        task.switching?.let { DeskHint(uiResources.getString(R.string.fleet_lead_switching, name(run.models[it]))) }
        val capped = task.capped
        if (capped != null && task.atCap && run.canLeaveOut(task)) {
            val raise = run.raiseFor(task)
            OrbitProblem(if (capped.capMicros > 0) uiResources.getString(R.string.fleet_lead_capped, dollars(capped.spentMicros), dollars(capped.capMicros)) else uiResources.getString(R.string.fleet_lead_capped_start), warning = true)
            if (raise == null) DeskHint(uiResources.getString(R.string.fleet_lead_capped_most))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s), verticalArrangement = Arrangement.spacedBy(space.s)) {
                if (raise != null) OrbitButton(
                    if (raise.runCapMicros == null) uiResources.getString(R.string.fleet_lead_capped_add, exactDollars(raise.addMicros))
                    else uiResources.getString(R.string.fleet_lead_capped_add_run, exactDollars(raise.addMicros), exactDollars(raise.runCapMicros)),
                    { allow(task, raise) }, enabled = ready)
                OrbitButton(uiResources.getString(R.string.fleet_lead_raise_leave), { assign(task, null) }, enabled = ready, style = OrbitButtonStyle.Secondary)
            }
        }
        if (!run.canAssign(task)) return@Column
        if (task.asking) {
            val stronger = checkNotNull(task.raise)
            val leaving = run.leavingPc(task)
            OrbitProblem(if (leaving == null) uiResources.getString(R.string.fleet_lead_raise, name(run.models[stronger])) else uiResources.getString(if (leaving.hosted) R.string.fleet_lead_raise_hosted else R.string.fleet_lead_raise_unknown, name(leaving), leaving.provider), warning = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s), verticalArrangement = Arrangement.spacedBy(space.s)) {
                OrbitButton(uiResources.getString(R.string.fleet_lead_raise_use, name(run.models[stronger])), { assign(task, stronger) }, enabled = ready)
                OrbitButton(uiResources.getString(R.string.fleet_lead_raise_leave), { assign(task, null) }, enabled = ready, style = OrbitButtonStyle.Secondary)
            }
        } else Box {
            var open by remember(run.id, task.number) { mutableStateOf(false) }
            OrbitButton(uiResources.getString(R.string.fleet_lead_change_model, task.number), { open = true }, enabled = ready, style = OrbitButtonStyle.Secondary)
            OrbitMenu(open, { open = false }) {
                val chosen = task.switching ?: task.model
                run.models.forEachIndexed { index, item ->
                    OrbitMenuItem({ Text(uiResources.getString(R.string.fleet_lead_model, item.provider, name(item))) }, {
                        open = false
                        if (index != chosen) assign(task, index)
                    }, trailingIcon = if (index == chosen) ({ Icon(OrbitIcons.Check, uiResources.getString(R.string.fleet_lead_model_current)) }) else null, enabled = ready)
                }
            }
        }
    }
}

@Composable
private fun DeskLeadLog(run: DeskLeadRun) {
    val uiResources = LocalResources.current
    val time = DateFormat.getTimeFormat(LocalContext.current)
    var open by remember(run.id) { mutableStateOf(false) }
    TextButton({ open = !open }) {
        Text(if (open) uiResources.getString(R.string.fleet_lead_log_hide) else uiResources.getString(R.string.fleet_lead_log_show, run.log.size))
    }
    if (open) run.log.asReversed().forEach { entry ->
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.Start) {
            Text(time.format(Date(entry.at)), style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.muted)
            val who = uiResources.word(actorText, entry.by)
            val what = uiResources.word(decisionText, entry.kind)
            Text(if (entry.task == null) uiResources.getString(R.string.fleet_lead_log_row, who, what)
                else uiResources.getString(R.string.fleet_lead_log_row_task, who, what, entry.task), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
            if (entry.detail.isNotBlank()) DeskHint(entry.detail)
        }
    }
}
