package com.hydrogen.ai.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.ui.theme.OrbitTheme

/** A short sunrise along the same path used in desktop controls. It rests between selections. */
@Composable
internal fun EffortOrbit(mode: ReasoningMode, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    val motion = OrbitTheme.motion
    val position by animateFloatAsState(
        when (mode) {
            ReasoningMode.LOW -> .18f
            ReasoningMode.AUTO, ReasoningMode.MEDIUM -> .50f
            ReasoningMode.HIGH -> .74f
            ReasoningMode.EXTRA_HIGH -> .81f
            ReasoningMode.ULTRA -> .87f
        },
        motion.panel(), label = "effort-sun"
    )
    val color by animateColorAsState(
        if (mode == ReasoningMode.AUTO) colors.faint else colors.accent,
        motion.enter(), label = "effort-tint"
    )
    val light by animateFloatAsState(
        when (mode) {
            ReasoningMode.AUTO, ReasoningMode.LOW -> 0f
            ReasoningMode.MEDIUM -> .45f
            ReasoningMode.HIGH -> .8f
            else -> 1f
        },
        motion.panel(), label = "effort-light"
    )
    Box(modifier.drawWithCache {
        val factor = size.width / 88f
        val line = Stroke(width = (1f / factor).coerceAtLeast(1.2f))
        fun horizon(inset: Float, y: Float, controlY: Float) = Path().apply {
            moveTo(inset, y)
            quadraticTo(44f, controlY, 88f - inset, y)
        }
        val sky = horizon(2f, 27f, -9f)
        val middle = horizon(8f, 30f, 1f)
        val near = horizon(16f, 32f, 11f)
        val glint = Path().apply {
            moveTo(20f, 1f)
            quadraticTo(21f, 5f, 25f, 6f)
            quadraticTo(21f, 7f, 20f, 11f)
            quadraticTo(19f, 7f, 15f, 6f)
            quadraticTo(19f, 5f, 20f, 1f)
        }
        onDrawBehind {
            scale(factor, Offset.Zero) {
                val p = position
                val t = light
                val tint = color
                val centre = Offset(2f + 84f * p, 27f - 72f * p * (1f - p))
                drawPath(sky, tint, alpha = .45f, style = line)
                drawPath(middle, tint, alpha = .65f * t, style = line)
                drawPath(near, tint, alpha = .32f * t, style = line)
                drawCircle(tint, 10f, centre, alpha = .14f)
                drawCircle(tint, 5.5f, centre)
                val stars = ((t - .45f) * 2).coerceIn(0f, 1f)
                drawPath(glint, tint, alpha = stars)
                drawCircle(tint, 1.4f, Offset(35f, 3f), alpha = stars)
                drawCircle(tint, 1.6f, Offset(67f, 6f), alpha = stars)
            }
        }
    })
}
