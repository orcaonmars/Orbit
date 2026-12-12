package com.hydrogen.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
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

/**
 * Shown where a reply is about to appear: the orbit indicator turning, plus a word. With reduced motion the dot
 * stays still and the word carries the meaning. Screen readers hear "Orbit is thinking".
 */
@Composable
fun TypingIndicator(modifier: Modifier = Modifier, label: String = "Thinking") {
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = "Orbit is ${label.lowercase()}" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        OrbitIndicator(spinning = true, size = 16.dp)
        Spacer(Modifier.width(OrbitTheme.space.s))
        ShimmerLabel(label)
    }
}

/**
 * The word itself sweeps a soft highlight left to right on a [OrbitMotionTokens.shimmerMs] loop. Reduced motion
 * keeps it still in the muted colour.
 */
@Composable
private fun ShimmerLabel(label: String) {
    val colors = OrbitTheme.colors
    val style = MaterialTheme.typography.bodyMedium
    if (rememberReducedMotion()) {
        Text(label, style = style, color = colors.muted)
        return
    }
    val phase by rememberInfiniteTransition(label = "thinking-shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(OrbitTheme.motion.shimmerMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "thinking-shimmer-phase"
    )
    val base = colors.muted
    val highlight = colors.text
    // The brush is read at draw time, so the sweep moves without recomposing the row.
    val sweep = remember(base, highlight) {
        object : ShaderBrush() {
            override fun createShader(size: Size): Shader {
                val centre = size.width * (phase * 1.5f - 0.25f)
                val half = size.width * 0.35f
                return LinearGradientShader(
                    from = Offset(centre - half, 0f),
                    to = Offset(centre + half, 0f),
                    colors = listOf(base, highlight, base)
                )
            }
        }
    }
    Text(label, style = style.copy(brush = sweep))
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
