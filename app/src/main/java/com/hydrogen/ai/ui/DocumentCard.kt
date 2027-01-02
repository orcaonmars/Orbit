package com.hydrogen.ai.ui

import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import com.hydrogen.ai.ui.components.OrbitDisclosure
import com.hydrogen.ai.ui.components.OrbitNotices
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitButton
import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.FlowRow
import android.content.ActivityNotFoundException
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.hydrogen.ai.ui.theme.OrbitIcons
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.ui.diagram.LocalDiagramDrawer
import com.hydrogen.ai.ui.document.WordExport
import com.hydrogen.ai.ui.components.OrbitProblem
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val PDF = "application/pdf"

private sealed interface DocumentState {
    data object Working : DocumentState
    data class Ready(val file: File, val preview: ImageBitmap, val pages: Int) : DocumentState
    data object Failed : DocumentState
}

/**
 * A document the model wrote (a worksheet with its answers, notes, a letter) shown as a PDF: a first-page preview,
 * the page count, and Open, Share, Save and Save as Word. "Show text" reads it right in the chat.
 */
@Composable
fun DocumentCard(document: ReplyPart.Document, streaming: Boolean, showTextToggle: Boolean = true) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orbit = OrbitTheme.colors
    val drawer = LocalDiagramDrawer.current
    val writing = streaming && !document.complete
    var state by remember(document.title, document.markdown) { mutableStateOf<DocumentState>(DocumentState.Working) }
    var showText by rememberSaveable { mutableStateOf(false) }
    if (!writing) {
        LaunchedEffect(document.title, document.markdown) {
            state = withContext(Dispatchers.IO) {
                runCatching {
                    val file = PdfExport.writeToCache(context, document.title, document.markdown, drawer)
                    val preview = PdfExport.preview(file, widthPx = 300)
                    DocumentState.Ready(file, preview.bitmap.asImageBitmap(), preview.pages)
                }.getOrElse { DocumentState.Failed }
            }
        }
    }
    val ready = state as? DocumentState.Ready
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PDF)) { uri ->
        val file = ready?.file ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                copyTo(context, file, uri)
            }
            OrbitNotices.show(if (saved) uiResources.getString(R.string.reply_code_saved) else uiResources.getString(R.string.ui_couldn_t_save_the_pdf))
        }
    }
    var makingWord by remember { mutableStateOf(false) }
    // Kept with the screen, because Android may end Pagoda while the file picker is open.
    var wordPath by rememberSaveable { mutableStateOf<String?>(null) }
    val wordLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(WordExport.MIME)) { uri ->
        val file = wordPath?.let(::File)
        wordPath = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = file != null && withContext(Dispatchers.IO) { copyTo(context, file, uri) }
            OrbitNotices.show(uiResources.getString(if (saved) R.string.reply_code_saved else R.string.document_word_not_saved))
        }
    }
    val saveWord: () -> Unit = {
        makingWord = true
        scope.launch {
            try {
                val file = WordExport.writeToCache(context, document.title, document.markdown, drawer)
                wordPath = file.path
                wordLauncher.launch(file.name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActivityNotFoundException) {
                OrbitNotices.show(uiResources.getString(R.string.ui_no_file_picker_is_available_on_this_phone))
            } catch (_: Exception) {
                OrbitNotices.show(uiResources.getString(R.string.document_word_failed))
            } finally {
                makingWord = false
            }
        }
    }

    val subtitle = when {
        writing -> uiResources.getString(R.string.locale_writing_the_document)
        state is DocumentState.Failed -> if (showTextToggle) uiResources.getString(R.string.locale_couldn_t_make_the_pdf_tap_show_text)
            else uiResources.getString(R.string.locale_couldn_t_make_the_pdf_your_reply_is)
        makingWord -> uiResources.getString(R.string.document_making_word)
        ready != null -> uiResources.getQuantityString(R.plurals.locale_pdf_pages, ready.pages, ready.pages)
        else -> uiResources.getString(R.string.locale_making_the_pdf)
    }

    Surface(
        shape = OrbitTheme.shapes.l,
        color = orbit.surface,
        border = BorderStroke(1.dp, orbit.line),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = OrbitTheme.width.prose)
    ) {
        Column(modifier = Modifier.padding(OrbitTheme.space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 56.dp, height = 79.dp)
                        .clip(OrbitTheme.shapes.xs)
                        .background(orbit.surface2)
                        .border(1.dp, orbit.line, OrbitTheme.shapes.xs)
                ) {
                    when {
                        ready != null -> Image(
                            bitmap = ready.preview,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter
                        )
                        writing || state is DocumentState.Working -> WorkingMark()
                        else -> Icon(OrbitIcons.File, contentDescription = null, tint = orbit.muted)
                    }
                }
                Spacer(Modifier.width(OrbitTheme.space.m))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = document.title,
                        style = OrbitTheme.type.titleSmall,
                        modifier = Modifier.fillMaxWidth().semantics { heading() }
                    )
                    Spacer(Modifier.height(OrbitTheme.space.xxs))
                    if (state is DocumentState.Failed && !writing) OrbitProblem(subtitle, style = OrbitTheme.type.bodySmall)
                    else Text(text = subtitle, modifier = Modifier.fillMaxWidth().semantics {
                        liveRegion = LiveRegionMode.Polite
                    }, style = OrbitTheme.type.bodySmall, color = orbit.muted)
                    if (!document.complete && !streaming) {
                        Text(
                            text = uiResources.getString(R.string.ui_the_reply_stopped_early_so_the_end_may_be),
                            style = OrbitTheme.type.bodySmall,
                            color = orbit.muted
                        )
                    }
                }
            }
            if (ready != null) {
                Spacer(Modifier.height(OrbitTheme.space.s))
                val compact = PaddingValues(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.s)
                val apart = Arrangement.spacedBy(OrbitTheme.space.s)
                FlowRow(horizontalArrangement = apart, verticalArrangement = apart) {
                    OrbitButton(
                        uiResources.getString(R.string.ui_open),
                        onClick = { openFile(context, ready.file, PDF, R.string.ui_no_app_here_opens_pdfs_use_share_or_save) },
                        contentPadding = compact,
                        modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_open_e19306, document.title) },
                        style = OrbitButtonStyle.Secondary
                    )
                    OrbitButton(
                        uiResources.getString(R.string.reply_share),
                        onClick = { shareFile(context, ready.file, PDF, R.string.ui_share_pdf, R.string.ui_no_app_can_share_this_pdf) },
                        contentPadding = compact,
                        modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_share, document.title) },
                        style = OrbitButtonStyle.Secondary
                    )
                    OrbitButton(
                        uiResources.getString(R.string.reply_code_save),
                        contentPadding = compact,
                        modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.ui_save, document.title) },
                        onClick = {
                            try {
                                saveLauncher.launch(ready.file.name)
                            } catch (_: ActivityNotFoundException) {
                                OrbitNotices.show(uiResources.getString(R.string.ui_no_file_picker_is_available_try_share_instead))
                            }
                        },
                        style = OrbitButtonStyle.Secondary
                    )
                    OrbitButton(
                        uiResources.getString(R.string.document_save_word),
                        onClick = saveWord,
                        enabled = !makingWord,
                        contentPadding = compact,
                        modifier = Modifier.semantics { contentDescription = uiResources.getString(R.string.document_save_word_name, document.title) },
                        style = OrbitButtonStyle.Secondary
                    )
                }
            }
            if (showTextToggle && !writing) {
                OrbitDisclosure(uiResources.getString(if (showText) R.string.ui_hide_text else R.string.ui_show_text), showText,
                    Modifier.padding(horizontal = OrbitTheme.space.xs)) { showText = !showText }
                if (showText) {
                    MarkdownMessage(content = document.markdown, modifier = Modifier.padding(horizontal = OrbitTheme.space.xs))
                }
            }
        }
    }
}

