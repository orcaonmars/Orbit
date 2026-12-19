package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.orbitArrival
import com.hydrogen.ai.ui.theme.OrbitTheme

@OptIn(ExperimentalLayoutApi::class)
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
    val list = rememberLazyListState()
    LaunchedEffect(controller.problem) { if (controller.problem != null) list.scrollToItem(0) }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(space.l),
        verticalArrangement = Arrangement.spacedBy(space.m)
    ) {
        item { DeskNavigation(controller) }
        item {
            if (info.folders.isEmpty()) {
                DeskCard {
                    DeskHeading("Share a folder first")
                    DeskHint("Choose a project in Phone on your PC, then refresh this list.")
                }
            } else {
                DeskHeading("Start a plan")
                DeskHint("Pick a shared folder. Your PC will propose a plan before making changes.")
                if (info.folders.size <= 8) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                        info.folders.forEach { item ->
                            FilterChip(
                                selected = item == folder, onClick = { folder = item }, enabled = !controller.busy,
                                label = { Text(item.name) }
                            )
                        }
                    }
                } else {
                    DeskFolderPicker(info.folders, folder, !controller.busy) { folder = it }
                }
                DeskPrompt(controller, DeskDraft.Plan, folder?.id, "Create plan") {
                    folder?.let { controller.startTask(it.id) }
                }
            }
        }
        if (offerFileReview && info.fileReview && controller.fileViewAllowed) item {
            DeskCard {
                DeskHeading("Shared files")
                if (info.folders.any { it.browse }) {
                    DeskHint("Ask this PC for a folder list or a text preview. Each request needs approval there.")
                    OrbitButton("Browse shared files", { controller.openFiles(info) },
                        Modifier.fillMaxWidth(), enabled = !controller.busy, leadingIcon = OrbitIcons.Folder)
                } else {
                    DeskHint("Share a folder in Phone on your PC, then refresh. Older folders may need to be shared again.")
                }
            }
        }
        if (onOpenPcFiles != null) item {
            DeskFileLink(onOpenPcFiles, hasDesktopFiles = offerFileReview && info.fileReview)
        }
        if (onModelDraft != null) item {
            DeskModelServers(controller.connectedHost(info)) { draft ->
                // A reconnect or revocation between display and tap invalidates the choice.
                if (controller.connectedHost(info) == draft.host) onModelDraft(draft)
            }
        }
        item { DeskHeading("Recent tasks") }
        if (controller.tasks.isEmpty() && controller.problem == null) item {
            if (controller.busy) DeskLoading("Getting projects from your PC…")
            else DeskHint("Tasks in shared folders will appear here after you start a plan.")
        }
        items(controller.tasks, key = { it.id }) { item ->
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
        item {
            DeskHint("Tasks keep running on your PC after you disconnect.")
            TextButton(onClick = controller::disconnect) { Text(uiResources.getString(R.string.ui_disconnect_from_pc)) }
        }
    }
}

