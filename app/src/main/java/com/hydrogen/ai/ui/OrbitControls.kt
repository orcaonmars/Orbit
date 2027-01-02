package com.hydrogen.ai.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.accentEdge
import kotlin.math.round

/** True when the phone's animations are turned off (Settings > Accessibility > Remove animations). */
@Composable
fun rememberReducedMotion(): Boolean = OrbitTheme.motion.reduced

/**
 * The dot's angle on the ring, in degrees clockwise from 3 o'clock. While [spinning] it goes round once every
 * 1.2 s; when it stops it returns along the shortest arc to [REST_DEGREES]. Reduced motion keeps it at rest.
 */
@Composable
internal fun rememberOrbitAngle(spinning: Boolean, reducedMotion: Boolean): androidx.compose.runtime.State<Float> {
    val motion = OrbitTheme.motion
    val angle = remember { Animatable(REST_DEGREES) }
    LaunchedEffect(spinning, reducedMotion) {
        if (spinning && !reducedMotion) {
            // An endless spec, so the system (and tests) know there is nothing to wait for.
            angle.animateTo(angle.value + 360f, infiniteRepeatable(tween(motion.cycleMs, easing = LinearEasing)))
        } else {
            val turns = round((angle.value - REST_DEGREES) / 360f)
            val target = REST_DEGREES + turns * 360f
            if (reducedMotion) angle.snapTo(target) else if (angle.value != target) angle.animateTo(target, motion.enter())
        }
    }
    return angle.asState()
}

/**
 * The sign of life beside a reply. While Pagoda is thinking or writing, one dot travels a tilted hairline orbit; at
 * rest it is the logo. Reduced motion keeps the dot still.
 * Decorative; the caller gives screen readers the words.
 */
@Composable
fun OrbitIndicator(
    spinning: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    ringColor: Color = OrbitTheme.colors.muted,
    dotColor: Color = OrbitTheme.colors.accent
) {
    val degrees by rememberOrbitAngle(spinning, rememberReducedMotion())
    val orbit by animateFloatAsState(if (spinning) 1f else 0f, OrbitTheme.motion.enter(), label = "orbit")
    Canvas(modifier.size(size)) {
        if (orbit < 1f) drawOrbitMark(ringColor.faded(1f - orbit), dotColor.faded(1f - orbit))
        if (orbit > 0f) drawThinkingOrbit(ringColor.faded(orbit), dotColor.faded(orbit), degrees)
    }
}

private fun Color.faded(by: Float) = copy(alpha = alpha * by)

/**
 * The sun button: Pagoda's one filled accent circle. Send, voice chat and the dictation check use it. With
 * [stopping] it becomes Stop while a reply streams: a small rounded square in the middle and the orbit
 * indicator running round the edge.
 */
@Composable
fun SunButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    stopping: Boolean = false
) {
    val colors = OrbitTheme.colors
    val fill by animateColorAsState(if (enabled) colors.accentFill else colors.surface2, OrbitTheme.motion.tap(), label = "sun-fill")
    val tint by animateColorAsState(if (enabled) colors.onAccent else colors.faint, OrbitTheme.motion.tap(), label = "sun-icon")
    val degrees by rememberOrbitAngle(stopping, rememberReducedMotion())
    // Keep keyboard focus, not an unfinished key press. A finger that landed on Stop
    // must not send a new draft (or open voice) if the reply finishes before lift-off.
    val presses = remember(contentDescription) { MutableInteractionSource() }
    val currentPresses by rememberUpdatedState(presses)
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clip(CircleShape)
            .background(fill)
            .then(if (enabled) Modifier.accentEdge(colors, CircleShape) else Modifier)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val started = currentPresses
                    val up = waitForUpOrCancellation(PointerEventPass.Initial)
                    if (started !== currentPresses) up?.consume()
                }
            }
            .clickable(interactionSource = presses, indication = LocalIndication.current,
                enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        if (stopping || icon === OrbitIcons.ArrowUpward) {
            val target = if (stopping) 1f else 0f
            val motion = OrbitTheme.motion
            val morph by animateFloatAsState(target, motion.spatial(fast = true), label = "composer-action")
            Canvas(Modifier.size(size)) {
                val fraction = if (motion.reduced) target else morph.coerceIn(0f, 1f)
                drawSendStop(tint, fraction)
                if (fraction > 0f) {
                    val s = this.size.minDimension
                    drawThinOrbitMark(tint.copy(alpha = 0.35f * fraction), tint.copy(alpha = fraction), degrees,
                        radius = s * 0.35f, ringWidth = s * 0.035f, dotRadius = s * 0.05f)
                }
            }
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
        }
    }
}

/**
 * In the 24-unit icon grid, contract the arrowhead into the shaft as the shaft widens
 * into Stop. Hit testing, spoken label and action always use the current state, not this frame.
 */
private fun DrawScope.drawSendStop(tint: Color, fraction: Float) {
    val unit = size.minDimension / 48f
    val rest = 1f - fraction
    val arrow = unit * rest
    val halfStroke = .875f * unit
    val halfSquare = size.minDimension * .15f
    val halfWidth = halfStroke * rest + halfSquare * fraction
    val halfHeight = 8f * arrow + halfWidth
    val corner = halfStroke * rest + halfSquare * .4f * fraction
    drawRoundRect(tint, center - Offset(halfWidth, halfHeight), Size(2f * halfWidth, 2f * halfHeight),
        CornerRadius(corner))
    if (rest > 0f) {
        val tip = center - Offset(0f, 8f * arrow)
        val wing = Offset(6.5f * arrow, 6.5f * arrow)
        drawLine(tint, tip, tip + wing, 2f * halfStroke, StrokeCap.Round)
        drawLine(tint, tip, tip + wing.copy(x = -wing.x), 2f * halfStroke, StrokeCap.Round)
    }
}

/** Text buttons use the same control corner as OrbitButton, instead of Material's default full pill. */
val OrbitButtonShape @Composable get() = OrbitTheme.shapes.m