/** Most files are ready before anyone could read "working", so the mark waits a moment. */
@Composable
internal fun WorkingMark() {
    val slow by produceState(false) { delay(300); value = true }
    Box(Modifier.size(OrbitTheme.icon.m), contentAlignment = Alignment.Center) {
        if (slow) OrbitIndicator(spinning = true, size = OrbitTheme.icon.m)
    }
}

/**
 * Under a reply to a message that asked for a PDF when the model answered without making one: one tap turns the
 * whole reply into a document.
 */
@Composable
fun MakePdfOffer(content: String) {
    val uiResources = LocalResources.current
    var made by rememberSaveable { mutableStateOf(false) }
    if (made) {
        Spacer(Modifier.height(OrbitTheme.space.s))
        DocumentCard(
            document = ReplyPart.Document(PdfMarkdown.titleOf(content), content, complete = true),
            streaming = false,
            showTextToggle = false
        )
    } else {
        OrbitButton(uiResources.getString(R.string.ui_make_a_pdf), { made = true }, style = OrbitButtonStyle.Ghost,
            leadingIcon = OrbitIcons.File, contentPadding = PaddingValues(horizontal = OrbitTheme.space.xs))
    }
}

internal fun copyTo(context: Context, file: File, uri: Uri): Boolean = runCatching {
    context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: error("No output")
}.isSuccess

private fun fileUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

/** Shows [file] in another app, or [noApp] when there is none. */
internal fun openFile(context: Context, file: File, mime: String, @StringRes noApp: Int) {
    val view = Intent(Intent.ACTION_VIEW)
        .setDataAndType(fileUri(context, file), mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(view) }.onFailure { OrbitNotices.show(context.getString(noApp)) }
}

internal fun shareFile(context: Context, file: File, mime: String, @StringRes heading: Int, @StringRes noApp: Int) {
    val uri = fileUri(context, file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, uri)
    runCatching { context.startActivity(Intent.createChooser(send, context.getString(heading))) }.onFailure {
        OrbitNotices.show(context.getString(noApp))
    }
}
