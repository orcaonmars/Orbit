package com.hydrogen.ai.desktop

import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitIconButton
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.components.orbitChoice
import com.hydrogen.ai.ui.components.orbitToggle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.voice.HoldToDictate
import com.hydrogen.ai.ui.voice.rememberInAppSpeech

private val SHOT_HEIGHT = 240.dp

/** The refusals the owner can act on, in the phone's language. Any other sentence is shown as the PC wrote it. */
private val refusals = mapOf(
    "This goal looks like it holds a key or password. Take it out first." to R.string.fleet_goal_refused_key,
    "The models for this project changed. Look at them again." to R.string.fleet_goal_refused_models,
    "None of this project’s models can read a screenshot. Send the goal without it, or choose other models on the PC." to R.string.fleet_goal_shot_blind,
    "The last run changed. Look at it again." to R.string.fleet_goal_refused_last,
    "Clear the last run on the PC first." to R.string.fleet_goal_last_on_pc,
    "Finish or stop the current run first." to R.string.fleet_goal_refused_busy,
    "Choose a current Fleet folder shared by the PC." to R.string.fleet_goal_refused_folder,
    "This folder is no longer shared." to R.string.fleet_goal_refused_folder,
    "This folder is read-only in Pagoda. Change that on the PC first." to R.string.fleet_goal_refused_read_only
)
private val efforts = mapOf(
    "low" to R.string.fleet_lead_effort_low, "medium" to R.string.fleet_lead_effort_medium, "high" to R.string.fleet_lead_effort_high
)
private val presets = mapOf(
    "cheapest" to R.string.fleet_goal_preset_cheapest, "balanced" to R.string.fleet_goal_preset_balanced, "best" to R.string.fleet_goal_preset_best
)

internal fun goalProblemCopy(resources: Resources, problem: String) =
    refusals[problem]?.let { resources.getString(it) } ?: deskProblemCopy(resources, problem)

private fun Resources.goalModel(item: DeskGoalModel): String {
    val name = if (item.effort.isBlank()) item.model
        else getString(R.string.fleet_lead_model_effort, item.model, efforts[item.effort]?.let { getString(it) } ?: item.effort)
    return getString(if (item.onPc) R.string.fleet_goal_model_on_pc else R.string.fleet_lead_model, item.provider, name)
}

/** One new Fleet goal. Everything the PC will get is on this page, and only its last button sends it. */
@Composable
internal fun DeskGoalPanel(
    form: DeskGoalForm, session: Any, ready: Boolean, hasRun: Boolean, dismiss: () -> Unit, openRun: () -> Unit, retry: () -> Unit,
    draft: (DeskGoalStart) -> Unit
) {
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) { DeskGoalPage(form, session, ready, hasRun, dismiss, openRun, retry, draft) }
    }
}

@Composable
internal fun DeskGoalPage(
    form: DeskGoalForm, session: Any, ready: Boolean, hasRun: Boolean, dismiss: () -> Unit, openRun: () -> Unit, retry: () -> Unit,
    draft: (DeskGoalStart) -> Unit
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val scroll = rememberScrollState()
    // What went wrong stands first, also when the button that led to it is at the end of the page.
    LaunchedEffect(form.problem) { if (form.problem != null) scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = OrbitTheme.width.page).fillMaxWidth().padding(horizontal = space.s), verticalAlignment = Alignment.CenterVertically) {
            OrbitIconButton(OrbitIcons.ArrowBack, uiResources.getString(R.string.fleet_goal_close), dismiss)
            DeskHeading(uiResources.getString(R.string.fleet_goal_new))
        }
        Column(
            Modifier.widthIn(max = OrbitTheme.width.page).fillMaxWidth().weight(1f).verticalScroll(scroll).padding(space.l),
            verticalArrangement = Arrangement.spacedBy(space.l)
        ) {
            form.problem?.let { OrbitProblem(goalProblemCopy(uiResources, it)) }
            val offer = form.offer
            when {
                offer == null && !ready -> DeskLoading(uiResources.getString(R.string.ui_checking_your_pc))
                offer == null -> OrbitButton(uiResources.getString(R.string.reply_try_again), retry, style = OrbitButtonStyle.Secondary)
                offer.busy -> {
                    Text(uiResources.getString(R.string.fleet_goal_busy), style = OrbitTheme.type.bodyLarge, color = OrbitTheme.colors.text)
                    if (hasRun) OrbitButton(uiResources.getString(R.string.fleet_goal_open_run), openRun)
                    else DeskHint(uiResources.getString(R.string.fleet_goal_busy_hidden))
                }
                else -> DeskGoalFields(form, offer, session, ready, draft)
            }
        }
    }
}

