package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.delay

import com.hydrogen.ai.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme

/** A wait this short shows nothing: most replies start sooner, and a flash of "Thinking" would only distract. */
internal const val WAIT_SHOWN_AFTER_S = 1
internal const val WAIT_COUNTED_AFTER_S = 3

/** Whole seconds since [askedAtEpochMs], or since this was first shown. Stays at 0 while not [waiting]. */
@Composable
internal fun rememberWaited(replyId: String, waiting: Boolean, askedAtEpochMs: Long?): State<Int> {
    val firstShown = rememberSaveable(replyId) { System.currentTimeMillis() }
    val waited = remember(replyId, waiting, askedAtEpochMs) {
        mutableIntStateOf(if (waiting) secondsSince(askedAtEpochMs ?: firstShown) else 0)
    }
    LaunchedEffect(waited) {
        while (waiting) {
            delay(1_000)
            waited.intValue = maxOf(waited.intValue + 1, secondsSince(askedAtEpochMs ?: firstShown))
        }
    }
    return waited
}

private fun secondsSince(epochMs: Long) = ((System.currentTimeMillis() - epochMs) / 1_000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

/** "Thinking", and how long for once that is worth knowing. */
internal fun thinkingWords(resources: Resources, waited: Int): String =
    if (waited < WAIT_COUNTED_AFTER_S) resources.getString(R.string.ui_thinking)
    else resources.getString(R.string.reply_thinking_for, waited)

/**
 * The adjacent reply header already supplies the activity mark. Keep its description still: the seconds are only
 * drawn, so a screen reader is not told each one. The line keeps its place from the start, so nothing moves.
 */
@Composable
internal fun TypingIndicator(modifier: Modifier = Modifier, label: String? = null, waited: Int = WAIT_SHOWN_AFTER_S) {
    val uiResources = LocalResources.current
    val status = label ?: if (waited < WAIT_SHOWN_AFTER_S) "" else thinkingWords(uiResources, waited)
    Text(
        text = status,
        // "Pagoda is thinking" for the plain state; a full sentence, such as a wait before retrying, reads as is.
        modifier = modifier.clearAndSetSemantics {
            if (status.isEmpty()) return@clearAndSetSemantics
            if (label == null) {
                contentDescription = uiResources.getString(R.string.ui_orbit_is_thinking)
            } else if (label.endsWith(".") || label.endsWith("。")) {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            } else {
                contentDescription = uiResources.getString(R.string.ui_orbit_is, status.lowercase())
            }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = OrbitTheme.colors.muted
    )
}

/** Small rounded-square icon tile on onboarding cards. Neutral: the accent is kept for the one primary action. */
@Composable
fun BrandIconTile(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = OrbitTheme.colors.muted) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(OrbitTheme.shapes.s)
            .background(OrbitTheme.colors.surface2),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(OrbitTheme.icon.m))
    }
}
