package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.ShareWords
import com.hydrogen.ai.ui.theme.OrbitIcons
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A picker saves only the visible selection at the time of the tap, not a later active chat or new arrivals. */
internal class ChatExport private constructor(val fileName: String, private val selection: List<Conversation>) {
    val isEmpty: Boolean get() = selection.isEmpty()

    /** Do not open a destination after deletion, an edit, a move, or a backup restore replaced the selection. */
    fun save(current: List<Conversation>, words: ShareWords = ShareWords(), open: () -> OutputStream?): Boolean {
        val byId = current.associateBy { it.id }
        if (isEmpty || selection.any { byId[it.id] != it }) return false
        val output = open() ?: return false
        output.bufferedWriter(Charsets.UTF_8).use { ConversationMarkdownExporter.writeAll(selection, it, words) }
        return true
    }

    companion object {
        fun chat(chat: Conversation) = ChatExport("orbit-chat.md", saved(listOf(chat)))
        fun project(chats: List<Conversation>, id: String) =
            ChatExport("orbit-project.md", saved(ConversationListTools.inProject(chats, id)))
        fun history(chats: List<Conversation>) = ChatExport("orbit-chats.md", saved(chats))

        private fun saved(chats: List<Conversation>) =
            chats.filter { !it.temporary && ConversationMarkdownExporter.hasContent(it) }
    }
}

/** The document picker is not a route back into the app's private files. */
internal fun isExternalDocument(uri: Uri, packageName: String): Boolean =
    uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
        !uri.authority.orEmpty().substringAfterLast('@').equals(packageName + ".fileprovider", ignoreCase = true)

/** Configuration changes retain the selection in memory. Never save chat text in the activity state bundle. */
internal class ChatExportSession : ViewModel() {
    private var pending: ChatExport? = null

    fun begin(request: ChatExport): Boolean {
        if (pending != null || request.isEmpty) return false
        pending = request
        return true
    }

    fun consume(): ChatExport? = pending.also { pending = null }
}

/** Short chats go straight to the share sheet. Keep long transcripts out of Binder extras. */
internal object ChatShare {
    private const val TEXT_LIMIT = 32_768
    private const val KEEP_MS = 24L * 60 * 60 * 1000

    private fun directory(context: Context) = File(context.cacheDir, "documents/shared-chats")

    /** For files on their way to another app. [clearOld] empties it a day later. */
    fun folder(context: Context): File = directory(context).apply { mkdirs() }

    fun clearOld(context: Context, now: Long = System.currentTimeMillis()) {
        directory(context).listFiles()?.forEach {
            if (it.isFile && it.lastModified() < now - KEEP_MS) it.delete()
        }
    }

    fun prepare(context: Context, chat: Conversation, words: ShareWords = shareWords(context.resources)): Intent? {
        if (!ConversationMarkdownExporter.hasContent(chat)) return null
        val text = ConversationMarkdownExporter.export(chat, words)
        val send = Intent(Intent.ACTION_SEND)
            .putExtra(Intent.EXTRA_SUBJECT, ConversationListTools.normalizeTitle(chat.title) ?: words.untitled)
        if (text.length <= TEXT_LIMIT) return send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        // An explicit share is allowed, but temporary chats must never become a cache file.
        if (chat.temporary) return null
        val file = File.createTempFile("orbit-chat-", ".md", folder(context))
        try {
            file.writeText(text, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            send.clipData = ClipData.newRawUri("Orbit chat", uri)
            return send.setType("text/markdown").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }
}

internal class ChatDocuments(val share: (Conversation) -> Unit, val export: (ChatExport) -> Unit)

@Composable
internal fun rememberChatDocuments(
    conversations: List<Conversation>,
    session: ChatExportSession = viewModel()
): ChatDocuments {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val scope = rememberCoroutineScope()
    // Use the platform queue for system UI, even when the composition uses a custom frame dispatcher.
    val main = remember(context) { ContextCompat.getMainExecutor(context).asCoroutineDispatcher() }
    fun notify(text: String) {
        scope.launch(main) { Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show() }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { ChatShare.clearOld(context) } }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val request = session.consume()
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    isExternalDocument(uri, context.packageName) &&
                        request?.save(conversations, shareWords(uiResources)) { context.contentResolver.openOutputStream(uri, "wt") } == true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            }
            notify(if (saved) uiResources.getString(R.string.ui_saved_as_markdown) else uiResources.getString(R.string.ui_couldn_t_save_this_file_try_exporting_again))
        }
    }
    return ChatDocuments(
        share = { chat ->
            scope.launch {
                try {
                    val send = withContext(Dispatchers.IO) { ChatShare.prepare(context, chat, shareWords(uiResources)) }
                    if (send == null) notify(uiResources.getString(R.string.ui_try_copying_a_shorter_part_of_this_chat))
                    else withContext(main) { context.startActivity(Intent.createChooser(send, uiResources.getString(R.string.ui_share_chat))) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notify(uiResources.getString(R.string.ui_couldn_t_open_sharing_try_copying_the_message_instead))
                }
            }
        },
        export = { request ->
            when {
                request.isEmpty -> notify(uiResources.getString(R.string.ui_no_saved_messages_to_export_yet))
                !session.begin(request) -> notify(uiResources.getString(R.string.ui_finish_saving_the_current_file_first))
                else -> try {
                    picker.launch(request.fileName)
                } catch (_: RuntimeException) {
                    session.consume()
                    notify(uiResources.getString(R.string.ui_couldn_t_open_the_file_picker_try_again))
                }
            }
        }
    )
}

@Composable
internal fun ChatDocumentMenuItems(chat: Conversation, documents: ChatDocuments, closeMenu: () -> Unit) {
    val uiResources = LocalResources.current
    OrbitMenuItem(
        text = { Text(uiResources.getString(R.string.ui_share_chat), Modifier.fillMaxWidth()) },
        leadingIcon = { Icon(OrbitIcons.Share, contentDescription = null) },
        onClick = { closeMenu(); documents.share(chat) }
    )
    if (!chat.temporary) OrbitMenuItem(
        text = { Text(uiResources.getString(R.string.ui_export_chat_as_markdown), Modifier.fillMaxWidth()) },
        leadingIcon = { Icon(OrbitIcons.File, contentDescription = null) },
        onClick = { closeMenu(); documents.export(ChatExport.chat(chat)) }
    )
}
