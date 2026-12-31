package com.hydrogen.ai.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.hydrogen.ai.model.offline.ModelStore
import com.hydrogen.ai.network.NanoChatBackend
import com.hydrogen.ai.ondevice.MlKitPhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitListRow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal data class PhoneInventory(val files: List<InstalledModel> = emptyList(), val nanoPossible: Boolean = false,
    val readError: Boolean = false) {
    fun matches(file: InstalledModel, query: String) =
        file.file.contains(query, ignoreCase = true) || file.repo.contains(query, ignoreCase = true)
    fun matchCount(query: String) = files.count { matches(it, query) } +
        if (nanoPossible && "Gemini Nano".contains(query, ignoreCase = true)) 1 else 0
}

@Composable
internal fun rememberPhoneInventory(): PhoneInventory {
    val ctx = LocalContext.current.applicationContext
    val life = LocalLifecycleOwner.current.lifecycle
    val inventory by produceState(PhoneInventory(), ctx, life) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = withContext(Dispatchers.IO) {
                val possible = MlKitPhoneModel.mayBeSupported(ctx)
                try { PhoneInventory(ModelStore(ctx.filesDir).available(), possible) }
                catch (_: IOException) { PhoneInventory(nanoPossible = possible, readError = true) }
            }
            awaitCancellation()
        }
    }
    return inventory
}

@Composable
internal fun InstalledPhoneChoices(inventory: PhoneInventory, query: String, selected: String, choose: (String) -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val life = LocalLifecycleOwner.current.lifecycle
    var problem by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    if (inventory.nanoPossible && "Gemini Nano".contains(query, ignoreCase = true)) {
        OrbitListRow("Gemini Nano", subtitle = stringResource(R.string.first_phone_notice),
            selected = selected == "nano", enabled = !checking, onClick = { check = true })
    }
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
    inventory.files.filter { inventory.matches(it, query) }
        .forEach { file ->
            OrbitListRow(file.file, selected = selected == "gguf:${file.sha256}", subtitle = stringResource(R.string.offline_picker_file,
                android.text.format.Formatter.formatShortFileSize(ctx, file.size)), onClick = { choose("gguf:${file.sha256}") })
        }
    if (inventory.readError) Text(stringResource(R.string.offline_storage))
    problem?.let { Text(stringResource(it)) }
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
