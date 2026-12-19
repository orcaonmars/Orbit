package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.ChatHistoryFile
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitTheme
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

/** Kept by the chat ViewModel. No URI or transcript in saved state, logs, temporary files or the preview UI. */
internal class ChatHistoryImport(
    private val scope: CoroutineScope,
    private val snapshot: () -> List<Conversation>?,
    private val clock: () -> Long,
    private val save: suspend (Batch) -> Boolean
) {
    class Batch(val before: List<Conversation>, val additions: List<Conversation>, val merged: List<Conversation>)

    sealed interface Stage {
        class Reading : Stage
        class Review(val count: Int, val details: String, val title: String? = null) : Stage
        data object Saving : Stage
        class Notice(val text: String) : Stage
    }

    private val progress = MutableStateFlow<Stage?>(null)
    val stage = progress.asStateFlow()
    private var picking: List<Conversation>? = null
    private var pending: Batch? = null
    private var reader: Job? = null
    val active: Boolean get() = picking != null || progress.value.let { it != null && it !is Stage.Notice }

    fun choose(launch: () -> Unit) {
        if (active) return
        picking = snapshot() ?: return notice("Finish the current reply or backup, then try again.")
        try {
            launch()
        } catch (_: RuntimeException) {
            picking = null
            notice("Couldn’t open your files. Try again.")
        }
    }

    /** A share code copied in Orbit Desktop, read from the clipboard. Only the code itself is read, never the rest. */
    fun pasted(text: String?) {
        if (active) return
        val start = text?.indexOf("orbit-chat:") ?: -1
        if (text == null || start < 0) return notice(
            "There’s no share code to paste. In Orbit Desktop, open the chat’s menu, choose Copy share code, " +
                "then send it to this phone and copy it here."
        )
        picking = snapshot() ?: return notice("Finish the current reply or backup, then try again.")
        val code = text.substring(start)
        selected { code.byteInputStream() }
    }

    /** No outstanding request after process death means no authority to open a returned document. */
    fun selected(open: (() -> InputStream?)?) {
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
                        ChatHistoryFile.read(stream, before, clock()) { context.ensureActive() }
                    } ?: throw java.io.IOException()
                    result to ChatBackupCodec.merge(before, result.chats)
                }
                if (progress.value !== reading) return@launch
                if (snapshot() !== before) return@launch notice(CHANGED)
                val details = buildString {
                    if (result.duplicates == 1) append(" 1 chat is already here and was left out.")
                    if (result.duplicates > 1) append(" ${result.duplicates} chats are already here and were left out.")
                    if (result.skipped == 1) append(" 1 item had no readable messages and was skipped.")
                    if (result.skipped > 1) append(" ${result.skipped} items had no readable messages and were skipped.")
                }
                if (merged.added == 0) return@launch notice("No new chats to import.$details")
                pending = Batch(before, result.chats, merged.conversations)
                // One chat, such as a pasted share code, is named so you can tell it is the one you meant.
                val only = result.chats.singleOrNull()?.title?.takeIf { merged.added == 1 && it.length <= 48 }
                progress.value = Stage.Review(merged.added, details, only)
            } catch (cancelled: CancellationException) {
                if (progress.value === reading) progress.value = null
                throw cancelled
            } catch (_: ChatHistoryFile.TooLarge) {
                if (progress.value === reading) notice("This export is too large. Choose a smaller conversation file.")
            } catch (_: ChatHistoryFile.DamagedCode) {
                if (progress.value === reading) notice(
                    "This share code is incomplete. In Orbit Desktop, choose Copy share code again and copy all of it."
                )
            } catch (_: ChatHistoryFile.NewerCode) {
                if (progress.value === reading) notice("This share code is from a newer Orbit. Update Orbit on this phone, then try again.")
            } catch (_: ChatHistoryFile.CutShort) {
                // The right kind of file, cut short: saying "choose conversations.json" would send them in a circle.
                if (progress.value === reading) notice(
                    "This file stops partway through, so it may not have finished downloading. Download the export " +
                        "again, unzip it and choose conversations.json."
                )
            } catch (_: Exception) {
                if (progress.value === reading) notice(
                    "Orbit can’t import this file. Choose conversations.json from an unzipped ChatGPT export " +
                        "(or one of its numbered parts), or a chat that Orbit Desktop exported as JSON."
                )
            } catch (_: OutOfMemoryError) {
                if (progress.value === reading) notice("Not enough memory. Try a smaller conversation file.")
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
            if (saved) notice("Imported ${review.label}.")
            else notice("Couldn’t save the import. Check your chats and available storage, then try again.")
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

    private fun notice(message: String) {
        progress.value = Stage.Notice(message)
    }

    private companion object {
        const val CHANGED = "Your chats changed. Choose the file again to review the latest count."
    }
}

