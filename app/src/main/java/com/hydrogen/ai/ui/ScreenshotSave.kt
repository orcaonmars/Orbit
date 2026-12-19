package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.data.ChatBackupFile
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.model.ScreenshotResults
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lives only inside the exact visible review. A changed reply or a recreated picker cannot authorize a save. */
@Composable
internal fun ScreenshotSaveButton(result: ScreenshotResults) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val csv = result.preset == ScreenshotPreset.RECEIPTS
    val contract = remember(csv) { ActivityResultContracts.CreateDocument(if (csv) "text/csv" else "text/plain") }
    var picking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        if (!picking) return@rememberLauncherForActivityResult
        picking = false
        if (uri == null) return@rememberLauncherForActivityResult
        if (!isExternalDocument(uri, context.packageName) ||
            !ShareIntentParser.isAcceptableStream(uri.toString(), context.packageName)) {
            notice = uiResources.getString(R.string.ui_choose_another_location)
            return@rememberLauncherForActivityResult
        }
        saving = true
        scope.launch {
            val resolver = context.contentResolver
            val verified = try {
                withContext(Dispatchers.IO) {
                    val file = ChatBackupFile.Ready(listOf(result.exportText().toByteArray(Charsets.UTF_8)))
                    file.writeVerified(
                        output = { ensureActive(); resolver.openOutputStream(uri, "wt") },
                        readBack = { resolver.openInputStream(uri) }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                saving = false
            }
            notice = if (verified) uiResources.getString(R.string.ui_file_saved) else uiResources.getString(R.string.ui_couldn_t_verify_the_file_try_another_location)
        }
    }
    notice?.let { Text(it, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = OrbitTheme.type.bodySmall) }
    OrbitButton(if (saving) uiResources.getString(R.string.ui_saving) else if (csv) uiResources.getString(R.string.ui_save_csv) else uiResources.getString(R.string.ui_save_text), {
        if (!picking && !saving) {
            picking = true
            notice = null
            try {
                picker.launch(result.preset.fileName)
            } catch (_: RuntimeException) {
                picking = false
                notice = uiResources.getString(R.string.ui_couldn_t_open_the_file_picker)
            }
        }
    }, Modifier.fillMaxWidth(), enabled = !picking && !saving)
}
