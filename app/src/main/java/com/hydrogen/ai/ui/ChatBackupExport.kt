package com.hydrogen.ai.ui

import com.hydrogen.ai.R

import android.content.res.Resources
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.hydrogen.ai.data.BackupNotice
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

    /** Returns the reason it was refused, or launches the picker once for the verified snapshot. */
    suspend fun begin(launch: () -> Unit): BackupNotice? {
        if (active || restoring()) return BackupNotice.ALREADY_RUNNING
        val start = state()
        if (start.isLoading || start.isDeletingLocalData) return BackupNotice.CHATS_UPDATING
        if (start.isSending) return BackupNotice.REPLY_RUNNING
        busy = true
        val file = try {
            withContext(Dispatchers.Default) { ChatBackupCodec.prepare(start.conversations, clock()) }
        } finally {
            busy = false
        }
        return when (file) {
            is ChatBackupFile.Failure -> file.notice
            is ChatBackupFile.Ready -> {
                if (!unchanged(start.conversations)) return BackupNotice.CHATS_CHANGED
                pending = Pending(start.conversations, file)
                try {
                    launch()
                    null
                } catch (e: CancellationException) {
                    cancel()
                    throw e
                } catch (_: RuntimeException) {
                    cancel()
                    BackupNotice.PICKER_UNAVAILABLE
                }
            }
        }
    }

    fun cancel() { pending = null }

    suspend fun save(output: () -> OutputStream?, readBack: () -> InputStream?): BackupNotice {
        val request = pending ?: return BackupNotice.EXPIRED
        pending = null
        busy = true
        return try {
            withContext(Dispatchers.IO) {
                if (!unchanged(request.source)) return@withContext BackupNotice.CHATS_CHANGED
                // A cloud provider may block while checking the destination. Recheck both
                // cancellation and history immediately before requesting write access.
                val verified = request.file.writeVerified({
                    ensureActive()
                    if (unchanged(request.source)) output() else null
                }, readBack)
                when {
                    verified -> BackupNotice.SAVED
                    !unchanged(request.source) -> BackupNotice.CHATS_CHANGED
                    else -> BackupNotice.NOT_VERIFIED
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            BackupNotice.NOT_SAVED
        } finally {
            busy = false
        }
    }
}

internal fun BackupNotice.localizedText(resources: Resources): String = resources.getString(when (this) {
    BackupNotice.ALREADY_RUNNING -> R.string.ui_finish_the_current_backup_or_restore_first
    BackupNotice.CHATS_UPDATING -> R.string.ui_wait_for_your_chats_to_finish_updating
    BackupNotice.REPLY_RUNNING -> R.string.ui_wait_for_the_reply_to_finish_or_tap_stop
    BackupNotice.NOTHING_TO_SAVE -> R.string.ui_no_saved_messages_to_back_up_yet
    BackupNotice.NOT_PORTABLE -> R.string.ui_orbit_couldn_t_verify_this_backup_save_individual_chats
    BackupNotice.TOO_LARGE -> R.string.ui_backup_exceeds_20_mb_save_chats_as_markdown_for
    BackupNotice.OUT_OF_MEMORY -> R.string.ui_not_enough_memory_for_a_backup_close_other_apps
    BackupNotice.PICKER_UNAVAILABLE -> R.string.ui_couldn_t_open_the_file_picker_try_again
    BackupNotice.LOCATION_REFUSED -> R.string.ui_choose_a_different_backup_location
    BackupNotice.EXPIRED -> R.string.ui_backup_expired_start_a_new_backup
    BackupNotice.CHATS_CHANGED -> R.string.ui_your_chats_changed_start_a_new_backup
    BackupNotice.NOT_VERIFIED -> R.string.ui_couldn_t_verify_this_backup_try_saving_to_another
    BackupNotice.NOT_SAVED -> R.string.ui_couldn_t_save_and_verify_this_backup_try_another
    BackupNotice.SAVED -> R.string.ui_chats_backed_up
})

@Composable
internal fun rememberBackupExporter(session: ChatBackupExport): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Picker launches and toast delivery need the platform queue, not a custom Compose frame dispatcher.
    val main = remember(context) { ContextCompat.getMainExecutor(context).asCoroutineDispatcher() }
    fun notify(notice: BackupNotice) = Toast.makeText(context.applicationContext, notice.localizedText(context.resources), Toast.LENGTH_LONG).show()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        when {
            uri == null -> session.cancel()
            !isExternalDocument(uri, context.packageName) -> {
                session.cancel()
                notify(BackupNotice.LOCATION_REFUSED)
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
