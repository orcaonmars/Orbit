package com.hydrogen.ai.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.components.OrbitListRow
import com.hydrogen.ai.ui.theme.LocalOrbitShapeTokens
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File

/**
 * The + in the composer: three large tiles (Camera, Photos, Files), then recent screenshots, voice chat and a quiet
 * row for saved prompts. [voiceChatReady] is false while something is waiting to be sent. Camera is
 * left out on devices without a camera app to take photos with.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachSheet(
    onDismiss: () -> Unit,
    onCamera: (() -> Unit)?,
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    onScreenshots: (() -> Unit)?,
    onVoiceChat: (() -> Unit)?,
    voiceChatReady: Boolean,
    onPictures: (() -> Unit)?,
    onSavedPrompts: () -> Unit
) {
    val uiResources = LocalResources.current
    val orbit = OrbitTheme.colors
    val shapes = LocalOrbitShapeTokens.current
    ModalBottomSheet(
        modifier = Modifier.orbitLift(),
        onDismissRequest = onDismiss,
        // Open in full, so the rows below the tiles are never hidden under the edge.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = shapes.sheet,
        containerColor = orbit.raised
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitTheme.space.xl)
                .padding(bottom = OrbitTheme.space.xxl),
            verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
        ) {
            Text(uiResources.getString(R.string.ui_add_to_your_message), Modifier.semantics { heading() }, style = OrbitTheme.type.titleLarge, color = orbit.text)
            AttachChoices(onCamera, onPhotos, onFiles)
            if (onScreenshots != null) {
                OrbitListRow(uiResources.getString(R.string.ui_recent_screenshots), onScreenshots, leadingIcon = OrbitIcons.Phone,
                    subtitle = uiResources.getString(R.string.ui_choose_screenshots_in_albums_only_your_recent_picks_appear))
            }
            if (onVoiceChat != null) {
                OrbitListRow(uiResources.getString(R.string.ui_voice_chat), onVoiceChat, leadingIcon = OrbitIcons.Waveform, enabled = voiceChatReady,
                    subtitle = uiResources.getString(if (voiceChatReady) R.string.ui_voice_chat_hint else R.string.ui_voice_chat_after_message))
            }
            if (onPictures != null) {
                OrbitListRow(uiResources.getString(R.string.picture_title), onPictures, leadingIcon = OrbitIcons.Image,
                    subtitle = uiResources.getString(R.string.picture_hint))
            }
            TextButton(onClick = onSavedPrompts, modifier = Modifier.fillMaxWidth()) {
                Icon(OrbitIcons.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(OrbitTheme.space.xs))
                Text(uiResources.getString(R.string.ui_saved_prompts), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun AttachChoices(onCamera: (() -> Unit)?, onPhotos: () -> Unit, onFiles: () -> Unit) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (onCamera == null) 2 else 3
        val minTile = 84.dp * LocalDensity.current.fontScale
        if (maxWidth < minTile * columns + space.m * (columns - 1)) {
            Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
                onCamera?.let { OrbitListRow(uiResources.getString(R.string.ui_camera), it, leadingIcon = OrbitIcons.Camera) }
                OrbitListRow(uiResources.getString(R.string.ui_photos_5e3147a), onPhotos, leadingIcon = OrbitIcons.Image)
                OrbitListRow(uiResources.getString(R.string.ui_files), onFiles, leadingIcon = OrbitIcons.File)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(space.m)) {
                onCamera?.let { AttachTile(OrbitIcons.Camera, uiResources.getString(R.string.ui_camera), it, Modifier.weight(1f)) }
                AttachTile(OrbitIcons.Image, uiResources.getString(R.string.ui_photos_5e3147a), onPhotos, Modifier.weight(1f))
                AttachTile(OrbitIcons.File, uiResources.getString(R.string.ui_files), onFiles, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AttachTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val orbit = OrbitTheme.colors
    val shapes = LocalOrbitShapeTokens.current
    Column(
        modifier = modifier
            .heightIn(min = 96.dp)
            .clip(shapes.l)
            .background(orbit.surface2)
            .border(1.dp, orbit.line, shapes.l)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(OrbitTheme.space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = orbit.accent, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(OrbitTheme.space.s))
        Text(label, style = MaterialTheme.typography.labelLarge, color = orbit.text)
    }
}
