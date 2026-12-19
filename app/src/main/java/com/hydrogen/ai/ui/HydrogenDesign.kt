package com.hydrogen.ai.ui

import androidx.compose.ui.platform.LocalResources

import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme

/** The launcher and Quick Settings silhouette, tinted by the active Orbit accent. Decorative beside a title. */
@Composable
fun OrbitMark(size: Dp, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(R.drawable.ic_tile_hydrogen),
        contentDescription = null,
        tint = OrbitTheme.colors.accent,
        modifier = modifier.size(size)
    )
}

/** The adjacent reply header already supplies the activity mark. Keep its description still. */
@Composable
fun TypingIndicator(modifier: Modifier = Modifier, label: String? = null) {
    val uiResources = LocalResources.current
    val status = label ?: uiResources.getString(R.string.ui_thinking)
    Text(
        text = status,
        // "Orbit is thinking" for the plain state; a full sentence, such as a wait before retrying, reads as is.
        modifier = modifier.clearAndSetSemantics {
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
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}
