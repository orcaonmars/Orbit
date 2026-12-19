package com.hydrogen.ai.ui

import com.hydrogen.ai.R

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.ChatBackupFile
import com.hydrogen.ai.model.Conversation
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owned by the chat ViewModel across rotation. Nothing goes into saved state or a temporary file. */
internal class ChatBackupExport(
    private val state: () -> ChatUiState,
    private val restoring: () -> Boolean = { false },
    private val clock: () -> Long
) {
    private class Pending(val source: List<Conversation>, val file: ChatBackupFile.Ready)
    private var pending: Pending? = null
    private var busy = false
    val active: Boolean get() = busy || pending != null

    private fun unchanged(source: List<Conversation>): Boolean {
        val current = state()
        return !current.isDeletingLocalData && !current.isLoading && current.conversations === source
    }

    /** Returns a user-facing refusal, or launches the picker once for the verified snapshot. */
    suspend fun begin(launch: () -> Unit): String? {
        if (active || restoring()) return "Finish the current backup or restore first."
        val start = state()
        if (start.isLoading || start.isDeletingLocalData) return "Wait for your chats to finish updating."
        if (start.isSending) return "Wait for the reply to finish or tap Stop before backing up."
        busy = true
        val file = try {
            withContext(Dispatchers.Default) { ChatBackupCodec.prepare(start.conversations, clock()) }
        } finally {
            busy = false
        }
        return when (file) {
            is ChatBackupFile.Failure -> file.reason
            is ChatBackupFile.Ready -> {
                if (!unchanged(start.conversations)) return CHANGED
                pending = Pending(start.conversations, file)
                try {
                    launch()
                    null
                } catch (e: CancellationException) {
                    cancel()
                    throw e
                } catch (_: RuntimeException) {
                    cancel()
                    "Couldn’t open the file picker. Try again."
                }
            }
        }
    }

    fun cancel() { pending = null }

    suspend fun save(output: () -> OutputStream?, readBack: () -> InputStream?): String {
        val request = pending ?: return "Backup expired. Start a new backup."
        pending = null
        busy = true
        return try {
            withContext(Dispatchers.IO) {
                if (!unchanged(request.source)) return@withContext CHANGED
                // A cloud provider may block while checking the destination. Recheck both
                // cancellation and history immediately before requesting write access.
                val verified = request.file.writeVerified({
                    ensureActive()
                    if (unchanged(request.source)) output() else null
                }, readBack)
                when {
                    verified -> "Chats backed up."
                    !unchanged(request.source) -> CHANGED
                    else -> "Couldn’t verify this backup. Try saving to another location."
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "Couldn’t save and verify this backup. Try another location."
        } finally {
            busy = false
        }
    }

    private companion object {
        const val CHANGED = "Your chats changed. Start a new backup."
    }
}

private fun backupNotice(resources: android.content.res.Resources, result: String): String {
    val label = when (result) {
        "Couldn’t open the file picker. Try again." -> R.string.ui_couldn_t_open_the_file_picker_try_again
        "Finish the current backup or restore first." -> R.string.ui_finish_the_current_backup_or_restore_first
        "Wait for your chats to finish updating." -> R.string.ui_wait_for_your_chats_to_finish_updating
        "Wait for the reply to finish or tap Stop before backing up." -> R.string.ui_wait_for_the_reply_to_finish_or_tap_stop
        "Backup expired. Start a new backup." -> R.string.ui_backup_expired_start_a_new_backup
        "Chats backed up." -> R.string.ui_chats_backed_up
        "Couldn’t verify this backup. Try saving to another location." -> R.string.ui_couldn_t_verify_this_backup_try_saving_to_another
        "Couldn’t save and verify this backup. Try another location." -> R.string.ui_couldn_t_save_and_verify_this_backup_try_another
        "Your chats changed. Start a new backup." -> R.string.ui_your_chats_changed_start_a_new_backup
        "Choose a different backup location." -> R.string.ui_choose_a_different_backup_location
        "No saved messages to back up yet." -> R.string.ui_no_saved_messages_to_back_up_yet
        "Orbit couldn’t verify this backup. Save individual chats as Markdown." -> R.string.ui_orbit_couldn_t_verify_this_backup_save_individual_chats
        "Backup exceeds 20 MB. Save chats as Markdown for reading instead." -> R.string.ui_backup_exceeds_20_mb_save_chats_as_markdown_for
        "Not enough memory for a backup. Close other apps and try again." -> R.string.ui_not_enough_memory_for_a_backup_close_other_apps
        else -> return result
    }
    return resources.getString(label)
}

@Composable
internal fun rememberBackupExporter(session: ChatBackupExport): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Picker launches and toast delivery need the platform queue, not a custom Compose frame dispatcher.
    val main = remember(context) { ContextCompat.getMainExecutor(context).asCoroutineDispatcher() }
    fun notify(text: String) = Toast.makeText(context.applicationContext, backupNotice(context.resources, text), Toast.LENGTH_LONG).show()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        when {
            uri == null -> session.cancel()
            !isExternalDocument(uri, context.packageName) -> {
                session.cancel()
                notify("Choose a different backup location.")
            }
            else -> scope.launch(main) {
                notify(session.save(
                    output = { context.contentResolver.openOutputStream(uri, "wt") },
                    readBack = { context.contentResolver.openInputStream(uri) }
                ))
            }
        }
    }
    return {
        scope.launch(main) {
            session.begin { picker.launch("orbit-chats-backup.json") }?.let(::notify)
        }
    }
}
