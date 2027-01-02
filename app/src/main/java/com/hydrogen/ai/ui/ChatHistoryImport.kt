package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNote
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.content.Context
import android.content.res.Resources
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.data.AppBackups
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.ChatHistoryFile
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitPanel
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/**
 * Kept by the chat ViewModel. No URI or transcript in saved state, logs or the preview UI. Only a zipped backup is copied
 * to a private folder while it is read; see [AppBackups].
 */
internal class ChatHistoryImport(
    private val scope: CoroutineScope,
    private val snapshot: () -> List<Conversation>?,
    private val clock: () -> Long,
    private val save: suspend (Batch) -> Boolean
) {
    class Batch(val before: List<Conversation>, val additions: List<Conversation>, val merged: List<Conversation>)

    sealed interface Stage {
        class Reading : Stage
        class Review(val count: Int, val details: Details, val title: String? = null) : Stage {
            fun label(resources: Resources): String = title?.let { resources.getString(R.string.ui__4971fb4, it) }
                ?: if (count == 1) resources.getString(R.string.ui_1_chat) else resources.getString(R.string.ui_1_d_chats, count)
        }
        data object Saving : Stage
        class Notice(val label: Int, val details: Details? = null, val imported: Review? = null, val app: String? = null) : Stage {
            fun text(resources: Resources): String = when {
                details != null -> resources.getString(label, details.text(resources))
                imported != null -> resources.getString(label, imported.label(resources))
                app != null -> resources.getString(label, app)
                else -> resources.getString(label)
            }
        }
    }

    internal data class Details(
        val duplicates: Int, val skipped: Int, val files: Int = 0, val steps: Int = 0, val app: String? = null,
        val older: Int = 0
    ) {
        fun text(resources: Resources): String = buildString {
            if (older > 0) {
                append(' ')
                append(resources.getQuantityString(R.plurals.import_older_left, older, older))
            }
            if (files > 0) {
                append(' ')
                append(resources.getQuantityString(R.plurals.import_files_left, files, files, app))
            }
            if (steps > 0) {
                append(' ')
                append(resources.getQuantityString(R.plurals.import_steps_left, steps, steps))
            }
            if (duplicates > 0) {
                append(' ')
                append(if (duplicates == 1) resources.getString(R.string.ui_1_chat_is_already_here_and_was_left_out)
                    else resources.getString(R.string.ui_1_d_chats_are_already_here_and_were_left, duplicates))
            }
            if (skipped > 0) {
                append(' ')
                append(if (skipped == 1) resources.getString(R.string.ui_1_item_had_no_readable_messages_and_was_skipped)
                    else resources.getString(R.string.ui_1_d_items_had_no_readable_messages_and_were, skipped))
            }
        }
    }

    private val progress = MutableStateFlow<Stage?>(null)
    val stage = progress.asStateFlow()
    private var picking: List<Conversation>? = null
    private var pending: Batch? = null
    private var reader: Job? = null
    val active: Boolean get() = picking != null || progress.value.let { it != null && it !is Stage.Notice }

    fun choose(launch: () -> Unit) {
        if (active) return
        picking = snapshot() ?: return notice(R.string.ui_finish_the_current_reply_or_backup_then_try_again)
        try {
            launch()
        } catch (_: RuntimeException) {
            picking = null
            notice(R.string.ui_couldn_t_open_your_files_try_again)
        }
    }

    /** A share code copied in Pagoda Desktop, read from the clipboard. Only the code itself is read, never the rest. */
    fun pasted(text: String?) {
        if (active) return
        val start = text?.indexOf("orbit-chat:") ?: -1
        if (text == null || start < 0) return notice(
            R.string.ui_there_s_no_share_code_to_paste_in_orbit
        )
        picking = snapshot() ?: return notice(R.string.ui_finish_the_current_reply_or_backup_then_try_again)
        val code = text.substring(start)
        selected { code.byteInputStream() }
    }

    fun selected(open: (() -> InputStream?)?) = selected(null, open)

    /**
     * No outstanding request after process death means no authority to open a returned document.
     * [workspace] is an empty private folder for a zipped backup; without one, only text files can be read.
     */
    fun selected(workspace: File?, open: (() -> InputStream?)?) {
        val before = picking ?: return
        picking = null
        if (open == null) return
        if (snapshot() !== before) return notice(CHANGED)
        val reading = Stage.Reading()
        progress.value = reading
        reader = scope.launch {
            try {
                val context = currentCoroutineContext()
                val (result, merged) = runInterruptible(Dispatchers.IO) {
                    val result = open()?.use { stream ->
                        AppBackups.read(stream, workspace, before, clock()) { context.ensureActive() }
                    } ?: throw java.io.IOException()
                    result to ChatBackupCodec.merge(before, result.chats)
                }
                if (progress.value !== reading) return@launch
                if (snapshot() !== before) return@launch notice(CHANGED)
                val details = Details(result.duplicates, result.skipped, result.files, result.steps, result.app, result.older)
                if (merged.added == 0) return@launch notice(R.string.ui_no_new_chats_to_import, details = details)
                pending = Batch(before, result.chats, merged.conversations)
                // One chat, such as a pasted share code, is named so you can tell it is the one you meant.
                val only = result.chats.singleOrNull()?.title?.takeIf { merged.added == 1 && it.length <= 48 }
                progress.value = Stage.Review(merged.added, details, only)
            } catch (cancelled: CancellationException) {
                if (progress.value === reading) progress.value = null
                throw cancelled
            } catch (error: AppBackups.Encrypted) {
                if (progress.value === reading) notice(R.string.import_encrypted, app = error.app)
            } catch (error: AppBackups.Unsupported) {
                if (progress.value === reading) notice(R.string.import_no_chats_inside, app = error.app)
            } catch (_: AppBackups.NoRoom) {
                if (progress.value === reading) notice(R.string.import_archive_no_room)
            } catch (_: ChatHistoryFile.TooLarge) {
                if (progress.value === reading) notice(R.string.ui_this_export_is_too_large_choose_a_smaller_conversation)
            } catch (_: ChatHistoryFile.DamagedCode) {
                if (progress.value === reading) notice(
                    R.string.ui_this_share_code_is_incomplete_in_orbit_desktop_choose
                )
            } catch (_: ChatHistoryFile.NewerCode) {
                if (progress.value === reading) notice(R.string.ui_this_share_code_is_from_a_newer_orbit_update)
            } catch (_: ChatHistoryFile.CutShort) {
                // The right kind of file, cut short: saying "choose conversations.json" would send them in a circle.
                if (progress.value === reading) notice(
                    R.string.ui_this_file_stops_partway_through_so_it_may_not
                )
            } catch (_: Exception) {
                if (progress.value === reading) notice(
                    R.string.ui_orbit_can_t_import_this_file_choose_conversations_json
                )
            } catch (_: OutOfMemoryError) {
                if (progress.value === reading) notice(R.string.ui_not_enough_memory_try_a_smaller_conversation_file)
            }
        }
    }

    fun confirm(review: Stage.Review) {
        if (progress.value !== review) return
        val batch = pending ?: return
        pending = null
        if (snapshot() !== batch.before) return notice(CHANGED)
        progress.value = Stage.Saving
        scope.launch {
            val saved = try {
                save(batch)
            } catch (cancelled: CancellationException) {
                progress.value = null
                throw cancelled
            } catch (_: Exception) {
                false
            } catch (_: OutOfMemoryError) {
                false
            }
            if (saved) notice(R.string.ui_imported_fa35cd5, imported = review)
            else notice(R.string.ui_couldn_t_save_the_import_check_your_chats_and)
        }
    }

    fun cancel() {
        if (progress.value === Stage.Saving) return
        progress.value = null
        picking = null
        pending = null
        reader?.cancel()
        reader = null
    }

    private fun notice(label: Int, details: Details? = null, imported: Stage.Review? = null, app: String? = null) {
        progress.value = Stage.Notice(label, details, imported, app)
    }

    private companion object {
        val CHANGED = R.string.ui_your_chats_changed_choose_the_file_again_to_review
    }
}

