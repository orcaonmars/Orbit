package com.hydrogen.ai.model.offline

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.hydrogen.ai.ui.launchOrSay
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Returning from the picker never uploads the document or retains a URI grant. */
@Composable
internal fun rememberModelDocumentPicker(onFinished: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    val callback = rememberUpdatedState(onFinished)
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) { readChosenModel(context, uri) { ensureActive() } }; true
            } catch (e: CancellationException) { throw e }
            catch (_: IOException) { false }
            catch (_: SecurityException) { false }
            catch (_: IllegalArgumentException) { false }
            callback.value(ok)
        }
    }
    return { launcher.launchOrSay(arrayOf("*/*")) }
}

private fun readChosenModel(context: Context, uri: Uri, active: () -> Unit): InstalledModel {
    require(uri.scheme == "content")
    val resolver = context.contentResolver
    val details = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
        if (!row.moveToFirst()) return@use null
        val name = row.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val size = row.getColumnIndex(OpenableColumns.SIZE)
        (if (name < 0 || row.isNull(name)) null else row.getString(name)) to
            (if (size < 0 || row.isNull(size)) null else row.getLong(size).takeIf { it >= 0 })
    }
    return LocalFileImport(context.filesDir, clearLoadMarker = { PhoneModelFileUse.clearReceipt(context, it) }).importFile(details?.first ?: "model.gguf", details?.second,
        { resolver.openInputStream(uri) ?: throw IOException("Unreadable document") }, active)
}
