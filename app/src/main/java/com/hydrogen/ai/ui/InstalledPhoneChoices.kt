package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.hydrogen.ai.ui.theme.OrbitIcons
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.R
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.PhoneModelFileUse
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.PhoneModelCandidate
import com.hydrogen.ai.model.offline.PhoneModelRatings
import com.hydrogen.ai.network.PhoneModelSpeedTest
import com.hydrogen.ai.ui.components.PhoneModelPriorityChooser
import com.hydrogen.ai.ui.components.PhoneModelRatingLines
import com.hydrogen.ai.ui.components.PhoneModelRecommendation as RankedPhoneRecommendation
import com.hydrogen.ai.network.NanoChatBackend
import com.hydrogen.ai.ondevice.MlKitPhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitDivider
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal data class PhoneInventory(val files: List<InstalledModel> = emptyList(), val nanoPossible: Boolean = false,
    val readError: Boolean = false,
    val candidates: List<PhoneModelCandidate> = emptyList(), val nanoMeasuredSpeed: Double? = null,
    val loaded: Boolean = true, val blockedDigests: Set<String> = emptySet()) {
    fun matches(file: InstalledModel, query: String) =
        file.file.contains(query, ignoreCase = true) || file.repo.contains(query, ignoreCase = true)
    fun matchCount(query: String) = files.count { matches(it, query) } +
        if (nanoPossible && "Gemini Nano".contains(query, ignoreCase = true)) 1 else 0
}

@Composable
internal fun rememberPhoneInventory(revision: Int = 0, replyBusy: Boolean = false): PhoneInventory {
    val ctx = LocalContext.current.applicationContext
    val life = LocalLifecycleOwner.current.lifecycle
    // Re-open the index after a reply finishes even while the picker stays on-screen.
    val inventory by produceState(PhoneInventory(loaded = false), ctx, life, revision to replyBusy) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            ModelStore.changes.collectLatest {
                value = withContext(Dispatchers.IO) {
                    val possible = MlKitPhoneModel.mayBeSupported(ctx)
                    try {
                        val installed = ModelStore(ctx.filesDir).availableFiles()
                        val facts = installedPhoneCandidates(ctx, installed)
                        PhoneInventory(installed.map { it.first }, possible,
                            candidates = facts.candidates, blockedDigests = facts.blockedDigests,
                            nanoMeasuredSpeed = if (possible) PhoneModelSpeedTest.measuredNano(ctx) else null)
                    } catch (_: IOException) { PhoneInventory(nanoPossible = possible, readError = true) }
                }
            }
        }
    }
    return inventory
}

/** Visible even on an empty install: picking a preference does not require selecting or downloading a model. */
@Composable
internal fun PhonePrioritySummary(inventory: PhoneInventory, soc: String? = phoneRatingSoc()) {
    val (priority, changePriority) = rememberPhoneModelPriority()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
        if (inventory.loaded && !inventory.readError) {
            val recommended = remember(inventory.candidates, priority, soc) { PhoneModelRatings.recommend(inventory.candidates, priority, soc) }
            val name = recommended?.id?.let { id -> inventory.files.firstOrNull { "gguf:${it.sha256}" == id }?.file }
            RankedPhoneRecommendation(name, priority, tight = recommended?.fit == FitVerdict.TIGHT)
        }
        PhoneModelPriorityChooser(priority, changePriority)
    }
}

