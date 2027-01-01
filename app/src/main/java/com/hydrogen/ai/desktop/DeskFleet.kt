package com.hydrogen.ai.desktop

import com.hydrogen.ai.ui.theme.RunStage
import com.hydrogen.ai.ui.theme.RunFeedback
import com.hydrogen.ai.ui.components.OrbitFilterChip
import com.hydrogen.ai.ui.components.OrbitTextField
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.hydrogen.ai.ui.OrbitButtonShape
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal val fleetProviders = mapOf(
    "any" to "Any", "openai" to "OpenAI", "anthropic" to "Anthropic",
    "google" to "Google", "openrouter" to "OpenRouter", "custom" to "Custom",
    "lmstudio" to "LM Studio", "ollama" to "Ollama"
)

/** Providers that run on the PC itself and need no API key. */
internal val localFleetProviders = setOf("lmstudio", "ollama")

internal fun newTaskHint(provider: String): String =
    if (provider in localFleetProviders) "Runs on ${fleetProviders.getValue(provider)} on your PC. No API key is needed."
    else "Uses an API key saved on your PC. Your provider may charge for requests."

private val labels = mapOf(
    "running" to "Running", "queued" to "Queued", "paused" to "Paused", "stopped" to "Stopped",
    "needs-attention" to "Review on PC", "waiting-key" to "Waiting for an API key", "done" to "Complete"
)

/** A draft belongs to one question, not to every future question from the same task. */
internal data class FleetPrompt(val task: String, val question: String, val revision: String)

/** One request of a running agent program. Without `step` the phone can't show all of it, so it can only be declined here. */
internal data class FleetAsk(val task: String, val approval: String, val step: DeskStep?) {
    fun answer(approve: Boolean, confirmRisk: Boolean): JsonObject {
        require(!approve || (step != null && step.reviewable && step.id == approval && (step.risks.isEmpty() || confirmRisk)))
        return buildJsonObject {
            put("task", task.checkedId())
            put("approval", approval.checkedId())
            put("approve", approve)
            if (approve && step?.risks?.isNotEmpty() == true) put("confirmRisk", true)
        }
    }
}

/** A task's place in a goal plan started on the PC. Only the plan id and order come to the phone. */
internal data class FleetPlanRef(val id: String, val number: Int, val total: Int)

internal data class FleetItem(
    val id: String, val title: String, val status: String, val turns: Long, val limit: Long, val note: String,
    /** Time left in the task's budget, in words, from Orbit Desktop. Empty when the task has none or the PC is older. */
    val budget: String = "",
    /** The question the task waits on. Empty when there is none or the PC is older. */
    val question: String = "",
    /** Orbit Desktop's continuity health ("healthy", "stalled" and so on). Empty when the PC is older. */
    val health: String = "",
    val updated: Long? = null,
    val questionRevision: String? = null,
    val plan: FleetPlanRef? = null,
    val ask: FleetAsk? = null
) {
    /** The continuity word Orbit Desktop shows for this task: Watching, Restarted, Needs you, Paused or Done. */
    val watch get() = DeskWatch.fleet(status, health)

    /** The PC reports a task that can't go on as "needs-attention", so no status here means it failed for good. */
    val stage get() = when (status) {
        "running" -> RunStage.RUNNING
        "done" -> RunStage.DONE
        "stopped" -> RunStage.STOPPED
        else -> RunStage.WAITING
    }

    /** A pending question can still be shown and announced when only the PC can answer. */
    val answerable get() = status == "needs-attention" && question.isNotEmpty()

    /** Only a complete preview with its own opaque revision accepts an answer from the phone. */
    val prompt get() = questionRevision?.takeIf { answerable && QUESTION_REVISION.matches(it) }
        ?.let { FleetPrompt(id, question, it) }

    val statusLabel get() = if (prompt != null || ask?.step != null) "Waiting for your answer" else labels.getValue(status)

    val actions get() = when (status) {
        "running", "queued", "waiting-key" -> listOf("pause", "stop")
        "paused" -> listOf("resume", "stop")
        "stopped" -> listOf("resume")
        "needs-attention" -> listOf("stop")
        else -> emptyList()
    }

    /** On the PC, stopping any running task in a goal plan stops the whole plan. */
    fun actionLabel(action: String) =
        if (stopsPlan(action)) "Stop plan"
        else action.replaceFirstChar { it.uppercase() }

    fun stopsPlan(action: String) = action == "stop" && plan != null && status != "stopped" && status != "done"

    /** Guidance is for a task still at work. Questions have their own answer field. */
    val steerable get() = status in setOf("running", "queued", "waiting-key", "paused")
}

