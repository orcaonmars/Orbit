package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.theme.RunStage
import com.hydrogen.ai.ui.theme.RunFeedback
import com.hydrogen.ai.ui.components.OrbitFilterChip
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.content.res.Resources
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.theme.OrbitCodeStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.orbitArrival
import com.hydrogen.ai.ui.theme.OrbitTheme

@Composable
internal fun DeskTasks(
    controller: DeskController,
    info: DeskInfo,
    onOpenPcFiles: (() -> Unit)? = null,
    onModelDraft: ((DeskModelDraft) -> Unit)? = null,
    offerFileReview: Boolean = false
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    var folder by remember(info.folders) { mutableStateOf(info.folders.singleOrNull()) }
    val (waiting, rest) = remember(controller.tasks) { controller.tasks.partition { it.pending > 0 } }
    LazyColumn(
        state = rememberTopOnProblem(controller),
        contentPadding = PaddingValues(space.l),
        verticalArrangement = Arrangement.spacedBy(space.m)
    ) {
        item { DeskNavigation(controller) }
        if (waiting.isNotEmpty()) {
            item { DeskHeading(uiResources.getString(R.string.ui_needs_you)) }
            items(waiting, key = { it.id }) { DeskTaskRow(it, controller) }
        }
        startItems(controller, info, uiResources, folder, { folder = it }, onOpenPcFiles, onModelDraft, offerFileReview)
        item { DeskHeading(uiResources.getString(R.string.ui_recent_tasks)) }
        noTasksItem(controller, uiResources)
        items(rest, key = { it.id }) { DeskTaskRow(it, controller) }
        disconnectItem(controller, uiResources)
    }
}

/** The task list beside the open task, or beside the form for a new plan. */
@Composable
internal fun DeskProjects(
    controller: DeskController,
    info: DeskInfo,
    onOpenPcFiles: (() -> Unit)?,
    onModelDraft: ((DeskModelDraft) -> Unit)?,
    offerFileReview: Boolean,
    reviews: DeskTaskReviews? = null
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val open = controller.task
    val chosen = controller.opening ?: open?.summary?.id
    val (waiting, rest) = controller.listedTasks.partition { it.pending > 0 }
    var folder by remember(info.folders) { mutableStateOf(info.folders.singleOrNull()) }
    val row: @Composable (DeskSummary) -> Unit = { item ->
        DeskPaneRow(item.id == chosen, !controller.busy, { controller.open(item.id) }) {
            Text(item.title.ifBlank { uiResources.getString(R.string.ui_untitled_task) }, style = OrbitTheme.type.titleSmall)
            DeskStatus(item)
        }
    }
    DeskPanes(list = {
        LazyColumn(state = rememberTopOnProblem(controller), contentPadding = PaddingValues(space.m), verticalArrangement = Arrangement.spacedBy(space.s)) {
            item { DeskNavigation(controller, tabs = true) }
            item {
                DeskPaneRow(chosen == null, !controller.busy, controller::backToTasks) {
                    Text(uiResources.getString(R.string.ui_start_a_plan), style = OrbitTheme.type.titleSmall)
                }
            }
            if (waiting.isNotEmpty()) item { DeskHeading(uiResources.getString(R.string.ui_needs_you)) }
            items(waiting, key = { it.id }) { row(it) }
            item { DeskHeading(uiResources.getString(R.string.ui_recent_tasks)) }
            noTasksItem(controller, uiResources)
            items(rest, key = { it.id }) { row(it) }
            disconnectItem(controller, uiResources)
        }
    }) {
        when {
            open != null -> DeskTaskPanel(controller, open, navigation = false, reviews = reviews)
            controller.opening != null -> Column(Modifier.padding(space.l)) { DeskLoading(uiResources.getString(R.string.ui_updating_desktop)) }
            else -> LazyColumn(contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
                startItems(controller, info, uiResources, folder, { folder = it }, onOpenPcFiles, onModelDraft, offerFileReview)
            }
        }
    }
}

/** A problem is written at the top of the list, so the list goes there. */
@Composable
private fun rememberTopOnProblem(controller: DeskController): LazyListState {
    val list = rememberLazyListState()
    LaunchedEffect(controller.problem, controller.previousTaskNotListed) {
        if (controller.problem != null || controller.previousTaskNotListed) list.scrollToItem(0)
    }
    return list
}

private fun LazyListScope.noTasksItem(controller: DeskController, uiResources: Resources) {
    if (controller.listedTasks.isEmpty() && controller.problem == null) item {
        if (controller.busy) DeskLoading(uiResources.getString(R.string.ui_getting_projects_from_your_pc))
        else DeskHint(uiResources.getString(R.string.ui_tasks_in_shared_folders_will_appear_here_after_you))
    }
}

