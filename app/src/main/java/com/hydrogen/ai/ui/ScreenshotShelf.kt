package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.SCREENSHOT_LIMIT
import com.hydrogen.ai.data.ScreenshotBatch
import com.hydrogen.ai.data.ScreenshotNotice
import com.hydrogen.ai.data.SelectedScreenshot
import com.hydrogen.ai.data.importScreenshot
import com.hydrogen.ai.data.recentScreenshots
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class LocalScreenshots : PickMultipleVisualMedia() {
    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

internal class ScreenshotShelf(val choose: () -> Unit, val strip: (@Composable () -> Unit)?)

internal class ScreenshotRequest(
    val chatId: String,
    val lastMessage: Long?,
    val choices: List<Uri>? = null,
    val error: ScreenshotNotice? = null
)

/** The latest actual message, not a rename, a pinned row or a newly opened blank chat. */
internal fun ChatUiState.lastMessageTime(now: Long): Long? {
    val temporary = isTemporaryChat
    // Restored timestamps can be out of order. Only scan on picker actions, never while typing.
    var latest = 0L
    for (chat in conversations) {
        if (temporary && chat.id != activeConversationId || !temporary && chat.temporary) continue
        for (message in chat.messages) {
            val time = message.createdAtEpochMs
            if (message.role == MessageRole.USER && time > latest && time <= now) latest = time
        }
    }
    return latest.takeIf { it > 0 }
}

private val ChatUiState.screenshotTarget: String?
    get() = activeConversationId?.takeUnless {
        isLoading || isDeletingLocalData || isSending || importingPhotos || editingMessageId != null
    }

/** Retain only the current selection over rotation. A process restart cannot replay a picker grant. */
internal class ScreenshotSession : ViewModel() {
    var request by mutableStateOf<ScreenshotRequest?>(null)
        private set

    // Only for the current draft, never in storage. Removing a copy allows a fresh pick.
    private val sources = mutableMapOf<String, Uri>()

    fun reset() { request = null }
    fun copied(id: String, uri: Uri) { sources[id] = uri }
    fun forgetRemoved(state: ChatUiState) {
        if (sources.isNotEmpty()) sources.keys.retainAll(state.stagedAttachments.mapTo(mutableSetOf()) { it.id })
    }

    fun choose(state: ChatUiState, open: () -> Unit) {
        val target = state.screenshotTarget ?: return
        if (request?.let { it.choices == null } == true) return
        val last = state.lastMessageTime(System.currentTimeMillis())
        request = ScreenshotRequest(target, last)
        try {
            open()
        } catch (_: RuntimeException) {
            request = ScreenshotRequest(target, last, emptyList(), ScreenshotNotice.PICKER_UNAVAILABLE)
        }
    }

    fun receive(state: ChatUiState, uris: List<Uri>) {
        val pending = request?.takeIf { it.choices == null } ?: return
        request = when {
            uris.isEmpty() || state.screenshotTarget != pending.chatId ||
                state.lastMessageTime(System.currentTimeMillis()) != pending.lastMessage -> null
            uris.size > SCREENSHOT_LIMIT -> ScreenshotRequest(pending.chatId, pending.lastMessage,
                emptyList(), ScreenshotNotice.TOO_MANY)
            else -> {
                forgetRemoved(state)
                val new = uris - sources.values.toSet()
                ScreenshotRequest(pending.chatId, pending.lastMessage, new,
                    ScreenshotNotice.ALREADY_IN_DRAFT.takeIf { new.isEmpty() })
            }
        }
    }

    fun consume(selection: ScreenshotRequest, state: ChatUiState): Boolean {
        if (request !== selection || selection.choices.isNullOrEmpty()) return false
        reset()
        return state.screenshotTarget == selection.chatId &&
            state.lastMessageTime(System.currentTimeMillis()) == selection.lastMessage
    }
}

@Composable
internal fun rememberScreenshotShelf(
    chat: ChatViewModel,
    state: ChatUiState,
    storage: LocalAttachmentStorage
): ScreenshotShelf? {
    val session = viewModel<ScreenshotSession>()
    val app = LocalContext.current.applicationContext
    val target = state.screenshotTarget
    // A late picker result must never be mistaken for a new request in another chat.
    val picker = key(target) {
        rememberLauncherForActivityResult(remember { LocalScreenshots() }) { uris ->
            session.receive(chat.uiState.value, uris)
        }
    }
    val choose = {
        session.choose(chat.uiState.value) {
            picker.launch(PickVisualMediaRequest.Builder()
                .setMediaType(PickVisualMedia.ImageOnly)
                .setDefaultTab(PickVisualMedia.DefaultTab.AlbumsTab)
                .setMaxItems(SCREENSHOT_LIMIT)
                .build())
        }
    }
    LaunchedEffect(state.stagedAttachments) { session.forgetRemoved(chat.uiState.value) }
    LaunchedEffect(target) { if (session.request?.chatId != target) session.reset() }
    if (target == null) return null
    val request = session.request?.takeIf { it.chatId == target }
    val choices = request?.choices ?: return ScreenshotShelf(choose, null)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val phase by lifecycle.currentStateFlow.collectAsState()
    // Forget thumbnails while away. Access and metadata may have changed in Settings.
    if (phase != Lifecycle.State.RESUMED) return ScreenshotShelf(choose, null)
    var batch by remember(request) { mutableStateOf<ScreenshotBatch?>(null) }
    LaunchedEffect(request) {
        val now = System.currentTimeMillis()
        batch = if (request.error != null) ScreenshotBatch(emptyList(), request.error)
            else recentScreenshots(app, choices, request.lastMessage ?: (now - TimeUnit.DAYS.toMillis(1)), now)
    }
    return ScreenshotShelf(choose) {
        ScreenshotStrip(batch, request.lastMessage == null, session::reset, choose) { shots ->
            if (lifecycle.currentState == Lifecycle.State.RESUMED && session.consume(request, chat.uiState.value)) {
                chat.importPhotos(request.chatId, shots.size, intoDraft = true) { index ->
                    val shot = shots[index]
                    storage.importScreenshot(app, shot, index + 1).also { result ->
                        if (result is AttachmentImportResult.Success) session.copied(result.item.id, shot.uri)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenshotStrip(
    batch: ScreenshotBatch?,
    firstChat: Boolean,
    dismiss: () -> Unit,
    choose: () -> Unit,
    add: (List<SelectedScreenshot>) -> Unit
) {
    val uiResources = LocalResources.current
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    val shots = batch?.shots.orEmpty()
    val reveal = remember { BringIntoViewRequester() }
    LaunchedEffect(batch) {
        withFrameNanos { }
        if (batch != null) reveal.bringIntoView()
    }
    Column(
        Modifier.fillMaxWidth().clip(OrbitTheme.shapes.l).background(colors.surface)
            .padding(horizontal = space.m, vertical = space.xs),
        verticalArrangement = Arrangement.spacedBy(space.xs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    batch == null -> uiResources.getString(R.string.ui_checking_screenshots)
                    firstChat -> uiResources.getString(R.string.ui_screenshots_from_the_last_24_hours)
                    else -> uiResources.getString(R.string.ui_screenshots_since_your_last_message)
                },
                style = OrbitTheme.type.labelMedium, color = colors.text,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
            )
            IconButton(dismiss, Modifier.size(space.touch)) { Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_dismiss_screenshots), tint = colors.muted) }
        }
        batch?.notice?.let { Text(it.localizedText(uiResources), color = colors.muted, style = OrbitTheme.type.bodySmall) }
        if (batch != null) {
            Row(Modifier.fillMaxWidth().bringIntoViewRequester(reveal), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(space.s)) {
                if (shots.isNotEmpty()) {
                    LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(space.xs)) {
                        itemsIndexed(shots) { index, shot ->
                            key(shot) { ScreenshotTile(shot, index + 1) }
                        }
                    }
                    OrbitButton(uiResources.getString(R.string.ui_add_all, shots.size), { add(shots) }, style = OrbitButtonStyle.Tonal)
                } else {
                    OrbitButton(uiResources.getString(R.string.ui_choose_again), choose, style = OrbitButtonStyle.Tonal)
                }
            }
        }
    }
}

private fun ScreenshotNotice.localizedText(resources: Resources): String = when (this) {
    ScreenshotNotice.PICKER_UNAVAILABLE -> resources.getString(R.string.ui_screenshot_picker_unavailable)
    ScreenshotNotice.TOO_MANY -> resources.getString(R.string.ui_screenshot_selection_limit, SCREENSHOT_LIMIT)
    ScreenshotNotice.ALREADY_IN_DRAFT -> resources.getString(R.string.ui_screenshot_already_in_draft)
    ScreenshotNotice.COULD_NOT_CHECK -> resources.getString(R.string.ui_screenshot_selection_unchecked)
    ScreenshotNotice.NO_RECENT -> resources.getString(R.string.ui_screenshot_no_recent_selection)
}

private val previewReads = Dispatchers.IO.limitedParallelism(2)

@Composable
private fun ScreenshotTile(shot: SelectedScreenshot, number: Int) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val time = remember(shot) { DateFormat.getTimeFormat(context).format(Date(shot.takenAt)) }
    val preview by produceState<ImageBitmap?>(null, shot) {
        if (Build.VERSION.SDK_INT >= 29) value = withContext(previewReads) {
            try {
                val bitmap = context.contentResolver.loadThumbnail(shot.uri, Size(96, 96), null)
                if (maxOf(bitmap.width, bitmap.height) <= 192) bitmap.asImageBitmap()
                else { bitmap.recycle(); null }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }
    Box(
        Modifier.size(40.dp, 56.dp).clip(OrbitTheme.shapes.s).background(OrbitTheme.colors.surface2)
            .semantics { contentDescription = uiResources.getString(R.string.ui_screenshot, number, time) },
        contentAlignment = Alignment.Center
    ) {
        val bitmap = preview
        if (bitmap == null) Icon(OrbitIcons.Image, null, tint = OrbitTheme.colors.muted)
        else Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
    }
}
