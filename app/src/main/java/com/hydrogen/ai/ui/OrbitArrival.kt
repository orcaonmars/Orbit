package com.hydrogen.ai.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