private fun LazyListScope.disconnectItem(controller: DeskController, uiResources: Resources) = item {
    DeskHint(uiResources.getString(R.string.ui_tasks_keep_running_on_your_pc_after_you_disconnect))
    TextButton(onClick = controller::disconnect) { Text(uiResources.getString(R.string.ui_disconnect_from_pc)) }
}

/** What can be started from the phone: a plan, a look at shared files, a file link or a model on the PC. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.startItems(
    controller: DeskController,
    info: DeskInfo,
    uiResources: Resources,
    folder: DeskFolder?,
    choose: (DeskFolder) -> Unit,
    onOpenPcFiles: (() -> Unit)?,
    onModelDraft: ((DeskModelDraft) -> Unit)?,
    offerFileReview: Boolean
) {
    item {
        if (info.folders.isEmpty()) {
            DeskCard {
                DeskHeading(uiResources.getString(R.string.ui_share_a_folder_first))
                DeskHint(uiResources.getString(R.string.ui_choose_a_project_in_phone_on_your_pc_then))
            }
        } else {
            DeskHeading(uiResources.getString(R.string.ui_start_a_plan))
            DeskHint(uiResources.getString(R.string.ui_pick_a_shared_folder_your_pc_will_propose_a))
            if (info.folders.size <= 8) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
                    info.folders.forEach { item ->
                        OrbitFilterChip(
                            selected = item == folder, onClick = { choose(item) }, enabled = !controller.busy,
                            label = { Text(item.name) }
                        )
                    }
                }
            } else {
                DeskFolderPicker(info.folders, folder, !controller.busy, choose)
            }
            DeskPrompt(controller, DeskDraft.Plan, folder?.id, "Create plan") {
                folder?.let { controller.startTask(it.id) }
            }
        }
    }
    if (offerFileReview && info.fileReview && controller.fileViewAllowed) item {
        DeskCard {
            DeskHeading(uiResources.getString(R.string.ui_shared_files))
            if (info.folders.any { it.browse }) {
                DeskHint(uiResources.getString(R.string.ui_ask_this_pc_for_a_folder_list_or_a))
                OrbitButton(uiResources.getString(R.string.ui_browse_shared_files), { controller.openFiles(info) },
                    Modifier.fillMaxWidth(), enabled = !controller.busy, leadingIcon = OrbitIcons.Folder)
            } else {
                DeskHint(uiResources.getString(R.string.ui_share_a_folder_in_phone_on_your_pc_then))
            }
        }
    }
    if (onOpenPcFiles != null) item {
        DeskFileLink(onOpenPcFiles, hasDesktopFiles = offerFileReview && info.fileReview)
    }
    if (onModelDraft != null) item {
        DeskModelServers(controller.connectedHost(info), pairedModels = info.pcModels) { draft ->
            // A reconnect or revocation between display and tap invalidates the choice.
            if (controller.connectedHost(info) == draft.host) onModelDraft(draft)
        }
    }
}

@Composable
private fun DeskTaskRow(item: DeskSummary, controller: DeskController) {
    val space = OrbitTheme.space
    Surface(
        onClick = { controller.open(item.id) }, enabled = !controller.busy,
        shape = OrbitTheme.shapes.l, color = OrbitTheme.colors.surface
    ) {
        Row(
            Modifier.fillMaxWidth().padding(space.l), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(space.s)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                Text(item.title.ifBlank { "Untitled task" }, style = OrbitTheme.type.titleMedium)
                DeskStatus(item)
            }
            Icon(OrbitIcons.ChevronRight, null, tint = OrbitTheme.colors.muted)
        }
    }
}

@Composable
private fun DeskFolderPicker(folders: List<DeskFolder>, selected: DeskFolder?, enabled: Boolean, choose: (DeskFolder) -> Unit) {
    val uiResources = LocalResources.current
    var picking by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }, enabled = enabled, shape = OrbitButtonShape) {
        Text(selected?.name ?: uiResources.getString(R.string.ui_select_a_folder))
    }
    if (picking) OrbitDialog(
        title = uiResources.getString(R.string.ui_select_a_folder),
        onDismiss = { picking = false },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { picking = false },
        scrolls = false
    ) {
        LazyColumn {
            items(folders, key = { it.id }) {
                TextButton({ choose(it); picking = false }, Modifier.fillMaxWidth()) { Text(it.name) }
            }
        }
    }
}

/** Steps waiting for a review hold the task up, whatever its state says. */
internal val DeskTask.stage get() = when {
    summary.pending > 0 -> RunStage.WAITING
    summary.state == "working" -> RunStage.RUNNING
    error != null -> RunStage.FAILED
    summary.state == "finished" -> RunStage.DONE
    summary.state == "waiting" -> RunStage.WAITING
    else -> RunStage.STOPPED
}

