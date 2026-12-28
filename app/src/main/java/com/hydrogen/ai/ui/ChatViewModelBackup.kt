package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.BackupCopies
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.model.Conversation
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Importing chats, and restoring them from a backup.

internal fun ChatViewModel.historyForImport(): List<Conversation>? {
    val state = _uiState.value
    return if (savingHistory != 0 || restoringBackup || backupExport.active || state.isLoading ||
        state.isDeletingLocalData || state.isSending) null else state.conversations
}

/** The saved chats for an online backup, or null while they are changing. */
internal fun ChatViewModel.chatsForBackup(): List<Conversation>? = if (historyImport.active) null else historyForImport()

internal suspend fun ChatViewModel.saveImportedChats(batch: ChatHistoryImport.Batch): Boolean = historySaveLock.withLock {
    if (historyForImport() !== batch.before) return@withLock false
    if (!persistConversations(batch.merged) || _uiState.value.isDeletingLocalData) return@withLock false
    // A new send can already be visible while its write waits behind the import.
    _uiState.update { live ->
        val updated = if (live.conversations === batch.before) batch.merged
            else ChatBackupCodec.merge(live.conversations, batch.additions).conversations
        live.copy(conversations = updated)
    }
    batch.additions.forEach { discardedDraftIds.remove(it.id) }
    true
}

/** Every saved chat as one readable Markdown file (newest first); empty when there is nothing to export. */
fun ChatViewModel.exportAllMarkdown(): String =
    com.hydrogen.ai.model.ConversationMarkdownExporter.exportAll(_uiState.value.savedConversations)

/** The picker has returned a document. Read, validate and merge against a fixed history off the UI thread. */
internal fun ChatViewModel.importBackup(
    open: () -> InputStream?,
    review: suspend (RestorePreview) -> RestoreChoice? = this::askBeforeRestore,
    onResult: (String) -> Unit
): Job = viewModelScope.launch {
    val before = _uiState.value
    if (restoringBackup || backupExport.active || historyImport.active ||
        before.isLoading || before.isDeletingLocalData || before.isSending) {
        onResult("Wait for your chats to finish updating, then restore again.")
        return@launch
    }
    restoringBackup = true
    try {
        restoreBackup(before.conversations, open, review)?.let(onResult)
    } finally {
        restoringBackup = false
    }
}

private suspend fun ChatViewModel.askBeforeRestore(preview: RestorePreview): RestoreChoice? {
    val question = RestoreReview(preview)
    _restoreReview.value = question
    return try {
        question.answer.await()
    } finally {
        _restoreReview.value = null
    }
}

/** Null when the person looked at the preview and chose not to restore. */
private suspend fun ChatViewModel.restoreBackup(
    existing: List<Conversation>,
    open: () -> InputStream?,
    review: suspend (RestorePreview) -> RestoreChoice?
): String? {
    val readError = "Couldn’t read the backup. Choose a different file."
    val changed = "Your chats changed. Check your history before restoring again."
    fun stillCurrent(): Boolean {
        val current = _uiState.value
        return !current.isDeletingLocalData && !current.isSending && current.conversations === existing
    }
    val (merged, fuller, preview) = try {
        val decoded = withContext(Dispatchers.IO) {
            when (val document = open()?.use(ChatBackupCodec::readText)) {
                is ChatBackupCodec.ReadResult.Success -> ChatBackupCodec.decode(document.text)
                is ChatBackupCodec.ReadResult.Failure -> ChatBackupCodec.DecodeResult.Failure(document.reason)
                null -> ChatBackupCodec.DecodeResult.Failure(readError)
            }
        }
        when (decoded) {
            is ChatBackupCodec.DecodeResult.Failure -> return decoded.reason
            is ChatBackupCodec.DecodeResult.Success -> withContext(Dispatchers.Default) {
                val merged = ChatBackupCodec.merge(existing, decoded.conversations)
                val fuller = BackupCopies.find(merged.conversations, decoded.conversations,
                    existing.mapTo(HashSet()) { it.id })
                Triple(merged, fuller, RestorePreview.of(existing, decoded, merged, fuller))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return readError
    } catch (_: OutOfMemoryError) {
        return "Not enough memory to restore. Close other apps and try again."
    }
    if (!stillCurrent()) return changed
    // With nothing to add, the preview says why. Restore is offered only when there is something to restore.
    val choice = review(preview) ?: return null
    val copies = choice.copySuffix?.let { suffix -> fuller.map { BackupCopies.copyOf(it, suffix, clock()) } }.orEmpty()
    if (merged.added == 0 && copies.isEmpty()) return null
    val restored = if (copies.isEmpty()) merged else ChatBackupCodec.merge(merged.conversations, copies)
    historySaveLock.withLock {
        if (!stillCurrent()) return changed
        if (!persistConversations(restored.conversations)) {
            return "Couldn’t save the restored chats. Check your storage and try again."
        }
        if (!stillCurrent()) return changed
        // A chat deleted earlier in this session can come back; its new draft must be saved again.
        val here = existing.mapTo(HashSet()) { it.id }
        restored.conversations.forEach { if (it.id !in here) discardedDraftIds.remove(it.id) }
        _uiState.update { it.copy(conversations = restored.conversations) }
    }
    val copied = when (copies.size) {
        0 -> ""
        1 -> "Added 1 copy from the backup."
        else -> "Added ${copies.size} copies from the backup."
    }
    if (merged.added == 0) return copied
    val count = if (merged.added == 1) "1 chat" else "${merged.added} chats"
    return "Restored $count." + (if (merged.skipped > 0) " ${merged.skipped} already on this phone." else "") +
        (if (copied.isEmpty()) "" else " $copied")
}
