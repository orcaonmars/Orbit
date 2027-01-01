package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNotices
import com.hydrogen.ai.ui.components.OrbitTextField
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R
import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.data.SavedConnectionStore
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every working server + model is remembered (never its key) so the switcher can jump back to it. */
internal class SavedModels(
    private val store: SavedConnectionStore,
    private val scope: CoroutineScope,
    private val resources: () -> Resources
) {
    var list by mutableStateOf<List<SavedConnection>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var issue by mutableStateOf<String?>(null)
        private set
    var attempt by mutableIntStateOf(0)
    var renaming by mutableStateOf<SavedConnection?>(null)
    var newName by mutableStateOf("")

    suspend fun remember(config: RelayConfig, hasToken: Boolean) {
        loading = true
        issue = null
        val current = SavedConnections.from(config, hasToken, System.currentTimeMillis())
        val loaded = withContext(Dispatchers.IO) {
            if (current == null) store.readForDisplay()
            else runCatching { store.update(requireReadable = true) { SavedConnections.remember(it, current) } }.getOrNull()
        }
        if (loaded != null) list = loaded else {
            issue = if (current == null) resources().getString(R.string.locale_couldn_t_open_saved_models_try_loading_them)
                else "Couldn’t remember this model. Check your phone’s storage."
            if (current != null) list = SavedConnections.remember(list, current)
        }
        loading = false
    }

    fun update(transform: (List<SavedConnection>) -> List<SavedConnection>, onSaved: () -> Unit = {}) {
        scope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching { store.update(requireReadable = true, transform = transform) }.getOrNull()
            }
            if (updated == null) {
                issue = resources().getString(R.string.locale_couldn_t_update_saved_models_check_your_storage)
            } else {
                issue = null
                list = updated
                onSaved()
            }
        }
    }

    /** [onServerUnused] runs once the list is saved and no model left in it could use the key saved for this server. */
    fun remove(target: SavedConnection, onServerUnused: () -> Unit) {
        update({ SavedConnections.remove(it, target) }) { if (list.none { sharesKey(it, target) }) onServerUnused() }
    }

    fun deleteFile() = store.deleteAll()

    fun clear() { list = emptyList() }
}

@Composable
internal fun rememberSavedModels(state: ChatUiState): SavedModels {
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val scope = rememberCoroutineScope()
    val saved = remember(context) {
        SavedModels(SavedConnectionStore(File(context.filesDir, "hydrogen_connections.json")), scope) { resources }
    }
    LaunchedEffect(state.relayConfig, state.hasToken, state.isDeletingLocalData, saved.attempt) {
        if (!state.isDeletingLocalData) saved.remember(state.relayConfig, state.hasToken)
    }
    return saved
}

/** Whether both models are reached with the same saved key. */
internal fun sharesKey(a: SavedConnection, b: SavedConnection): Boolean {
    if (SavedConnections.sameServer(a, b)) return true
    return keyBinding(a)?.let { it == keyBinding(b) } == true
}

private fun keyBinding(of: SavedConnection): String? =
    CredentialBinding.forConfig(RelayConfig(route = of.route, baseUrl = of.baseUrl, modelId = of.modelId))

/** Whether [target] is the last model in [list] that could use the key saved for its server. */
internal fun takesKeyAlong(target: SavedConnection, list: List<SavedConnection>): Boolean =
    keyBinding(target) != null && list.none { !it.sameTarget(target) && sharesKey(it, target) }

/** Points the chat at a saved model; the key bound to that exact service is loaded by the view model. */
internal fun ChatViewModel.useSavedModel(target: SavedConnection) {
    val cfg = uiState.value.relayConfig
    // token = null: the ViewModel loads the key bound to this exact service/endpoint.
    saveRelaySettings(
        target.route,
        target.baseUrl,
        target.modelId,
        null,
        cfg.maxContextTokensBudget,
        cfg.maxImagesPerRequest,
        cfg.streamingEnabled,
        cfg.rememberTokenInKeystore,
        target.webSearchEnabled,
        reasoningMode = target.reasoningMode,
        openAiProtocol = target.openAiProtocol
    )
}

