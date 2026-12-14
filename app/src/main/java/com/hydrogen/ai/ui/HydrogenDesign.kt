package com.hydrogen.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * The Orbit mark: a ring with a small dot resting at 1 o'clock, like a moon on its path
 * (docs/ORBIT_DESIGN.md, section 1). The same drawing as [OrbitIndicator] when it isn't moving.
 */
@Composable
fun HydrogenMark(size: Dp, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    OrbitIndicator(spinning = false, modifier = modifier, size = size, ringColor = colors.muted, dotColor = colors.accent)
}

/** The adjacent reply header already supplies the activity mark. Keep its description still. */
@Composable
fun TypingIndicator(modifier: Modifier = Modifier, label: String = "Thinking") {
    Text(
        text = label,
        modifier = modifier.clearAndSetSemantics { contentDescription = "Orbit is ${label.lowercase()}" },
        style = MaterialTheme.typography.bodyMedium,
        color = OrbitTheme.colors.muted
    )
}

/** Small rounded-square icon tile in the accent, used on starter and onboarding cards. */
@Composable
fun BrandIconTile(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = OrbitTheme.colors.accent) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(OrbitTheme.shapes.s)
            .background(OrbitTheme.colors.accentSoft),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}
