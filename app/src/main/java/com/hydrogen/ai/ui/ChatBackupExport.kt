package com.hydrogen.ai.ui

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

@Composable
internal fun rememberBackupExporter(session: ChatBackupExport): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Picker launches and toast delivery need the platform queue, not a custom Compose frame dispatcher.
    val main = remember(context) { ContextCompat.getMainExecutor(context).asCoroutineDispatcher() }
    fun notify(text: String) = Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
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
