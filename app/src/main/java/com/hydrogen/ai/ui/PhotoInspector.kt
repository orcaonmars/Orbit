package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** The existing composer action removes by ID, never by position or filename. Refuse ambiguous IDs. */
internal class DraftPhotoRemoval(private val uniqueIds: Set<String>, private val remove: (String) -> Unit) {
    fun action(item: AttachmentManifestItem): (() -> Unit)? {
        if (item.id.isBlank() || item.id !in uniqueIds) return null
        return { remove(item.id) }
    }
}

/** Keep the opener alive behind the dialog. A replaced batch must not inherit another chat's selection. */
@Composable
internal fun PhotoTarget(
    photos: List<AttachmentManifestItem>,
    index: Int,
    modifier: Modifier = Modifier,
    removal: DraftPhotoRemoval? = null,
    content: @Composable () -> Unit
) {
    val uiResources = LocalResources.current
    var open by remember(photos, index) { mutableStateOf(false) }
    val anchor = remember { FocusRequester() }
    Box(modifier.focusRequester(anchor).clickable(
        role = Role.Button,
        onClickLabel = uiResources.getString(R.string.ui_view_photo_1_d_of_2_d, index + 1, photos.size)
    ) {
        // Keyboard focus remains on the opener in the original window when Back closes the dialog.
        anchor.requestFocus()
        open = true
    }) { content() }
    if (open) PhotoInspector(photos, index, removal, onClose = { open = false })
}

@Composable
internal fun PhotoInspector(
    photos: List<AttachmentManifestItem>,
    start: Int,
    removal: DraftPhotoRemoval?,
    onClose: () -> Unit
) {
    val uiResources = LocalResources.current
    var selected by remember { mutableIntStateOf(start) }
    // Handlers belong to the rendered frame, even when two taps arrive before the next composition.
    val index = selected
    var jumping by remember { mutableStateOf(false) }
    val back = { if (jumping) jumping = false else onClose() }
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)
    ) {
        val space = OrbitTheme.space
        val colors = OrbitTheme.colors
        Surface(color = colors.bg, contentColor = colors.text, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(space.m).semantics { paneTitle = uiResources.getString(R.string.ui_photo_preview) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(modifier = Modifier.size(space.touch), onClick = back) {
                        if (jumping) Icon(OrbitIcons.ArrowBack, uiResources.getString(R.string.ui_back_to_photo))
                        else Icon(OrbitIcons.Close, uiResources.getString(R.string.ui_close_preview))
                    }
                    Text(
                        if (jumping) uiResources.getString(R.string.ui_go_to_photo) else uiResources.getString(R.string.ui_photo_of, index + 1, photos.size),
                        Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.titleMedium
                    )
                }
                if (jumping) {
                    PhotoNumberEntry(photos.size) { number ->
                        selected = number - 1
                        jumping = false
                    }
                } else {
                    val remove = removal?.action(photos[index])
                    key(index) {
                        PhotoFrame(photos[index], index + 1, Modifier.weight(1f), remove?.let { action ->
                            { onClose(); action() }
                        })
                    }
                    if (photos.size > 1) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            IconButton(modifier = Modifier.size(space.touch), onClick = { selected = (index - 1).coerceAtLeast(0) }, enabled = index > 0) {
                                Icon(OrbitIcons.ChevronLeft, uiResources.getString(R.string.ui_previous_photo))
                            }
                            OrbitButton(uiResources.getString(R.string.ui_go_to), { jumping = true }, style = OrbitButtonStyle.Tonal)
                            IconButton(modifier = Modifier.size(space.touch), onClick = { selected = (index + 1).coerceAtMost(photos.lastIndex) },
                                enabled = index < photos.lastIndex) {
                                Icon(OrbitIcons.ChevronRight, uiResources.getString(R.string.ui_next_photo))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhotoFrame(
    photo: AttachmentManifestItem,
    number: Int,
    modifier: Modifier,
    onRemove: (() -> Unit)? = null
) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val preview = rememberPhotoPreview(photo.localUri, PHOTO_PREVIEW_EDGE)
    val bitmap = preview?.bitmap
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Scroll only the frame and its caption on short screens. Keep both navigation bars reachable.
        val captionSpace = if (onRemove == null) space.row else space.row * 2
        val height = (maxHeight - captionSpace).coerceAtLeast(space.row * 3)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (bitmap != null) {
                Image(bitmap, uiResources.getString(R.string.full_photo_description, number),
                    Modifier.fillMaxWidth().height(height), contentScale = ContentScale.Fit)
            } else {
                Box(Modifier.fillMaxWidth().heightIn(min = height), contentAlignment = Alignment.Center) {
                    Text(
                        if (preview == null) uiResources.getString(R.string.ui_loading_photo) else uiResources.getString(R.string.ui_this_photo_isn_t_available_on_this_phone),
                        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        style = OrbitTheme.type.bodyMedium, textAlign = TextAlign.Center
                    )
                }
            }
            if (onRemove != null) {
                OrbitButton(uiResources.getString(R.string.ui_remove_from_draft), onRemove, Modifier.fillMaxWidth(),
                    style = OrbitButtonStyle.Danger)
            }
            Text(photo.displayName, Modifier.fillMaxWidth().padding(vertical = space.s),
                style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PhotoNumberEntry(count: Int, onGo: (Int) -> Unit) {
    val uiResources = LocalResources.current
    var input by remember { mutableStateOf("") }
    val number = input.takeIf { it.length <= 10 && it.all(Char::isDigit) }
        ?.toIntOrNull()?.takeIf { it in 1..count }
    val focus = remember { FocusRequester() }
    val go = { if (number != null) onGo(number) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = OrbitTheme.space.m),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(11) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(uiResources.getString(R.string.ui_number)) },
            supportingText = { Text(uiResources.getString(R.string.ui_choose_1_to, count)) },
            isError = input.isNotEmpty() && number == null,
            singleLine = true,
            shape = OrbitTheme.shapes.m,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() })
        )
        OrbitButton(uiResources.getString(R.string.ui_view_photo), go, Modifier.fillMaxWidth(), enabled = number != null)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