internal const val FLEET_GOAL_LIMIT = 8_000

/** The longest guidance Orbit Desktop takes at once. */
internal const val FLEET_GUIDANCE_LIMIT = 2000

/** The longest answer Orbit Desktop keeps, and the longest question the phone shows. */
internal const val FLEET_ANSWER_LIMIT = 4000
internal const val FLEET_QUESTION_LIMIT = 1000

private val QUESTION_REVISION = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
private val UNSAFE_QUESTION = Regex("[\\p{Cf}]|[\\p{Cc}&&[^\\n]]")

/** A question keeps its line breaks but loses other control and format characters. */
internal fun String.questionText() = replace(UNSAFE_QUESTION, "").replace(Regex("\\n{3,}"), "\n\n").trim().takeWhole(FLEET_QUESTION_LIMIT)

internal fun turnCount(turns: Long, limit: Long): String = when {
    turns > limit -> "$turns turns, limit $limit"
    else -> "$turns of $limit ${if (limit == 1L) "turn" else "turns"}"
}

/** Plan tasks sit together in plan order, where the plan's first task appeared. Other tasks keep their place. */
internal fun List<FleetItem>.planOrdered(): List<FleetItem> {
    val groups = filter { it.plan != null }.groupBy { it.plan!!.id }.mapValues { (_, rows) -> rows.sortedBy { it.plan!!.number } }
    val placed = mutableSetOf<String>()
    return flatMap { item ->
        val plan = item.plan ?: return@flatMap listOf(item)
        if (placed.add(plan.id)) groups.getValue(plan.id) else emptyList()
    }
}

private fun fleetTaskRowKey(task: String) = "task-$task"

internal data class FleetFocusRow(val task: String, val index: Int, private val key: String = fleetTaskRowKey(task)) {
    fun matchesPlacement(current: FleetFocusRow?, itemIndex: Int, itemKey: Any): Boolean =
        this == current && index == itemIndex && key == itemKey
}

/** Finds the exact task in the ordered, currently displayed rows without moving its plan. */
internal fun List<FleetItem>.fleetFocusRow(task: String?, creating: Boolean, lead: String? = null): FleetFocusRow? {
    if (task == null) return null
    if (task == lead) return FleetFocusRow(task, 3, "lead")
    val row = indexOfFirst { it.id == task }
    if (row < 0) return null
    // DeskFleetPanel shows navigation, overview and task alerts, then the optional lead run and creation card.
    return FleetFocusRow(task, row + 3 + (if (lead != null) 1 else 0) + (if (creating) 1 else 0))
}

/** Only a complete preview that belongs to this exact request can be approved. */
private fun JsonObject.agentAsk(task: String): FleetAsk? = runCatching {
    val id = (get("id") as JsonPrimitive).also { require(it.isString && QUESTION_REVISION.matches(it.content)) }.content
    val step = runCatching { (get("step") as JsonObject).step() }.getOrNull()?.takeIf { it.id == id && it.reviewable }
    FleetAsk(task, id, step)
}.getOrNull()

private fun JsonObject.planRef(): FleetPlanRef? = runCatching {
    val id = (get("id") as JsonPrimitive).also { require(it.isString) }.content
    val number = (get("number") as JsonPrimitive).content.toInt()
    val total = (get("total") as JsonPrimitive).content.toInt()
    require(QUESTION_REVISION.matches(id) && total in 2..6 && number in 1..total)
    FleetPlanRef(id, number, total)
}.getOrNull()

