package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.PhotoCoverage
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** The reader reports photo numbers in attachment order. Keep separate gaps distinct. */
private fun photoRanges(numbers: List<Int>): String = buildList {
    var start = 0
    for (i in numbers.indices) {
        if (i < numbers.lastIndex && numbers[i + 1] == numbers[i] + 1) continue
        add(if (start == i) numbers[i].toString() else "${numbers[start]}–${numbers[i]}")
        start = i + 1
    }
}.joinToString()

/** Orbit's coverage stays separate from the provider's answer, including for screen readers. */
@Composable
internal fun PhotoCoverageNotice(coverage: PhotoCoverage, canRetry: Boolean, sending: Boolean, onRetry: () -> Unit) {
    val res = LocalResources.current
    val space = OrbitTheme.space
    Column(verticalArrangement = Arrangement.spacedBy(space.xs)) {
        val warning = buildList {
            if (coverage.missing.isNotEmpty()) add(res.getQuantityString(
                R.plurals.photo_missing, coverage.missing.size, photoRanges(coverage.missing)
            ))
            if (coverage.overviewOnly.isNotEmpty()) add(res.getQuantityString(
                R.plurals.photo_overview_only, coverage.overviewOnly.size, photoRanges(coverage.overviewOnly)
            ))
            if (coverage.maybeCounted) add(res.getString(R.string.photo_may_still_count))
        }.joinToString("\n")
        Text(warning, style = MaterialTheme.typography.bodyMedium, color = OrbitTheme.colors.warning,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (canRetry) {
            TextButton(onClick = onRetry, enabled = !sending, modifier = Modifier.heightIn(min = space.touch)) {
                Text(res.getString(R.string.photo_retry_batches))
            }
        }
    }
}

/** One touch target for the whole batch. Only the first three private thumbnails are requested. */
@Composable
internal fun DraftPhotoStack(photos: List<AttachmentManifestItem>, removal: DraftPhotoRemoval?) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val thumb = OrbitTheme.shapes.thumb
    PhotoTarget(photos, 0, removal = removal) {
        Box(
            Modifier.widthIn(min = space.huge + space.xxxl + space.m).heightIn(min = space.row + space.s)
                .clearAndSetSemantics { contentDescription = uiResources.getString(R.string.ui_review_photos, photos.size) }
        ) {
            // The front cover opens at the first photo. Its neighbours fan out symmetrically.
            for (i in minOf(photos.lastIndex, 2) downTo 0) {
                val side = when (i) {
                    2 -> 1
                    1 -> -1
                    else -> 0
                }
                Box(
                    Modifier.align(Alignment.Center)
                        .offset(x = space.l * side, y = if (side == 0) -space.xs else 0.dp)
                        .rotate(12f * side)
                        .background(colors.raised, thumb)
                        .border(space.xxs, colors.raised, thumb)
                ) {
                    AttachmentThumbnail(photos[i].localUri, "", 160, Modifier.size(space.touch))
                }
            }
            Text(
                text = photos.size.toString(),
                style = OrbitTheme.type.labelMedium,
                color = colors.onAccent,
                modifier = Modifier.align(Alignment.BottomEnd).background(colors.accentFill, OrbitTheme.shapes.pill)
                    .padding(horizontal = space.s, vertical = space.xxs).width(IntrinsicSize.Max)
            )
        }
    }
}

/** Advance only when the reader reports a new part, never on a timer. */
@Composable
internal fun PhotoReadingIndicator(status: PhotoReadingStatus, modifier: Modifier = Modifier) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val progress = status.fraction.coerceIn(0f, 1f)
    val fraction = key(status.replyId) {
        val drawn by animateFloatAsState(progress, animationSpec = OrbitTheme.motion.enter(), label = "photoReading")
        drawn
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(space.m)) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { fraction },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
                strokeWidth = space.xs,
                strokeCap = StrokeCap.Round,
                modifier = Modifier.size(space.xxxl + space.s)
                    .semantics { contentDescription = uiResources.getString(R.string.ui_photo_reading_progress) }
            )
            Icon(OrbitIcons.Image, null, Modifier.size(space.xl), tint = OrbitTheme.colors.text)
        }
        Text(
            text = if (status.first == status.last) uiResources.getString(R.string.ui_reading_photo_1_d_of_2_d, status.first, status.total)
            else uiResources.getString(R.string.ui_reading_1_d_to_2_d_of_3_d, status.first, status.last, status.total),
            style = OrbitTheme.type.bodyMedium,
            color = OrbitTheme.colors.text,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = if (status.first == status.last)
                    uiResources.getString(R.string.ui_orbit_is_reading_photo_1_d_of_2_d, status.first, status.total)
                else uiResources.getString(R.string.ui_orbit_is_reading_photos_1_d_to_2_d, status.first, status.last, status.total)
                liveRegion = LiveRegionMode.Polite
            }
        )
    }
}