/** File managers call the other apps' backups many things: Cherry Studio's `.bak` and Kelivo's `.kbackup` have no type. */
internal val IMPORT_TYPES = arrayOf(
    "application/json", "text/plain", "application/zip", "application/x-zip-compressed", "application/octet-stream"
)

private object LocalConversationFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
internal fun rememberHistoryImporter(session: ChatHistoryImport): () -> Unit {
    val app = LocalContext.current.applicationContext
    val picker = rememberLauncherForActivityResult(LocalConversationFile) { uri ->
        session.selected(File(app.cacheDir, AppBackups.FOLDER), if (uri == null) null else ({
            if (isExternalDocument(uri, app.packageName) && ShareIntentParser.isAcceptableStream(uri.toString(), app.packageName)) {
                app.contentResolver.openInputStream(uri)
            } else null
        }))
    }
    session.stage.collectAsStateWithLifecycle().value?.let { stage ->
        ImportDialog(stage, session::confirm, session::cancel)
    }
    return { session.choose { picker.launch(IMPORT_TYPES) } }
}

/** Keep both actions reachable at 200% text. The counts and explanation scroll as one. */
@Composable
internal fun ImportDialog(
    stage: ChatHistoryImport.Stage,
    confirm: (ChatHistoryImport.Stage.Review) -> Unit,
    cancel: () -> Unit
) {
    val uiResources = LocalResources.current
    val title = when (stage) {
        is ChatHistoryImport.Stage.Review -> uiResources.getString(R.string.ui_import_71572e5, stage.label(uiResources))
        is ChatHistoryImport.Stage.Notice -> uiResources.getString(R.string.ui_chat_import)
        is ChatHistoryImport.Stage.Reading -> uiResources.getString(R.string.ui_checking_chats)
        ChatHistoryImport.Stage.Saving -> uiResources.getString(R.string.ui_saving_chats)
    }
    val body = when (stage) {
        is ChatHistoryImport.Stage.Review -> uiResources.getString(R.string.ui_only_the_visible_text_is_added_no_files_or, stage.details.text(uiResources))
        is ChatHistoryImport.Stage.Notice -> stage.text(uiResources)
        is ChatHistoryImport.Stage.Reading -> uiResources.getString(R.string.ui_reading_the_selected_file)
        ChatHistoryImport.Stage.Saving -> ""
    }
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    OrbitPanel(cancel) {
        Column(Modifier.fillMaxWidth().padding(space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(space.s)) {
                Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium,
                    color = colors.text)
                if (stage is ChatHistoryImport.Stage.Review) OrbitNote(body,
                    uiResources.getString(R.string.ui_only_the_visible_text_is_added_no_files_or_details), style = OrbitTheme.type.bodyMedium)
                else if (body.isNotEmpty()) Text(body, Modifier.fillMaxWidth(), color = colors.muted)
            }
            if (stage is ChatHistoryImport.Stage.Review) {
                OrbitButton(uiResources.getString(R.string.ui_import), { confirm(stage) }, Modifier.fillMaxWidth())
            }
            if (stage !== ChatHistoryImport.Stage.Saving) {
                val label = if (stage is ChatHistoryImport.Stage.Notice) uiResources.getString(R.string.ui_close) else uiResources.getString(R.string.saved_prompts_cancel)
                OrbitButton(label, cancel, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost)
            }
        }
    }
}
