package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.desktop.DeskVault
import com.hydrogen.ai.desktop.PcModel
import com.hydrogen.ai.desktop.PcModelFailure
import com.hydrogen.ai.desktop.PcModelLink
import com.hydrogen.ai.desktop.PcModelList
import com.hydrogen.ai.model.PcServer
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.pcModelProblem
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the menus read the PC's models. Null means that no PC is paired, so nothing is shown or contacted. */
internal fun interface PcModelSource {
    suspend fun read(): Pair<String, PcModelList>?
}

internal val LocalPcModelSource = staticCompositionLocalOf<PcModelSource?> { null }

/** What a menu knows about the PC's models right now. */
internal class PcModelInventory {
    var paired by mutableStateOf(false)
    var pc by mutableStateOf<String?>(null)
    var list by mutableStateOf<PcModelList?>(null)
    var problem by mutableStateOf<PcModelFailure?>(null)
    var attempt by mutableIntStateOf(0)

    fun matches(query: String): List<PcModel> = list?.models.orEmpty().filter {
        it.model.contains(query.trim(), ignoreCase = true) || it.server.title.contains(query.trim(), ignoreCase = true)
    }
}

/** Asks the PC once when the menu opens. Closing the menu hangs up. */
@Composable
internal fun rememberPcModels(): PcModelInventory {
    val context = LocalContext.current.applicationContext
    val given = LocalPcModelSource.current
    val inventory = remember { PcModelInventory() }
    LaunchedEffect(inventory.attempt, given) {
        inventory.problem = null
        val source = given ?: withContext(Dispatchers.IO) {
            val vault = DeskVault(context)
            if (vault.hasPairing()) PcModelSource { PcModelLink(vault).use { info, client -> info.name to client.pcModels() } } else null
        }
        inventory.paired = source != null
        if (source == null) return@LaunchedEffect
        try {
            val answer = source.read()
            inventory.paired = answer != null
            inventory.pc = answer?.first
            inventory.list = answer?.second
        } catch (failure: PcModelFailure) {
            inventory.list = null
            inventory.problem = failure
        }
    }
    return inventory
}

private const val FIRST_ROWS = 6

/** The models in LM Studio and Ollama on the paired PC. Shows nothing until a PC is paired. */
@Composable
internal fun PcModelChoices(
    inventory: PcModelInventory, query: String, current: RelayConfig, enabled: Boolean, choose: (PcModel) -> Unit
) {
    if (!inventory.paired) return
    val resources = LocalResources.current
    var all by rememberSaveable { mutableStateOf(false) }
    val list = inventory.list
    val matches = inventory.matches(query)
    if (query.isNotBlank() && matches.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = OrbitTheme.space.s), verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
        Text(inventory.pc?.let { stringResource(R.string.pc_models_on, it) } ?: stringResource(R.string.pc_models_title),
            Modifier.semantics { heading() }, style = OrbitTheme.type.titleMedium)
        val problem = inventory.problem
        val status = when {
            problem != null -> pcModelProblem(resources, problem)
            list == null -> stringResource(R.string.pc_models_looking)
            list.models.isNotEmpty() -> null
            list.running.isEmpty() -> stringResource(R.string.pc_models_none_running)
            else -> stringResource(R.string.pc_models_none_installed)
        }
        if (status != null) {
            Text(status, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                style = OrbitTheme.type.bodyMedium, color = OrbitTheme.colors.muted)
            if (problem != null || list != null) {
                OrbitButton(stringResource(R.string.pc_models_retry), { inventory.list = null; inventory.attempt++ }, style = OrbitButtonStyle.Ghost)
            }
        }
        fun inUse(model: PcModel) = current.route == ProviderRoute.PC_MODEL &&
            PcServer.ofUrl(current.baseUrl) == model.server && current.modelId == model.model
        // The model in use stays in view when the list is shortened.
        val short = !all && query.isBlank() && matches.size > FIRST_ROWS
        val shown = if (short) matches.sortedByDescending(::inUse).take(FIRST_ROWS) else matches
        shown.forEach { model ->
            OrbitListRow(model.model, onClick = { choose(model) }, subtitle = model.server.title, enabled = enabled, selected = inUse(model))
        }
        if (short) OrbitButton(stringResource(R.string.pc_models_show_all, matches.size), { all = true }, style = OrbitButtonStyle.Ghost)
        if (matches.isNotEmpty() && query.isBlank()) {
            Text(stringResource(R.string.pc_models_note), style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
        }
    }
}

internal fun ChatViewModel.usePcModel(target: PcModel) {
    val config = uiState.value.relayConfig
    saveRelaySettings(ProviderRoute.PC_MODEL, target.server.url, target.model, null, config.maxContextTokensBudget,
        config.maxImagesPerRequest, config.streamingEnabled, config.rememberTokenInKeystore, false)
}
