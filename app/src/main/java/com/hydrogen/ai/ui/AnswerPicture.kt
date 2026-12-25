package com.hydrogen.ai.ui

import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** True while an answer is laid out as a picture: nothing in it can be tapped or scrolled, so all of it has to show. */
internal val LocalStillPicture = staticCompositionLocalOf { false }

/** Scales content that is wider than its place down to fit, instead of scrolling or cutting it. */
internal fun Modifier.shrinkToFit(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
    val scale = if (constraints.hasBoundedWidth && placeable.width > constraints.maxWidth)
        constraints.maxWidth / placeable.width.toFloat() else 1f
    layout((placeable.width * scale).roundToInt(), (placeable.height * scale).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

internal object AnswerPicture {
    /** 64 MB while it is drawn. On a common phone this is about 14,000 pixels tall at full size. */
    private const val MAX_PIXELS = 16_000_000L
    private const val MIN_SCALE = 0.5f

    /** The words to draw, or null when this message can't be a picture. A temporary chat never becomes a file. */
    fun markdown(message: ChatMessage, temporaryChat: Boolean): String? {
        if (temporaryChat || message.role != MessageRole.ASSISTANT || message.status != MessageStatus.COMPLETED) return null
        val body = message.turnMetadata?.webSearch?.inlineMarkdown(message.content) ?: message.content
        return PdfMarkdown.splitReply(body).joinToString("\n\n") {
            when (it) {
                is ReplyPart.Text -> it.markdown
                is ReplyPart.Document -> it.markdown
                is ReplyPart.Office -> it.title
            }
        }.trim().takeIf { it.isNotEmpty() }
    }

    /** Full size when it fits in memory, smaller for a very long answer, null when it would be too small to read. */
    fun scale(width: Int, height: Int): Float? {
        if (width <= 0 || height <= 0) return null
        val pixels = width.toLong() * height
        if (pixels <= MAX_PIXELS) return 1f
        return sqrt(MAX_PIXELS.toDouble() / pixels).toFloat().takeIf { it >= MIN_SCALE }
    }

    /** Saves [picture] in the private folder that Orbit's shares use and returns what to hand to the share sheet. */
    fun prepare(context: Context, picture: Bitmap): Intent {
        val file = File.createTempFile("orbit-answer-", ".png", ChatShare.folder(context))
        try {
            check(file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) })
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            return Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("Orbit", uri) }
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }
}

/** Draws what it is attached to once more, whole and at full size, also when only part of it is on screen. */
@Stable
internal class PictureTaker {
    private var waiting by mutableStateOf<CompletableDeferred<Bitmap?>?>(null)

    /** Null when the content is too long for one picture. */
    suspend fun take(): Bitmap? = CompletableDeferred<Bitmap?>().also { waiting = it }.await()

    fun modifier(): Modifier = Modifier.drawWithContent {
        drawContent()
        val request = waiting ?: return@drawWithContent
        if (request.isCompleted) return@drawWithContent
        val scale = AnswerPicture.scale(size.width.toInt(), size.height.toInt())
        if (scale == null) {
            request.complete(null)
            return@drawWithContent
        }
        try {
            val bitmap = Bitmap.createBitmap((size.width * scale).toInt(), (size.height * scale).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(android.graphics.Canvas(bitmap).apply { scale(scale, scale) })
            draw(this, layoutDirection, canvas, size) { this@drawWithContent.drawContent() }
            request.complete(bitmap)
        } catch (_: OutOfMemoryError) {
            request.complete(null)
        }
    }
}

/** Shows the picture first, so nothing goes to another app unseen. */
@Composable
internal fun AnswerPictureDialog(
    markdown: String, modelId: String?, prepare: (Context, Bitmap) -> Intent = AnswerPicture::prepare, onDismiss: () -> Unit
) {
    val res = LocalResources.current
    val context = LocalContext.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val scope = rememberCoroutineScope()
    // The platform queue for system UI, even when the composition uses a custom frame dispatcher.
    val main = remember(context) { ContextCompat.getMainExecutor(context).asCoroutineDispatcher() }
    val taker = remember { PictureTaker() }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    // A picture is usually ready at once, and a mark that only flashes says nothing.
    val slow by produceState(false, working) { value = false; if (working) { delay(300); value = true } }

    fun share() {
        if (working) return
        working = true
        problem = null
        scope.launch(main) {
            try {
                val picture = taker.take()
                if (picture == null) {
                    problem = R.string.answer_picture_too_long
                    return@launch
                }
                val send = withContext(Dispatchers.IO) { prepare(context, picture) }
                context.startActivity(Intent.createChooser(send, res.getString(R.string.reply_share_title)))
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = R.string.answer_picture_failed
            } finally {
                working = false
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(space.l),
            color = colors.raised, contentColor = colors.text, shape = OrbitTheme.shapes.xl
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(res.getString(R.string.reply_share_picture), Modifier.weight(1f).semantics { heading() },
                        style = OrbitTheme.type.titleMedium)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, contentDescription = res.getString(R.string.answer_picture_close))
                    }
                }
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().padding(start = space.l, end = space.l, top = space.s)
                    .verticalScroll(rememberScrollState())) {
                    AnswerPictureCard(markdown, modelId, taker.modifier())
                }
                problem?.let {
                    Text(res.getString(it), Modifier.fillMaxWidth().padding(start = space.l, end = space.l, top = space.m)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, color = colors.negative)
                }
                OrbitButton(res.getString(R.string.answer_picture_share), ::share,
                    Modifier.fillMaxWidth().padding(space.l), enabled = !working, loading = slow)
            }
        }
    }
}

@Composable
internal fun AnswerPictureCard(markdown: String, modelId: String?, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    // No rounded corners: they would be see-through in the file.
    Surface(modifier.fillMaxWidth(), color = colors.bg, contentColor = colors.text) {
        Column(Modifier.padding(space.l), verticalArrangement = Arrangement.spacedBy(space.l)) {
            CompositionLocalProvider(LocalStillPicture provides true, LocalPhotoLinks provides null) {
                MarkdownMessage(markdown, Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.s)) {
                OrbitMark(18.dp)
                val model = modelId?.let { ModelDisplayName.of(it) }?.takeIf { it.isNotBlank() }
                Text(if (model == null) LocalResources.current.getString(R.string.app_name) else LocalResources.current.getString(R.string.answer_picture_footer, model), style = OrbitTheme.type.bodySmall, color = colors.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