private fun countLabel(count: Int) = if (count == 1) "1 chat" else "$count chats"
private val ChatHistoryImport.Stage.Review.label get() = title?.let { "\u201c$it\u201d" } ?: countLabel(count)

private object LocalConversationFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
internal fun rememberHistoryImporter(session: ChatHistoryImport): () -> Unit {
    val app = LocalContext.current.applicationContext
    val picker = rememberLauncherForActivityResult(LocalConversationFile) { uri ->
        session.selected(if (uri == null) null else ({
            if (isExternalDocument(uri, app.packageName) && ShareIntentParser.isAcceptableStream(uri.toString(), app.packageName)) {
                app.contentResolver.openInputStream(uri)
            } else null
        }))
    }
    session.stage.collectAsStateWithLifecycle().value?.let { stage ->
        ImportDialog(stage, session::confirm, session::cancel)
    }
    return { session.choose { picker.launch(arrayOf("application/json", "text/plain")) } }
}

/** Keep both actions reachable at 200% text. The counts and explanation scroll as one. */
@Composable
private fun ImportDialog(
    stage: ChatHistoryImport.Stage,
    confirm: (ChatHistoryImport.Stage.Review) -> Unit,
    cancel: () -> Unit
) {
    val uiResources = LocalResources.current
    val title = when (stage) {
        is ChatHistoryImport.Stage.Review -> "Import ${stage.label}?"
        is ChatHistoryImport.Stage.Notice -> "Chat import"
        is ChatHistoryImport.Stage.Reading -> "Checking chats"
        ChatHistoryImport.Stage.Saving -> "Saving chats…"
    }
    val body = when (stage) {
        is ChatHistoryImport.Stage.Review -> "Only the visible text is added. No files or alternate replies. " +
            "Existing chats stay as they are.${stage.details}\n\n" +
            "Nothing is sent now. Continuing a chat can share earlier messages with your chosen provider."
        is ChatHistoryImport.Stage.Notice -> stage.text
        is ChatHistoryImport.Stage.Reading -> "Reading the selected file…"
        ChatHistoryImport.Stage.Saving -> ""
    }
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    Dialog(onDismissRequest = cancel) {
        Surface(shape = OrbitTheme.shapes.xl, color = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(space.l), verticalArrangement = Arrangement.spacedBy(space.s)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(space.s)) {
                    Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = OrbitTheme.type.titleMedium,
                        color = colors.text)
                    if (body.isNotEmpty()) Text(body, Modifier.fillMaxWidth(), color = colors.muted)
                }
                if (stage is ChatHistoryImport.Stage.Review) {
                    OrbitButton(uiResources.getString(R.string.ui_import), { confirm(stage) }, Modifier.fillMaxWidth())
                }
                if (stage !== ChatHistoryImport.Stage.Saving) {
                    val label = if (stage is ChatHistoryImport.Stage.Notice) "OK" else "Cancel"
                    OrbitButton(label, cancel, Modifier.fillMaxWidth(), style = OrbitButtonStyle.Ghost)
                }
            }
        }
    }
}