@Composable
private fun DeskFolderPicker(folders: List<DeskFolder>, selected: DeskFolder?, enabled: Boolean, choose: (DeskFolder) -> Unit) {
    val uiResources = LocalResources.current
    var picking by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }, enabled = enabled, shape = OrbitButtonShape) {
        Text(selected?.name ?: "Select a folder")
    }
    if (picking) AlertDialog(
        onDismissRequest = { picking = false }, title = { Text(uiResources.getString(R.string.ui_select_a_folder)) },
        text = {
            LazyColumn {
                items(folders, key = { it.id }) {
                    TextButton({ choose(it); picking = false }, Modifier.fillMaxWidth()) { Text(it.name) }
                }
            }
        },
        confirmButton = { TextButton({ picking = false }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}

@Composable
private fun DeskStatus(summary: DeskSummary, detailed: Boolean = false) {
    val watch = DeskWatch.task(summary.state, summary.pending)
    Column(
        Modifier.orbitArrival(watch.label),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)
    ) {
        DeskWatchBadge(watch)
        Text(
            "${summary.folder}  /  ${summary.mode.replaceFirstChar { it.uppercase() }}",
            style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted
        )
    }
    if (detailed) DeskHint(watch.detail)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskTaskPanel(controller: DeskController, task: DeskTask) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    var review by remember(task.summary.id) { mutableStateOf<DeskReview?>(null) }
    var plan by remember(task.summary.id) { mutableStateOf<DeskTask?>(null) }
    val pending = task.steps.filter { it.pending }
    val busy = controller.busy
    val list = rememberLazyListState()
    LaunchedEffect(controller.problem) { if (controller.problem != null) list.scrollToItem(0) }
    LazyColumn(state = list, contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
        item { DeskNavigation(controller) }
        item {
            DeskHeading(task.summary.title.ifBlank { "Untitled task" })
            DeskStatus(task.summary, detailed = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                if (task.canAct) Button({ plan = task }, enabled = !busy, shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_review_plan)) }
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
                Text(if (step.risks.isNotEmpty()) uiResources.getString(R.string.ui_risky_step) else step.kind.replace('_', ' ').replaceFirstChar { it.uppercase() },
                    style = OrbitTheme.type.labelLarge,
                    color = if (step.risks.isNotEmpty()) OrbitTheme.colors.warning else OrbitTheme.colors.muted)
                Text(step.title.ifBlank { step.kind }, style = OrbitTheme.type.titleMedium)
                Button({ review = DeskReview(task.summary.id, step) }, enabled = !busy, shape = OrbitButtonShape) {
                    Text(uiResources.getString(R.string.ui_review_step))
                }
            }
        }
        if (task.summary.pending > pending.size) item { DeskHint("Open this task on the PC to review earlier steps.") }
        if (task.summary.pending == 0 && task.steps.isEmpty() && task.messages.isEmpty() &&
            task.todos.isEmpty() && task.output.isBlank() && task.error == null && !task.thinking
        ) item {
            DeskCard {
                when (task.summary.state) {
                    "working" -> {
                        DeskHeading("Running on your PC")
                        DeskHint("You can leave this screen. Replies and steps to review will appear here.")
                    }
                    "waiting" -> DeskHint("Check Orbit Desktop for the next step.")
                    "finished" -> DeskHint("The task finished without a message. Check the shared folder on your PC or send a follow-up.")
                    else -> DeskHint("Send a message to start work in this folder.")
                }
            }
        }
        if (task.todos.isNotEmpty()) item { DeskHeading("Progress") }
        items(task.todos) { todo ->
            Text("${todo.state.replace('_', ' ')}  /  ${todo.text}", style = OrbitTheme.type.bodyMedium)
        }
        if (task.output.isNotBlank()) item {
            DeskHeading("Live output")
            Text(task.output, style = OrbitCodeStyle)
        }
        items(task.messages, key = { "message-" + it.id }) { item ->
            Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                Text(when (item.role) {
                    "user" -> uiResources.getString(R.string.ui_you)
                    "assistant" -> uiResources.getString(R.string.studio_settings_desktop)
                    else -> uiResources.getString(R.string.ui_tool_result)
                }, color = OrbitTheme.colors.accent, style = OrbitTheme.type.labelLarge)
                Text(item.text, style = OrbitTheme.type.bodyLarge)
            }
        }
        if (task.thinking) item { DeskLoading("Working on your PC…") }
        items(task.steps.filterNot { it.pending }.asReversed(), key = { "step-" + it.id }) { step ->
            var expanded by remember { mutableStateOf(false) }
            DeskCard {
                DeskHint("${step.kind.replace('_', ' ')}  /  ${step.status}")
                Text(step.title.ifBlank { step.kind })
                if (step.output != null || step.diff != null) {
                    TextButton({ expanded = !expanded }) { Text(if (expanded) uiResources.getString(R.string.ui_hide_details) else uiResources.getString(R.string.ui_view_details)) }
                    if (expanded) {
                        step.diff?.let { DeskCode(it, diff = true) }
                        if (step.diffTruncated) DeskHint("The PC shortened this preview.")
                        step.output?.let { DeskCode(it) }
                        step.exitCode?.let { DeskHint("Exit code $it") }
                    }
                }
            }
        }
        if (pending.isEmpty() && task.summary.state != "working" && task.summary.pending == 0) item {
            DeskPrompt(controller, DeskDraft.FollowUp, task.summary.id, "Send to PC", controller::followUp)
        }
    }
    val selected = review
    if (selected != null) DeskReviewPanel(
        review = selected, current = task, busy = busy, dismiss = { review = null },
        decide = { approve, confirmed, note ->
            review = null
            controller.decide(selected, approve, confirmed, note)
        }
    )
    val proposal = plan
    if (proposal != null) AlertDialog(
        onDismissRequest = { plan = null },
        title = { Text(uiResources.getString(R.string.ui_work_on_this_plan)) },
        text = { Text(uiResources.getString(R.string.ui_orbit_desktop_switches_to_act_in_with_your_desktop, task.summary.folder)) },
        confirmButton = {
            TextButton({ plan = null; controller.actOnPlan(proposal) }, enabled = !busy && proposal == task) {
                Text(uiResources.getString(R.string.ui_switch_to_act))
            }
        },
        dismissButton = { TextButton({ plan = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) } }
    )
}