internal fun JsonElement.fleetItems(): List<FleetItem> {
    val rows = jsonArray
    require(rows.size <= 50)
    val ids = mutableSetOf<String>()
    return rows.map { row ->
        with(row.jsonObject) {
            val id = string("id").checkedId()
            require(ids.add(id))
            val status = string("status")
            val limit = number("maxTurns")
            val turns = number("turns")
            // A follow-up turn may run past the limit, which stays as the owner set it.
            require(status in labels && limit in 1..200 && turns in 0..1000)
            // A note of only control or format characters is missing, not the device's default label.
            val note = string("healthNote").deviceLabel(fallback = "")
            // Optional: older desktop versions do not send it.
            val budget = get("budget")?.jsonPrimitive?.takeIf { it.isString }?.content?.deviceLabel(fallback = "").orEmpty()
            val preview = (get("question") as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            val question = preview.questionText()
            // Do not permit an answer to a clipped, redacted or locally changed preview.
            val revision = (get("questionRevision") as? JsonPrimitive)?.takeIf {
                it.isString && status == "needs-attention" && question.isNotEmpty() && question == preview &&
                    "[hidden]" !in question && "[pairing code]" !in question && QUESTION_REVISION.matches(it.content)
            }?.content
            val health = (get("health") as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(32).orEmpty()
            val updated = if ("updated" in this) number("updated") else null
            // Optional: only tasks from a goal plan, and only from newer desktops.
            val plan = (get("plan") as? JsonObject)?.planRef()
            val ask = (get("approval") as? JsonObject)?.takeIf { status == "needs-attention" }?.agentAsk(id)
            FleetItem(id, string("title").deviceLabel(), status, turns, limit, note, budget, question, health, updated, revision, plan, ask)
        }
    }
}

/** The continuity word with a matching icon and colour. Screen readers hear the word and its meaning. */
@Composable
internal fun DeskWatchBadge(watch: WatchView, modifier: Modifier = Modifier) {
    val uiResources = LocalResources.current
    val label = uiResources.getString(watch.label.labelRes)
    val detail = watch.localizedDetail(uiResources)
    val colors = OrbitTheme.colors
    val tint = when (watch.tone) {
        WatchTone.Active -> colors.accent
        WatchTone.Attention -> colors.warning
        WatchTone.Quiet -> if (watch.label == WatchLabel.Done) colors.positive else colors.muted
    }
    val icon = when (watch.label) {
        WatchLabel.Watching -> OrbitIcons.Waveform
        WatchLabel.Restarted -> OrbitIcons.Refresh
        WatchLabel.NeedsYou -> OrbitIcons.Info
        WatchLabel.Paused -> OrbitIcons.Pause
        WatchLabel.Done -> OrbitIcons.Check
        WatchLabel.Off -> OrbitIcons.EyeOff
    }
    Row(
        modifier.clearAndSetSemantics { contentDescription = uiResources.getString(R.string.ui_status, label, detail) }
            .background(tint.copy(alpha = 0.09f), OrbitTheme.shapes.m)
            .padding(horizontal = OrbitTheme.space.s, vertical = OrbitTheme.space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)
    ) {
        Icon(icon, null, Modifier.size(OrbitTheme.icon.s), tint = tint)
        Text(label, style = OrbitTheme.type.bodyMedium, color = tint)
    }
}

@Composable
internal fun DeskFleetPanel(controller: DeskController, wide: Boolean = false) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    var creating by rememberSaveable { mutableStateOf(false) }
    var model by rememberSaveable { mutableStateOf("") }
    var goal by rememberSaveable { mutableStateOf("") }
    var provider by rememberSaveable { mutableStateOf("any") }
    var spendCap by rememberSaveable { mutableStateOf("") }
    var steering by rememberSaveable { mutableStateOf<String?>(null) }
    var guidance by rememberSaveable { mutableStateOf("") }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var sentNote by remember { mutableStateOf("") }
    val session = controller.draftSession
    var askedAbout by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by remember(session) {
        mutableStateOf(controller.fleetItems.firstNotNullOfOrNull { item -> item.ask?.takeIf { it.approval == askedAbout } })
    }
    LaunchedEffect(asking) { askedAbout = asking?.approval }
    val review = controller.fleetFolderReview
    val answers = rememberFleetAnswers(session, controller.fleetItems)
    LaunchedEffect(controller.fleetItems) {
        if (sentTo != null && controller.fleetItems.none { it.id == sentTo && !it.answerable }) sentTo = null
        if (steering != null && controller.fleetItems.none { it.id == steering && it.steerable }) {
            steering = null
            guidance = ""
        }
    }
    val ready = !controller.busy
    val list = rememberLazyListState()
    val ordered = controller.fleetItems.planOrdered()
    val requestedFocus = controller.alertFocus
    val focus = ordered.fleetFocusRow(requestedFocus, creating, controller.lead?.id)
    var focusLanded by remember(session, requestedFocus) { mutableStateOf(false) }
    val pendingFocus = focus.takeUnless { focusLanded }
    val latestPending by rememberUpdatedState(pendingFocus)
    LaunchedEffect(controller.problem) { if (controller.problem != null) list.scrollToItem(0) }
    // If the layout changes before the first scroll lands, cancel and use the new exact placement.
    LaunchedEffect(session, pendingFocus, wide) {
        val target = pendingFocus?.takeUnless { wide } ?: return@LaunchedEffect
        fun currentPlacement(): FleetFocusRow? {
            if (session !== controller.draftSession || latestPending != target) return null
            return controller.fleetItems.planOrdered().fleetFocusRow(controller.alertFocus, creating, controller.lead?.id)
        }
        if (currentPlacement() != target) return@LaunchedEffect
        list.scrollToItem(target.index)
        val current = currentPlacement() ?: return@LaunchedEffect
        val layout = list.layoutInfo
        // A completed scroll can still be based on an old index. Only consume an exact visible match.
        val landed = layout.visibleItemsInfo.any { row ->
            target.matchesPlacement(current, row.index, row.key) && row.size > 0 &&
                row.offset < layout.viewportEndOffset && row.offset.toLong() + row.size > layout.viewportStartOffset
        }
        if (landed) focusLanded = true
    }
    val leadReview = controller.leadReview
    val leadRun = controller.lead
    RunFeedback(controller.fleetItems.associate { "task-${it.id}" to it.stage } +
        listOfNotNull(leadRun?.let { "lead-${it.id}" to it.stage }))
    if (leadReview != null && leadRun != null) DeskLeadReviewPanel(leadReview, leadRun, session, ready, controller.problem,
        { controller.closeLeadReview(leadReview) }, { controller.applyLead(leadReview) },
        { file, line, note -> controller.commentLead(leadReview, file, line, note) },
        { task, note, output -> controller.sendBackLead(leadReview, task, note, output) })
    controller.pullReview?.let { shown ->
        DeskPullPanel(shown, ready, controller.problem, { controller.closePull(shown) }) { controller.allowPull(shown) }
    }
    controller.goalForm?.let { form ->
        DeskGoalPanel(form, session, ready, hasRun = leadRun != null, dismiss = controller::closeGoal, openRun = controller::openLeadRun,
            retry = { controller.rereadGoal(form) }) { start -> if (session === controller.draftSession) controller.startGoal(form, start) }
    }
    val request = asking
    val requested = request?.step
    if (request != null && requested != null) DeskStepPanel(
        step = requested, valid = controller.fleetItems.any { it.ask == request }, heading = uiResources.getString(R.string.fleet_ask_heading),
        about = uiResources.getString(R.string.fleet_ask_about), busy = !ready, withNote = false, dismiss = { asking = null },
        decide = { approve, confirmed, _ ->
            asking = null
            if (session === controller.draftSession) controller.decideFleet(request, approve, confirmed)
        }
    )
    val overview: @Composable () -> Unit = {
        FleetOverview(controller.fleetItems, creating, controller.busy, controller.problem) {
            if (creating) controller.useTextFleet()
            creating = !creating
        }
        if (controller.canStartGoal && !creating) OrbitButton(uiResources.getString(R.string.fleet_goal_new), controller::openGoal,
            Modifier.fillMaxWidth(), style = OrbitButtonStyle.Secondary, enabled = ready)
        if (!creating) {
            if (controller.pullAllowed) Text(uiResources.getString(R.string.pc_pulls_allowed), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
            controller.pulls.shown.forEach { work -> DeskPullCard(work, controller.pulls.mayAllow, ready && controller.problem == null) { controller.openPull(work) } }
        }
    }
    val leadCard: @Composable (DeskLeadRun) -> Unit = { run ->
        DeskLeadCard(run, session, ready && controller.problem == null, assign = { task, model ->
            if (session === controller.draftSession) controller.assignLeadModel(run, task, model)
        }, allow = { task, raise ->
            if (session === controller.draftSession) controller.raiseLeadCap(run, task, raise)
        }, review = {
            if (session === controller.draftSession) controller.openLeadReview(run)
        }, guide = if (controller.info?.fleetLeadSteer != true) null else ({ task, note, sent ->
            if (session === controller.draftSession) controller.guideLead(run, task, note, sent)
        }), retry = if (controller.info?.fleetLeadSteer != true) null else ({ note, sent ->
            if (session === controller.draftSession) controller.retryLead(run, note, sent)
        }), update = if (controller.info?.fleetLeadUpdate != true) null else ({
            if (session === controller.draftSession) controller.updateLead(run)
        })) { action, note, sent ->
            if (session === controller.draftSession) controller.actOnLead(run, action, note, sent)
        }
    }
    val newTask: @Composable () -> Unit = {
        DeskCard {
            DeskHeading(if (review == null) uiResources.getString(R.string.ui_new_text_task) else uiResources.getString(R.string.ui_new_folder_task))
            DeskHint(if (provider in localFleetProviders)
                uiResources.getString(R.string.ui_runs_on_on_your_pc_no_api_key_is, fleetProviders.getValue(provider))
                else uiResources.getString(R.string.ui_uses_an_api_key_saved_on_your_pc_your))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                fleetProviders.forEach { (id, label) ->
                    OrbitFilterChip(provider == id, { provider = id }, { Text(when (id) {
                        "any" -> uiResources.getString(R.string.ui_any)
                        "custom" -> uiResources.getString(R.string.ui_custom)
                        else -> label
                    }) }, enabled = ready,
                        modifier = Modifier.heightIn(min = space.touch))
                }
            }
            OrbitTextField(model, { if (it.length <= 256) model = it }, uiResources.getString(R.string.ui_model_id),
                Modifier.fillMaxWidth(), enabled = ready)
            val target = Triple(provider, model, review to review?.selected)
            DeskDraftField(session, DeskDraft.Goal, target, goal, ready) { goal = it }
            val cap = FleetSpendCap.parse(spendCap)
            val capValid = spendCap.isBlank() || cap != null
            OrbitTextField(spendCap, { if (it.length <= 12) spendCap = it }, uiResources.getString(R.string.fleet_spend_cap_label),
                Modifier.fillMaxWidth(), enabled = ready,
                placeholder = uiResources.getString(R.string.chat_spend_cap_none),
                supportingText = uiResources.getString(if (capValid) R.string.fleet_spend_cap_help else R.string.fleet_spend_cap_invalid),
                isError = !capValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            val sent = { goal = ""; spendCap = ""; creating = false }
            FleetStartActions(
                review, ready, goal.isNotBlank() && model.isNotBlank() && capValid,
                loadFolders = controller::reviewFleetFolders, useText = controller::useTextFleet,
                startText = {
                    if (session === controller.draftSession && capValid) controller.startFleet(goal, model, provider, cap, sent)
                },
                startShared = { folder ->
                    if (session === controller.draftSession && capValid) {
                        controller.startSharedFleet(folder, goal, model, provider, cap, sent)
                    }
                }
            )
        }
    }
    val taskCard: @Composable (FleetItem) -> Unit = { item ->
        val fromAlert = item.id == focus?.task
        DeskCard(highlight = fromAlert || item.watch.tone == WatchTone.Attention) {
            if (fromAlert) DeskHint(uiResources.getString(R.string.ui_opened_from_your_task_alert))
            FleetTaskHeading(item)
            if (item.note.isNotBlank() && item.status !in setOf("done", "stopped", "paused") && !item.answerable) DeskHint(item.note)
            if (sentTo == item.id && steering != item.id) {
                Text(sentNote, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.positive)
            }
            FleetAnswerReview(item, session, answers, ready) { answer, clear ->
                if (session === controller.draftSession) {
                    controller.answerFleet(item, answer) {
                        clear()
                        sentTo = item.id
                        sentNote = uiResources.getString(R.string.desk_answer_sent)
                    }
                }
            }
            if (controller.info?.fleetDecide == true) FleetAskReview(item, ready, review = { asking = it }) { ask ->
                if (session === controller.draftSession) controller.decideFleet(ask, approve = false, confirmedRisk = false)
            }
            controller.receipts[item.id]?.let { DeskReceipts(it) }
            if (steering == item.id && item.steerable) {
                DeskDraftField(controller.draftSession, DeskDraft.Guidance, item.id, guidance, ready) {
                    guidance = it
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(space.s, Alignment.End)) {
                    TextButton({ steering = null; guidance = "" }, enabled = ready) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
                    Button({
                        controller.steerFleet(item, guidance) {
                            guidance = ""
                            steering = null
                            sentTo = item.id
                            sentNote = uiResources.getString(R.string.desk_guidance_sent)
                        }
                    }, enabled = ready && guidance.isNotBlank(), shape = OrbitButtonShape) { Text(uiResources.getString(R.string.ui_send)) }
                }
            }
            FleetControls(item, ready, steering == item.id,
                onGuide = { steering = item.id; guidance = ""; sentTo = null },
                onAction = { controller.changeFleet(item, it) })
            if (item.status == "running" && item.ask == null) {
                DesktopFollowButton(controller, DesktopTaskKey(AlertArea.FLEET, item.id))
            }
        }
    }
    if (wide) {
        var picked by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(requestedFocus) { if (requestedFocus != null) picked = requestedFocus }
        val shown = ordered.shownInDetail(picked, leadRun?.id)
        DeskPanes(list = {
            LazyColumn(state = list, contentPadding = PaddingValues(space.m), verticalArrangement = Arrangement.spacedBy(space.s)) {
                item(key = "navigation") { DeskNavigation(controller) }
                item(key = "overview") { Column(verticalArrangement = Arrangement.spacedBy(space.m)) { overview() } }
                if (leadRun != null) item(key = "lead") {
                    DeskPaneRow(!creating && shown == null, ready, { creating = false; picked = leadRun.id }) {
                        Text(uiResources.getString(R.string.fleet_lead_title), style = OrbitTheme.type.labelMedium, color = OrbitTheme.colors.muted)
                        Text(leadRun.goal, style = OrbitTheme.type.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                items(ordered, key = { fleetTaskRowKey(it.id) }) { item ->
                    DeskPaneRow(!creating && item.id == shown?.id, ready, { creating = false; picked = item.id }) {
                        Text(item.title.ifBlank { uiResources.getString(R.string.ui_untitled_task) }, style = OrbitTheme.type.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        DeskWatchBadge(item.watch)
                    }
                }
                item(key = "task-alerts") { DesktopAlertControls() }
                item(key = "disconnect") { TextButton(controller::disconnect) { Text(uiResources.getString(R.string.ui_disconnect_from_pc)) } }
            }
        }) {
            // Each task starts at its own top.
            key(if (creating) "new" else shown?.id) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(space.l)) {
                    when {
                        creating -> newTask()
                        shown != null -> taskCard(shown)
                        leadRun != null -> leadCard(leadRun)
                    }
                }
            }
        }
        return
    }
    LazyColumn(state = list, contentPadding = PaddingValues(space.l), verticalArrangement = Arrangement.spacedBy(space.m)) {
        item(key = "navigation") { DeskNavigation(controller) }
        item(key = "overview") { Column(verticalArrangement = Arrangement.spacedBy(space.m)) { overview() } }
        item(key = "task-alerts") { DesktopAlertControls() }
        if (leadRun != null) item(key = "lead") { leadCard(leadRun) }
        if (creating) item(key = "new-task") { newTask() }
        items(ordered, key = { fleetTaskRowKey(it.id) }, contentType = { "task" }) { taskCard(it) }
        item { TextButton(controller::disconnect) { Text(uiResources.getString(R.string.ui_disconnect_from_pc)) } }
    }
}

/** The task to show beside the list: the one picked, else one that needs an answer. Null shows the lead's run, if any. */
internal fun List<FleetItem>.shownInDetail(picked: String?, lead: String?): FleetItem? = when {
    lead != null && picked == lead -> null
    else -> firstOrNull { it.id == picked } ?: firstOrNull { it.watch.tone == WatchTone.Attention } ?: if (lead != null) null else firstOrNull()
}

/** The request itself opens in a full review. What can't be shown whole can only be declined. */
@Composable
internal fun FleetAskReview(item: FleetItem, ready: Boolean, review: (FleetAsk) -> Unit, decline: (FleetAsk) -> Unit) {
    val uiResources = LocalResources.current
    val ask = item.ask ?: return
    Text(uiResources.getString(if (ask.step != null) R.string.fleet_ask_waiting else R.string.fleet_ask_on_pc),
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodyLarge)
    if (ask.step != null) OrbitButton(
        uiResources.getString(R.string.fleet_ask_review), { review(ask) },
        Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.fleet_ask_review_named, item.title) }, enabled = ready
    ) else OrbitButton(
        uiResources.getString(R.string.fleet_ask_decline), { decline(ask) },
        Modifier.semantics { contentDescription = uiResources.getString(R.string.fleet_ask_decline_named, item.title) },
        enabled = ready, style = OrbitButtonStyle.Secondary
    )
}

/** Survive scrolling, not a new pairing session or recreation of this private panel. */
@Composable
internal fun rememberFleetAnswers(session: Any, items: List<FleetItem>): MutableMap<FleetPrompt, String> {
    val answers = remember(session) { mutableStateMapOf<FleetPrompt, String>() }
    LaunchedEffect(session, items) {
        val open = items.mapNotNull { it.prompt }.toSet()
        answers.keys.filterNot { it in open }.forEach { answers.remove(it) }
    }
    return answers
}

@Composable
internal fun FleetAnswerReview(
    item: FleetItem, session: Any, answers: MutableMap<FleetPrompt, String>, ready: Boolean,
    send: (String, () -> Unit) -> Unit
) {
    val uiResources = LocalResources.current
    if (!item.answerable) return
    val prompt = item.prompt
    Text(item.question, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        style = OrbitTheme.type.bodyLarge)
    if (prompt == null) {
        Text(uiResources.getString(R.string.ui_open_this_task_on_your_pc_to_review_and), Modifier.fillMaxWidth(),
            color = OrbitTheme.colors.muted, style = OrbitTheme.type.bodyMedium)
        return
    }
    // A new question must not inherit the selection, input connection or mic from the previous one.
    key(session, prompt) {
        val answer = answers[prompt].orEmpty()
        DeskDraftField(session, DeskDraft.Answer, prompt, answer, ready) { answers[prompt] = it }
        OrbitButton(
            uiResources.getString(R.string.ui_send_answer_1873707), { send(answer) { answers.remove(prompt) } },
            Modifier.fillMaxWidth().semantics { contentDescription = uiResources.getString(R.string.ui_send_answer, item.title) },
            enabled = ready && answer.isNotBlank()
        )
    }
}

/** Keep the PC as the source of truth. No local timer or simulated progress. */
internal fun fleetOverview(items: List<FleetItem>): String {
    val total = items.size
    val running = items.count { it.status == "running" }
    val waiting = items.count { it.watch.tone == WatchTone.Attention }
    return buildList {
        add(if (total == 1) "1 task" else "$total tasks")
        if (running > 0) add("$running running")
        if (waiting > 0) add(if (waiting == 1) "1 needs you" else "$waiting need you")
    }.joinToString(", ")
}

@Composable
internal fun FleetOverview(
    items: List<FleetItem>, creating: Boolean, busy: Boolean, problem: String?, toggleCreate: () -> Unit
) {
    val uiResources = LocalResources.current
    when {
        busy && items.isEmpty() && !creating -> DeskLoading(uiResources.getString(R.string.ui_getting_tasks_from_your_pc))
        problem != null && items.isEmpty() && !creating -> Unit // DeskNavigation already shows the error and retry.
        else -> {
            val empty = items.isEmpty()
            DeskIntro(
                OrbitIcons.Waveform, "Fleet",
                if (empty) uiResources.getString(R.string.ui_no_tasks_yet) else fleetOverview(items),
                if (empty) uiResources.getString(R.string.ui_start_with_text_or_choose_a_folder_shared_by)
                else if (problem != null) uiResources.getString(R.string.ui_refresh_for_the_latest_progress_review_file_changes_on)
                else uiResources.getString(R.string.ui_progress_updates_while_you_re_here_review_file_changes)
            ) {
                OrbitButton(if (creating) uiResources.getString(R.string.saved_prompts_cancel) else uiResources.getString(R.string.ui_new_task), toggleCreate,
                    style = if (creating) OrbitButtonStyle.Secondary else OrbitButtonStyle.Primary,
                    leadingIcon = if (creating) OrbitIcons.Close else OrbitIcons.Add, enabled = !busy)
            }
        }
    }
}

@Composable
internal fun FleetTaskHeading(item: FleetItem) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val turns = uiResources.getString(when {
        item.turns > item.limit -> R.string.ui_1_d_turns_limit_2_d
        item.limit == 1L -> R.string.ui_1_d_of_2_d_turn
        else -> R.string.ui_1_d_of_2_d_turns
    }, item.turns, item.limit)
    DeskWatchBadge(item.watch)
    item.plan?.let { Text(uiResources.getString(R.string.ui_task_of_in_a_goal_plan, it.number, it.total), style = OrbitTheme.type.labelMedium, color = colors.muted) }
    DeskHeading(item.title.ifBlank { uiResources.getString(R.string.ui_untitled_task) })
    androidx.compose.animation.Crossfade(
        targetState = uiResources.getString(if (item.prompt != null || item.ask?.step != null) R.string.ui_waiting_for_your_answer else when (item.status) {
            "running" -> R.string.ui_running_f4ccae2
            "queued" -> R.string.ui_queued
            "paused" -> R.string.ui_paused
            "stopped" -> R.string.ui_stopped
            "needs-attention" -> R.string.ui_review_on_pc
            "waiting-key" -> R.string.ui_waiting_for_an_api_key
            "done" -> R.string.ui_complete
            else -> R.string.ui_off
        }), animationSpec = OrbitTheme.motion.enter(), label = "task-status"
    ) { status ->
        Text(status, style = OrbitTheme.type.bodyMedium, color = colors.text)
    }
    // This measures turns used, not percent complete. A follow-up may run over budget.
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
        verticalArrangement = Arrangement.spacedBy(space.s)
    ) {
        val used = item.turns.toFloat().div(item.limit).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(space.xs).background(colors.line, OrbitTheme.shapes.pill)) {
            Box(Modifier.fillMaxWidth(used).height(space.xs).background(colors.accent, OrbitTheme.shapes.pill))
        }
        Text(if (item.budget.isBlank()) turns else uiResources.getString(R.string.ui_, turns, item.budget),
            style = OrbitTheme.type.labelMedium, color = colors.muted)
    }
}

