package com.hydrogen.ai.ui

import android.content.res.Resources
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.hydrogen.ai.data.SavedConnectionStore
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedConnections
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
    ConnectionSwitcherSheet(
        current = state.relayConfig,
        connections = saved.list,
        loading = saved.loading,
        problem = saved.issue,
        onRetry = { saved.attempt++ },
        onSwitch = onSwitch,
        onKeepCurrent = viewModel::keepCurrentConnection,
        onRemove = { target, replacement ->
            // Switch away first, so the list never loses the model that is in use.
            if (replacement != null) onSwitch(replacement)
            saved.update({ SavedConnections.remove(it, target) })
        },
        onRemoveProvider = { models, replacement ->
            val server = models.firstOrNull() ?: return@ConnectionSwitcherSheet
            if (replacement != null) onSwitch(replacement)
            // The view model refuses to clear the key of the service in use, so this only runs after the switch.
            viewModel.deleteProviderCredential(server.route, server.baseUrl)
            saved.update({ SavedConnections.removeServer(it, server) }) {
                Toast.makeText(context, uiResources.getString(R.string.ui_provider_deleted), Toast.LENGTH_SHORT).show()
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
        AlertDialog(
            onDismissRequest = { saved.renaming = null },
            title = { Text(uiResources.getString(R.string.ui_name_this_connection)) },
            text = {
                OutlinedTextField(
                    value = saved.newName,
                    onValueChange = { saved.newName = it.take(SavedConnections.MAX_LABEL) },
                    label = { Text(uiResources.getString(R.string.ui_nickname_optional)) },
                    placeholder = { Text(ModelDisplayName.of(target.modelId)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val label = saved.newName
                    saved.update({ SavedConnections.rename(it, target, label) })
                    saved.renaming = null
                }) { Text(uiResources.getString(R.string.ui_save_name)) }
            },
            dismissButton = {
                TextButton(onClick = { saved.renaming = null }) { Text(uiResources.getString(R.string.saved_prompts_cancel)) }
            }
        )
    }
}
