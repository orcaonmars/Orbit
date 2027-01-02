package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNotices
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.FileProvider
import com.hydrogen.ai.R
import com.hydrogen.ai.data.DocumentImportResult
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.LocalAttachmentStorage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// The phone's own screens for adding something to a chat: photos, the camera, files, and a backup to restore.

/** Opens a picker. False, with a notice, on a phone that has none or doesn't allow it. */
internal fun <I> ActivityResultLauncher<I>.launchOrSay(input: I): Boolean = try {
    launch(input)
    true
} catch (_: ActivityNotFoundException) {
    OrbitNotices.show(R.string.ui_no_file_picker_is_available_on_this_phone)
    false
}

internal class ChatPickers(
    val photos: () -> Unit,
    /** Null on devices without a camera app to take photos with. */
    val camera: (() -> Unit)?,
    val files: () -> Unit
)

/**
 * Adds picked or shared files to the draft of [targetId]: a document's words, a scanned PDF's pages or a picture. Nothing is
 * sent. With [intoDraft] a message being edited is left alone.
 */
internal suspend fun importDocuments(
    context: Context, uris: List<Uri>, targetId: String, viewModel: ChatViewModel,
    documentImporter: DocumentImporter, attachmentStorage: LocalAttachmentStorage, intoDraft: Boolean = false
) {
    val uiResources = context.resources
    val chosen = uris.take(6)
    val notices = mutableListOf<String>()
    if (uris.size > chosen.size) {
        notices += uiResources.getString(R.string.locale_only_the_first_6_documents_were_imported_select)
    }
    var importedCount = 0
    for (uri in chosen) {
        // Page images no longer have to fit the service's per-message limit: past it, Orbit reads a
        // message's pictures in parts before answering. Each PDF still renders at most its page limit.
        val remainingImages = com.hydrogen.ai.model.FileAttachPolicy.MAX_PDF_PAGES
        when (val result = documentImporter.import(context, uri, remainingImages.coerceAtLeast(1))) {
            is DocumentImportResult.Text -> {
                if (viewModel.appendImportedText(targetId, result.draftText, intoDraft)) importedCount++
                else notices += uiResources.getString(R.string.locale_the_original_chat_no_longer_exists_document_not)
                if (result.truncated) notices += uiResources.getString(R.string.locale_only_the_beginning_was_added, result.displayName)
            }
            is DocumentImportResult.Images -> {
                if (remainingImages <= 0) {
                    result.items.forEach { attachmentStorage.deleteIfOwned(it.localUri) }
                    notices += uiResources.getString(R.string.locale_pdf_image_limit_reached_no_pages_attached)
                } else {
                    val accepted = result.items.take(remainingImages).count { viewModel.addStagedAttachment(it, targetId, intoDraft) }
                    result.items.drop(remainingImages).forEach { attachmentStorage.deleteIfOwned(it.localUri) }
                    if (accepted > 0) importedCount++ else notices += uiResources.getString(R.string.locale_the_original_chat_no_longer_exists_pages_not)
                    if (result.totalPages > result.items.size || result.items.size > remainingImages) {
                        notices += uiResources.getString(R.string.locale_some_pdf_pages_were_omitted_check_the_attachment)
                    }
                }
            }
            is DocumentImportResult.Failure -> {
                viewModel.reportAttachmentImportFailure(result.reason)
                notices += uiResources.getString(R.string.locale_a_selected_document_could_not_be_imported)
            }
        }
    }
    if (importedCount > 0) {
        notices.add(0, uiResources.getString(R.string.locale_document_s_added_to_the_draft_review_before, importedCount))
    }
    if (notices.isNotEmpty()) {
        OrbitNotices.show(notices.take(3).joinToString("\n"))
    }
}

/** What comes back goes to the chat that was open when the picker was opened. */
@Composable
internal fun rememberChatPickers(
    viewModel: ChatViewModel,
    attachmentStorage: LocalAttachmentStorage,
    documentImporter: DocumentImporter
): ChatPickers {
    val context = LocalContext.current
    val app = context.applicationContext
    val uiResources = LocalResources.current
    val scope = rememberCoroutineScope()
    var pendingImageChat by rememberSaveable { mutableStateOf<String?>(null) }
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        val targetId = pendingImageChat
        pendingImageChat = null
        if (uris.isNotEmpty() && targetId != null) {
            viewModel.importPhotos(targetId, uris.size) { index ->
                attachmentStorage.importContentUri(app, uris[index])
            }
        }
    }
    val pickImages: () -> Unit = {
        pendingImageChat = viewModel.uiState.value.activeConversationId
        if (pendingImageChat != null && !imagePicker.launchOrSay("image/*")) pendingImageChat = null
    }
    // "Camera": the phone's camera app saves into one temporary cache file that we hand it through
    // FileProvider; the photo is then copied into Hydrogen's attachment folder like a picked image
    // and the temporary file is deleted. Hydrogen never opens the camera itself (no CAMERA permission).
    val cameraAvailable = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraChat by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val path = pendingCameraPath ?: return@rememberLauncherForActivityResult
        val targetId = pendingCameraChat
        pendingCameraPath = null
        pendingCameraChat = null
        val photo = File(path)
        if (saved && photo.length() > 0L && targetId != null) {
            val name = "photo_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val copy = viewModel.importPhotos(targetId, 1) {
                attachmentStorage.importFromStream(
                    displayName = name,
                    mimeType = "image/jpeg",
                    reportedSizeBytes = photo.length(),
                    openInput = { photo.inputStream() }
                )
            }
            copy.invokeOnCompletion { runCatching { photo.delete() } }
        } else {
            scope.launch(Dispatchers.IO) { photo.delete() }
        }
    }
    val takePhoto: () -> Unit = {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        // Leftovers from a capture the system abandoned (process death mid-camera) are removed here.
        // A recent capture can still be queued behind a large selection.
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraChat = viewModel.uiState.value.activeConversationId
        pendingCameraPath = file.absolutePath
        try {
            cameraLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingCameraPath = null
            pendingCameraChat = null
            file.delete()
            OrbitNotices.show(uiResources.getString(R.string.ui_no_camera_app_found))
        }
    }
    // Selected documents stay on this device until the user taps Send.
    var pendingFileChat by rememberSaveable { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val targetId = pendingFileChat
        pendingFileChat = null
        if (uris.isNotEmpty() && targetId != null) {
            scope.launch {
                importDocuments(context, uris, targetId, viewModel, documentImporter, attachmentStorage)
            }
        }
    }
    return ChatPickers(pickImages, if (cameraAvailable) takePhoto else null) {
        pendingFileChat = viewModel.uiState.value.activeConversationId
        if (pendingFileChat != null && !filePicker.launchOrSay(arrayOf("*/*"))) pendingFileChat = null
    }
}

/** Settings > Restore: choose a backup, which then opens the restore preview. */
@Composable
internal fun rememberBackupPicker(viewModel: ChatViewModel, copy: ProviderCopy): () -> Unit {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val backupImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val app = context.applicationContext
            if (!isExternalDocument(uri, app.packageName)) {
                OrbitNotices.show(uiResources.getString(R.string.ui_choose_an_orbit_backup_from_your_files))
            } else {
                viewModel.importBackup({ app.contentResolver.openInputStream(uri) }) { message ->
                    OrbitNotices.show(copy.restoreResult(message))
                }
            }
        }
    }
    return {
        try {
            backupImporter.launch(arrayOf("application/json", "text/plain"))
        } catch (_: RuntimeException) {
            OrbitNotices.show(uiResources.getString(R.string.ui_couldn_t_open_the_file_picker_try_again))
        }
    }
}