@Composable
private fun DeskStatus(summary: DeskSummary, detailed: Boolean = false) {
    val uiResources = LocalResources.current
    val watch = DeskWatch.task(summary.state, summary.pending)
    Column(
        Modifier.orbitArrival(watch.label),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
    ) {
        DeskWatchBadge(watch)
        Text(
            uiResources.getString(R.string.desk_two, summary.folder, summary.mode.replaceFirstChar { it.uppercase() }),
            style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted
        )
    }
    if (detailed) DeskHint(watch.localizedDetail(uiResources))
}

@Composable
private fun DeskPrompt(
    controller: DeskController, field: DeskDraft, target: String?, action: String, send: () -> Unit
) {
    val space = OrbitTheme.space
    Column(Modifier.padding(top = space.xs), verticalArrangement = Arrangement.spacedBy(space.s)) {
        DeskDraftField(controller.draftSession, field, target, controller.draft,
            !controller.busy, controller::changeDraft)
        Button(
            onClick = send, modifier = Modifier.fillMaxWidth(), shape = OrbitButtonShape,
            enabled = target != null && !controller.busy && controller.draft.isNotBlank()
        ) { Text(action) }
    }
}

internal class DeskTaskReviews {
    var step by mutableStateOf<DeskReview?>(null)
    var plan by mutableStateOf<DeskTask?>(null)
}