@Composable
private fun DeskGoalFields(form: DeskGoalForm, offer: DeskGoalOffer, session: Any, ready: Boolean, draft: (DeskGoalStart) -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val speech = rememberInAppSpeech()
    Column(verticalArrangement = Arrangement.spacedBy(space.s)) {
        DeskDraftField(session, DeskDraft.LeadGoal, form, form.goal, ready && !speech.active) { form.goal = it }
        if (form.over > 0) OrbitProblem(uiResources.getQuantityString(R.plurals.fleet_goal_over, form.over, form.over), warning = true)
        HoldToDictate(speech, session to form, form.goal, ready) { form.goal = it }
    }
    form.picture?.let {
        OrbitDivider()
        DeskGoalShot(it, form.project, ready) { form.picture = null }
    }
    OrbitDivider()
    DeskGoalProjects(form, offer, ready)
    val use = form.project?.use
    if (use != null) {
        OrbitDivider()
        DeskGoalModels(use)
    }
    offer.last?.let {
        OrbitDivider()
        DeskGoalClear(form, it, ready)
    }
    OrbitDivider()
    val blank = form.cap.isBlank()
    val cap = form.capUsd
    val range = uiResources.getString(R.string.fleet_goal_cap_range, goalDollars(offer.minUsd), goalDollars(offer.maxUsd))
    OrbitTextField(form.cap, { if (it.length <= 12) form.cap = it }, uiResources.getString(R.string.fleet_goal_cap), Modifier.fillMaxWidth(), enabled = ready,
        supportingText = if (cap == null) range else uiResources.getString(R.string.fleet_goal_cap_sent, goalDollars(cap)),
        isError = !blank && cap == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    if (use?.paid == true) OrbitProblem(uiResources.getString(R.string.fleet_goal_paid), warning = true)
    DeskHint(uiResources.getString(R.string.fleet_goal_next))
    // The last words of a recording can still be on their way into the field.
    val start = form.ready()
    OrbitButton(uiResources.getString(R.string.fleet_goal_draft), { start?.let(draft) }, Modifier.fillMaxWidth(),
        enabled = ready && start != null && !speech.active)
}

/** The picture as it goes out, and the one model that gets it. */
@Composable
private fun DeskGoalShot(picture: DeskGoalPicture, project: DeskGoalProject?, ready: Boolean, remove: () -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val bitmap = remember(picture) { BitmapFactory.decodeByteArray(picture.jpeg, 0, picture.jpeg.size)?.asImageBitmap() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.s)) {
        DeskHeading(uiResources.getString(R.string.fleet_goal_shot))
        bitmap?.let {
            Image(it, uiResources.getString(R.string.fleet_goal_shot_shown), Modifier.heightIn(max = SHOT_HEIGHT).clip(OrbitTheme.shapes.m))
        }
        val look = project?.look
        if (look != null) DeskHint(uiResources.getString(R.string.fleet_goal_shot_look, uiResources.goalModel(look)))
        else if (project != null) OrbitProblem(uiResources.getString(R.string.fleet_goal_shot_blind), warning = true)
        DeskHint(uiResources.getString(R.string.fleet_goal_shot_help))
        OrbitButton(uiResources.getString(R.string.fleet_goal_shot_remove), remove, enabled = ready, style = OrbitButtonStyle.Secondary)
    }
}

