package com.hydrogen.ai.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Swap pages in place. There is never a second, outgoing tree of live controls. */
@Composable
internal fun Modifier.orbitArrival(page: Any? = Unit): Modifier {
    val motion = OrbitTheme.motion
    if (motion.reduced) return this
    var arrived by remember(page) { mutableStateOf(false) }
    if (arrived) return this
    val opacity = remember(page) { Animatable(.72f) }
    LaunchedEffect(page) {
        opacity.animateTo(1f, motion.enter())
        arrived = true
    }
    return graphicsLayer { alpha = opacity.value }
}

/**
 * One short spatial settle. Material owns the actual dialog, anchors, gestures and dismissal.
 * Keep the layer only while travelling, and never replay it after the motion setting changes.
 */
@Composable
internal fun Modifier.orbitLift(fast: Boolean = false): Modifier {
    val motion = OrbitTheme.motion
    var settled by remember { mutableStateOf(motion.reduced) }
    if (settled) return this
    if (motion.reduced) {
        SideEffect { settled = true }
        return this
    }
    val remaining = remember { Animatable(1f) }
    val travel = if (fast) OrbitTheme.space.xs else OrbitTheme.space.s
    LaunchedEffect(remaining) {
        remaining.animateTo(0f, motion.spatial(fast))
        settled = true
    }
    return remember(this, remaining, travel) {
        graphicsLayer { translationY = travel.toPx() * remaining.value }
    }
}