/** Save only which review was open. Its contents must come from the PC again, and a decision is never restored. */
@Composable
internal fun rememberDeskTaskReviews(task: DeskTask): DeskTaskReviews {
    val id = task.summary.id
    return rememberSaveable(id, saver = mapSaver(
        save = { reviews ->
            val step = reviews.step?.step
            when {
                step != null && step.pending && step in task.steps -> mapOf("task" to id, "step" to step.id)
                reviews.plan == task && task.canAct -> mapOf("task" to id, "seq" to task.seq, "revision" to task.planRevision)
                else -> emptyMap()
            }
        },
        restore = { saved ->
            if (saved["task"] != id) null else DeskTaskReviews().apply {
                step = task.steps.singleOrNull { it.pending && it.id == saved["step"] }?.let { DeskReview(id, it) }
                if (task.canAct && task.seq == saved["seq"] && task.planRevision == saved["revision"]) plan = task
            }
        }
    )) { DeskTaskReviews() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskTaskPanel(
    controller: DeskController, task: DeskTask, navigation: Boolean = true, reviews: DeskTaskReviews? = null
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val opened = reviews ?: rememberDeskTaskReviews(task)
    val pending = task.steps.filter { it.pending }
    val busy = controller.busy
    val list = rememberLazyListState()
    RunFeedback(mapOf(task.summary.id to task.stage))
    LaunchedEffect(controller.problem) { if (controller.problem != null) list.scrollToItem(0) }
    LazyColumn(state = list, contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
        if (navigation) item { DeskNavigation(controller) }
        item {
            DeskHeading(task.summary.title.ifBlank { "Untitled task" })
            DeskStatus(task.summary, detailed = true)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(space.s),
                verticalArrangement = Arrangement.spacedBy(space.s)
            ) {
                if (task.summary.state == "working" && task.summary.pending == 0) {
                    DesktopFollowButton(controller, DesktopTaskKey(AlertArea.PROJECT, task.summary.id))
                }
                if (task.canAct) Button({ opened.plan = task }, enabled = !busy, shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_review_plan)) }
                if (task.summary.state == "working" || task.summary.state == "waiting" || pending.isNotEmpty()) {
                    OutlinedButton(controller::stop, enabled = !busy, shape = OrbitButtonShape) {
                        Icon(OrbitIcons.Stop, null, Modifier.padding(end = space.xs))
                        Text(uiResources.getString(R.string.ui_stop_task))
                    }
                }
            }
        }
        if (task.error != null) item { DeskProblem(task.error) }
        items(pending, key = { "pending-" + it.id }) { step ->
            DeskCard {
                Text(uiResources.getString(DeskAnswers.of(step).question), style = OrbitTheme.type.titleMedium)
                DeskHint(step.command?.take(200) ?: step.title.ifBlank { step.kind.replace('_', ' ') })
                if (step.risks.isNotEmpty()) DeskWarning(step.risks.joinToString("\n"))
                OrbitButton(uiResources.getString(R.string.ui_review_step), { opened.step = DeskReview(task.summary.id, step) },
                    Modifier.fillMaxWidth(), enabled = !busy)
            }
        }
        controller.receipts[task.summary.id]?.let { item(key = "receipts") { DeskReceipts(it) } }
        if (task.summary.pending > pending.size) item { DeskHint(uiResources.getString(R.string.ui_open_this_task_on_the_pc_to_review_earlier)) }
        if (task.summary.pending == 0 && task.steps.isEmpty() && task.messages.isEmpty() &&
            task.todos.isEmpty() && task.output.isBlank() && task.error == null && !task.thinking
        ) item {
            DeskCard {
                when (task.summary.state) {
                    "working" -> {
                        DeskHeading(uiResources.getString(R.string.ui_running_on_your_pc))
                        DeskHint(uiResources.getString(R.string.ui_you_can_leave_this_screen_replies_and_steps_to))
                    }
                    "waiting" -> DeskHint(uiResources.getString(R.string.ui_check_orbit_desktop_for_the_next_step))
                    "finished" -> DeskHint(uiResources.getString(R.string.ui_the_task_finished_without_a_message_check_the_shared))
                    else -> DeskHint(uiResources.getString(R.string.ui_send_a_message_to_start_work_in_this_folder))
                }
            }
        }
        if (task.todos.isNotEmpty()) item { DeskHeading(uiResources.getString(R.string.ui_progress)) }
        items(task.todos) { todo ->
            Text("${todo.state.replace('_', ' ')}  /  ${todo.text}", style = OrbitTheme.type.bodyMedium)
        }
        if (task.output.isNotBlank()) item {
            DeskHeading(uiResources.getString(R.string.ui_live_output))
            Text(task.output, style = OrbitCodeStyle)
        }
        items(task.messages, key = { "message-" + it.id }) { item ->
            Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                Text(when (item.role) {
                    "user" -> uiResources.getString(R.string.ui_you)
                    "assistant" -> uiResources.getString(R.string.studio_settings_desktop)
                    else -> uiResources.getString(R.string.ui_tool_result)
                }, color = OrbitTheme.colors.accent, style = OrbitTheme.type.labelMedium)
                Text(item.text, style = OrbitTheme.type.bodyLarge)
            }
        }
        if (task.thinking) item { DeskLoading(uiResources.getString(R.string.ui_working_on_your_pc)) }
        items(task.steps.filterNot { it.pending }.asReversed(), key = { "step-" + it.id }) { step ->
            var expanded by remember { mutableStateOf(false) }
            DeskCard {
                DeskHint(uiResources.getString(R.string.desk_two, step.kind.replace('_', ' ').replaceFirstChar { it.uppercase() }, step.status))
                Text(step.title.ifBlank { step.kind })
                if (step.output != null || step.diff != null) {
                    TextButton({ expanded = !expanded }) { Text(if (expanded) uiResources.getString(R.string.ui_hide_details) else uiResources.getString(R.string.ui_view_details)) }
                    if (expanded) {
                        step.diff?.let { DeskCode(it, diff = true) }
                        if (step.diffTruncated) DeskHint(uiResources.getString(R.string.ui_the_pc_shortened_this_preview))
                        step.output?.let { DeskCode(it) }
                        step.exitCode?.let { DeskHint(uiResources.getString(R.string.ui_exit_code, it)) }
                    }
                }
            }
        }
        if (pending.isEmpty() && task.summary.state != "working" && task.summary.pending == 0) item {
            DeskPrompt(controller, DeskDraft.FollowUp, task.summary.id, uiResources.getString(R.string.ui_send_to_pc), controller::followUp)
        }
    }
    val selected = opened.step
    if (selected != null) DeskReviewPanel(
        review = selected, current = task, busy = busy, dismiss = { opened.step = null },
        decide = { approve, confirmed, note ->
            opened.step = null
            controller.decide(selected, approve, confirmed, note)
        }
    )
    val proposal = opened.plan
    if (proposal != null) DeskPlanReviewDialog(
        proposal = proposal, current = task, busy = busy, dismiss = { opened.plan = null },
        confirm = { opened.plan = null; controller.actOnPlan(proposal) }
    )
}

@Composable
internal fun DeskPlanReviewDialog(
    proposal: DeskTask, current: DeskTask, busy: Boolean, dismiss: () -> Unit, confirm: () -> Unit
) {
    val uiResources = LocalResources.current
    val unchanged = proposal == current
    OrbitDialog(
        title = uiResources.getString(R.string.ui_work_on_this_plan),
        onDismiss = dismiss,
        confirm = OrbitDialogAction(uiResources.getString(R.string.ui_switch_to_act), enabled = !busy && unchanged) { confirm() },
        dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { dismiss() }
    ) {
        val detail = if (unchanged) {
            uiResources.getString(R.string.ui_orbit_desktop_switches_to_act_in_with_your_desktop, current.summary.folder)
        } else {
            uiResources.getString(R.string.locale_this_task_changed_review_its_latest_status)
        }
        Text(detail)
    }
}