@Composable
internal fun SavedModelSwitcher(
    viewModel: ChatViewModel,
    state: ChatUiState,
    saved: SavedModels,
    onSwitch: (SavedConnection) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    var revision by remember { mutableIntStateOf(0) }
    val phoneBusy = state.isSending || state.isDeletingLocalData
    val phone = rememberPhoneInventory(revision, replyBusy = phoneBusy)
    val pc = rememberPcModels()
    ConnectionSwitcherSheet(
        current = state.relayConfig,
        phoneMatches = { query -> phone.matchCount(query) + pc.matches(query).size },
        connections = saved.list,
        phoneModels = { query ->
            PcModelChoices(pc, query, state.relayConfig, enabled = !phoneBusy) { target ->
                viewModel.usePcModel(target)
                onDismiss()
            }
            if (query.isBlank()) PhoneBrowserEntry(enabled = !phoneBusy)
            InstalledPhoneChoices(phone, query, state.relayConfig.modelId, allowRemoval = !phoneBusy,
                onRemoved = { revision++ }) { id ->
                val cfg = state.relayConfig
                viewModel.saveRelaySettings(com.hydrogen.ai.model.ProviderRoute.LOCAL_OFFLINE, "", id, null,
                    cfg.maxContextTokensBudget, cfg.maxImagesPerRequest, cfg.streamingEnabled, cfg.rememberTokenInKeystore, false)
                onDismiss()
            }
        },
        loading = saved.loading,
        problem = saved.issue,
        onRetry = { saved.attempt++ },
        onSwitch = onSwitch,
        onKeepCurrent = viewModel::keepCurrentConnection,
        onRemove = { target, replacement ->
            // Switch away first, so the list never loses the model that is in use.
            if (replacement != null) onSwitch(replacement)
            saved.remove(target) { viewModel.deleteProviderCredential(target.route, target.baseUrl) }
        },
        onRemoveProvider = { models, replacement ->
            val server = models.firstOrNull() ?: return@ConnectionSwitcherSheet
            if (replacement != null) onSwitch(replacement)
            // The view model refuses to clear the key of the service in use, so this only runs after the switch.
            viewModel.deleteProviderCredential(server.route, server.baseUrl)
            saved.update({ SavedConnections.removeServer(it, server) }) {
                OrbitNotices.show(uiResources.getString(R.string.ui_provider_deleted))
            }
        },
        onPin = { target ->
            saved.update({ SavedConnections.setPinned(it, target, !target.pinned) })
        },
        onHide = { target ->
            saved.update({ SavedConnections.setHidden(it, target, !target.hidden) })
        },
        onRename = { target ->
            saved.renaming = target
            saved.newName = target.label
        },
        onOpenSettings = onOpenSettings,
        onDismiss = onDismiss
    )
}

@Composable
internal fun RenameSavedModelDialog(saved: SavedModels) {
    val uiResources = LocalResources.current
    saved.renaming?.let { target ->
        OrbitDialog(
            title = uiResources.getString(R.string.ui_name_this_connection),
            onDismiss = { saved.renaming = null },
            confirm = OrbitDialogAction(uiResources.getString(R.string.ui_save_name)) {
                val label = saved.newName
                saved.update({ SavedConnections.rename(it, target, label) })
                saved.renaming = null
            },
            dismiss = OrbitDialogAction(uiResources.getString(R.string.saved_prompts_cancel)) { saved.renaming = null }
        ) {
            OrbitTextField(
                value = saved.newName,
                onValueChange = { saved.newName = it.take(SavedConnections.MAX_LABEL) },
                label = uiResources.getString(R.string.ui_nickname_optional),
                placeholder = ModelDisplayName.of(target.modelId),
                singleLine = true
            )
        }
    }
}