@Composable
private fun DeskGoalProjects(form: DeskGoalForm, offer: DeskGoalOffer, ready: Boolean) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        DeskHeading(uiResources.getString(R.string.fleet_goal_project))
        if (offer.projects.isEmpty()) DeskHint(uiResources.getString(R.string.fleet_goal_no_projects))
        offer.projects.forEach { project ->
            val chosen = project == form.project
            val open = ready && project.use != null
            Row(
                Modifier.fillMaxWidth().orbitChoice(chosen, open) { form.choose(project) }.heightIn(min = space.row).padding(vertical = space.s),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)
            ) {
                RadioButton(chosen, null, enabled = open)
                Column(Modifier.weight(1f)) {
                    Text(project.folder.name, style = OrbitTheme.type.bodyLarge, color = if (project.use == null) OrbitTheme.colors.muted else OrbitTheme.colors.text)
                    if (project.use == null) DeskHint(uiResources.getString(R.string.fleet_goal_first_on_pc))
                    else if (project.use.defaults) DeskHint(uiResources.getString(R.string.fleet_goal_defaults))
                }
            }
        }
    }
}

@Composable
private fun DeskGoalModels(use: DeskGoalUse) {
    val uiResources = LocalResources.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        DeskHeading(uiResources.getString(R.string.fleet_goal_models))
        Text(uiResources.getString(R.string.fleet_goal_lead, uiResources.goalModel(use.lead)), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
        use.workers.forEach {
            Text(uiResources.getString(R.string.fleet_goal_worker, uiResources.goalModel(it)), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
        }
        DeskHint(uiResources.getString(R.string.fleet_goal_preset, presets[use.preset]?.let { uiResources.getString(it) } ?: use.preset))
        if (use.localFirst) DeskHint(uiResources.getString(R.string.fleet_goal_local_first))
        DeskHint(uiResources.getString(if (use.defaults) R.string.fleet_goal_defaults_help else R.string.fleet_goal_models_help))
    }
}

/** Names every copy that goes, and asks for it on its own. The goal's button never stands for this. */
@Composable
private fun DeskGoalClear(form: DeskGoalForm, last: DeskGoalLast, ready: Boolean) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.s)) {
        DeskHeading(uiResources.getString(R.string.fleet_goal_last))
        if (last.clear == null) {
            OrbitProblem(uiResources.getString(R.string.fleet_goal_last_on_pc), warning = true)
        } else {
            if (last.copies.isEmpty()) DeskHint(uiResources.getString(R.string.fleet_goal_last_none))
            else OrbitProblem(uiResources.getString(R.string.fleet_goal_last_copies), warning = true)
            last.copies.forEach { copy ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.xs)) {
                    Text(uiResources.getString(R.string.fleet_lead_task, copy.task, copy.name), style = OrbitTheme.type.titleSmall, color = OrbitTheme.colors.text)
                    if (copy.files == null) DeskHint(uiResources.getString(R.string.fleet_goal_copy_unread))
                    else {
                        DeskHint(uiResources.getQuantityString(R.plurals.fleet_goal_copy_files, copy.count, copy.count))
                        copy.files.forEach { DeskHint(it) }
                        val more = copy.count - copy.files.size
                        if (more > 0) DeskHint(uiResources.getQuantityString(R.plurals.fleet_goal_copy_more, more, more))
                    }
                }
            }
            if (last.branch.isNotBlank()) DeskHint(uiResources.getString(R.string.fleet_goal_branch_stays, last.branch))
            Row(Modifier.fillMaxWidth().heightIn(min = space.touch).orbitToggle(form.clearing, ready, Role.Checkbox) { form.agree(last, it) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
                Checkbox(form.clearing, null, enabled = ready)
                Text(uiResources.getString(if (last.copies.isEmpty()) R.string.fleet_goal_clear else R.string.fleet_goal_clear_copies),
                    Modifier.weight(1f), style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.text)
            }
        }
    }
}