/** Keep destructive actions visually distinct. Every control names its task for linear navigation. */
@Composable
internal fun FleetControls(
    item: FleetItem, ready: Boolean, steering: Boolean, onGuide: () -> Unit, onAction: (String) -> Unit
) {
    val uiResources = LocalResources.current
    if (item.actions.isEmpty()) return
    val gap = Arrangement.spacedBy(OrbitTheme.space.s)
    FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
        if (item.steerable && !steering) {
            OrbitButton(uiResources.getString(R.string.ui_add_guidance_1d7f823), onGuide, Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_add_guidance, item.title) },
                enabled = ready, style = OrbitButtonStyle.Tonal, leadingIcon = OrbitIcons.Edit)
        }
        item.actions.forEach { action ->
            val label = uiResources.getString(when (action) {
                "pause" -> R.string.ui_pause
                "resume" -> R.string.ui_resume
                else -> if (item.stopsPlan(action)) R.string.ui_stop_plan else R.string.ui_stop
            })
            val icon = when (action) {
                "pause" -> OrbitIcons.Pause
                "resume" -> OrbitIcons.Play
                else -> OrbitIcons.Stop
            }
            OrbitButton(label, { onAction(action) }, Modifier.semantics { contentDescription = uiResources.getString(R.string.ui__13326ca, label, item.title) },
                enabled = ready, leadingIcon = icon,
                style = if (action == "stop") OrbitButtonStyle.Danger else OrbitButtonStyle.Secondary)
        }
    }
}