@Composable
internal fun InstalledPhoneChoices(inventory: PhoneInventory, query: String, selected: String, allowRemoval: Boolean, onRemoved: () -> Unit, choose: (String) -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val life = LocalLifecycleOwner.current.lifecycle
    var problem by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val speedChecks = rememberPickerSpeedChecks()
    val soc = phoneRatingSoc()
    if (check) OrbitDialog(title = "Gemini Nano", onDismiss = { check = false },
        confirm = OrbitDialogAction(stringResource(R.string.first_phone_check)) {
            check = false
            checking = true
            scope.launch {
                try {
                    if (!life.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                    val status = MlKitPhoneModel(ctx) { life.currentState.isAtLeast(Lifecycle.State.STARTED) }.use { it.status() }
                    if (life.currentState.isAtLeast(Lifecycle.State.STARTED) && status == PhoneModelStatus.AVAILABLE &&
                        withContext(Dispatchers.IO) { NanoChatBackend.allow(ctx) }) {
                        if (life.currentState.isAtLeast(Lifecycle.State.STARTED)) choose("nano")
                    } else problem = R.string.first_phone_unavailable
                } finally { checking = false }
            }
        }, dismiss = OrbitDialogAction(stringResource(R.string.saved_prompts_cancel)) { check = false }
    ) { Text(stringResource(R.string.first_phone_notice)) }
    var pending by remember { mutableStateOf<InstalledModel?>(null) }
    pending?.let { model ->
        OrbitDialog(title = stringResource(R.string.offline_remove_title, model.file),
            onDismiss = { if (!removing) pending = null },
            confirm = OrbitDialogAction(stringResource(R.string.offline_remove_confirm),
                enabled = allowRemoval && !removing, destructive = true) {
                removing = true
                scope.launch {
                    try {
                        val removed = withContext(Dispatchers.IO) {
                            ModelStore(ctx.filesDir).remove(model) { PhoneModelFileUse.clearReceipt(ctx, it) }
                        }
                        if (!removed) problem = R.string.offline_remove_changed
                        onRemoved()
                    } catch (_: IOException) { problem = R.string.offline_remove_failed }
                    finally { removing = false; pending = null }
                }
            },
            dismiss = OrbitDialogAction(stringResource(R.string.saved_prompts_cancel), enabled = !removing) { pending = null }
        ) { Text(stringResource(R.string.offline_remove_notice)) }
    }
    val candidatesById = remember(inventory.candidates) { inventory.candidates.associateBy { it.id } }
    val showNano = inventory.nanoPossible && "Gemini Nano".contains(query, ignoreCase = true)
    val matching = inventory.files.filter { inventory.matches(it, query) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)) {
        if (query.isBlank()) PhonePrioritySummary(inventory, soc)
        if (showNano) {
            PhoneChoiceDetails(
                title = {
                    OrbitListRow("Gemini Nano", subtitle = stringResource(R.string.first_phone_notice),
                        selected = selected == "nano", enabled = allowRemoval && !checking && !removing && speedChecks.running == null,
                        onClick = { check = true })
                },
                details = {
                    // The system model does not publish its weight size, quantization or parameter count.
                    val nano = PhoneModelCandidate("nano", null, null, null, null, inventory.nanoMeasuredSpeed)
                    PhoneModelRatingLines(PhoneModelRatings.rate(nano, soc))
                    if (selected == "nano" || inventory.nanoMeasuredSpeed != null) {
                        TestInstalledPhoneSpeed("nano", "Gemini Nano", speedChecks, allowRemoval && !checking && !removing, onRemoved)
                    }
                }
            )
        }
        matching.forEachIndexed { index, file ->
            val id = "gguf:${file.sha256}"
            key(id) {
                if (showNano || index > 0) OrbitDivider()
                PhoneChoiceDetails(
                    title = {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            OrbitListRow(file.file, selected = selected == id, modifier = Modifier.weight(1f),
                                enabled = allowRemoval && !removing && !checking && speedChecks.running == null, subtitle = stringResource(
                                    R.string.offline_picker_file, android.text.format.Formatter.formatShortFileSize(ctx, file.size)
                                ), onClick = { choose(id) })
                            IconButton(enabled = allowRemoval && !removing && !checking && speedChecks.running == null,
                                onClick = { pending = file }) {
                                Icon(OrbitIcons.Delete, contentDescription = stringResource(R.string.offline_remove_title, file.file))
                            }
                        }
                    },
                    details = {
                        val candidate = candidatesById[id] ?: PhoneModelCandidate(id, null, file.size, file.parameters,
                            file.quant, file.measuredWordsPerSecond, file.activeParameters)
                        PhoneModelRatingLines(PhoneModelRatings.rate(candidate, soc))
                        if (file.sha256 in inventory.blockedDigests) {
                            OrbitProblem(stringResource(R.string.offline_load_stopped), warning = true,
                                style = OrbitTheme.type.bodySmall)
                        } else {
                            val fit = when (candidate.fit) {
                                FitVerdict.RUNS_WELL -> R.string.phone_model_fit_runs_well
                                FitVerdict.TIGHT -> R.string.phone_model_fit_tight
                                FitVerdict.WONT_FIT -> R.string.phone_model_fit_wont_fit
                                null -> R.string.phone_rating_fit_unknown
                            }
                            Text(stringResource(fit), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
                        }
                        val canTry = candidate.fit == FitVerdict.RUNS_WELL || candidate.fit == FitVerdict.TIGHT
                        TestInstalledPhoneSpeed(id, file.file, speedChecks, allowRemoval && !removing && !checking && canTry, onRemoved)
                    }
                )
            }
        }
        if (inventory.readError) Text(stringResource(R.string.offline_storage))
        problem?.let { Text(stringResource(it)) }
    }
}

/** Keep each model's own measurements and actions aligned with its row title, without nesting another card. */
@Composable
private fun PhoneChoiceDetails(title: @Composable () -> Unit, details: @Composable () -> Unit) {
    val space = OrbitTheme.space
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(space.s)) {
        title()
        Column(Modifier.fillMaxWidth().padding(horizontal = space.l), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            details()
        }
    }
}

/** Human-readable active file. The conversation and route keep the complete content identifier. */
@Composable
internal fun offlinePickerName(id: String): String {
    if (id == "nano") return "Gemini Nano"
    val ctx = LocalContext.current.applicationContext
    val fallback = stringResource(R.string.offline_picker_model)
    val title by produceState(fallback, id, ctx, fallback) {
        val name = withContext(Dispatchers.IO) {
            try { ModelStore(ctx.filesDir).available().find { "gguf:${it.sha256}" == id }?.file }
            catch (_: IOException) { null }
        }
        value = name ?: fallback
    }
    return title
}
