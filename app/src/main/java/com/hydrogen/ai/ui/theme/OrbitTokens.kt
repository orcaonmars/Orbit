package com.hydrogen.ai.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared Pagoda design tokens. Use the same 6, 10, 16 and 20 dp corners as the desktop
 * app for small details, controls, cards and panels.
 *
 * Used by both the Material defaults and Pagoda components.
 */
@Immutable
data class OrbitSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val compact: Dp = 6.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val xxxl: Dp = 32.dp,
    val huge: Dp = 48.dp,
    /** The smallest tappable height (Material's 48 dp). A size for touch targets, not a gap between things. */
    val touch: Dp = 48.dp,
    val row: Dp = 56.dp
)

@Immutable
data class OrbitShapeTokens(
    val xs: RoundedCornerShape = RoundedCornerShape(6.dp),
    val s: RoundedCornerShape = RoundedCornerShape(8.dp),
    val m: RoundedCornerShape = RoundedCornerShape(10.dp),
    val l: RoundedCornerShape = RoundedCornerShape(16.dp),
    val xl: RoundedCornerShape = RoundedCornerShape(20.dp),
    val pill: RoundedCornerShape = RoundedCornerShape(percent = 50),
    /** Your own message: 20 dp, with the top-end corner sharp (6 dp) so it reads as yours. */
    val bubble: RoundedCornerShape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomEnd = 20.dp, bottomStart = 20.dp),
    /** Photo thumbnails in a grid and the reading strip. */
    val thumb: RoundedCornerShape = RoundedCornerShape(10.dp),
    val drawer: RoundedCornerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
    /** Top corners of bottom sheets. */
    val sheet: RoundedCornerShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
)

internal fun OrbitShapeTokens.materialShapes() = Shapes(
    extraSmall = xs,
    small = s,
    medium = m,
    large = l,
    extraLarge = xl
)

/** Central durations and easing for UI animation. Consumers must respect reduced motion. */
@Immutable
data class OrbitMotionTokens(val reduced: Boolean = false) {
    val instantMs = 0
    val fastMs = if (reduced) 0 else 100
    val standardMs = if (reduced) 0 else 150
    val panelMs = if (reduced) 0 else 200
    val sheetMs = if (reduced) 0 else 300
    val followMs = if (reduced) 0 else 128
    val cycleMs = 1_200
    val standardEasing: Easing = CubicBezierEasing(0.22f, 0.75f, 0.24f, 1f)
    // Material's standard motion for moving things. Material 1.4 already gives its own components that scheme and
    // keeps the API for naming it internal, so these springs carry the same numbers.
    fun spatial(fast: Boolean = false): FiniteAnimationSpec<Float> = when {
        reduced -> snap()
        fast -> spring(dampingRatio = .90f, stiffness = 1_400f)
        else -> spring(dampingRatio = .90f, stiffness = 700f)
    }

    /** A livelier settle, for the message you send and nothing routine. */
    fun arrival(): FiniteAnimationSpec<Float> = if (reduced) snap() else spring(dampingRatio = .80f, stiffness = 380f)

    fun <T> tap() = tween<T>(fastMs, easing = standardEasing)
    fun <T> enter() = tween<T>(standardMs, easing = standardEasing)
    fun <T> paragraph() = tween<T>(if (reduced) 0 else 120, easing = standardEasing)
    fun <T> panel() = tween<T>(panelMs, easing = standardEasing)
}

/** The three icon sizes: beside small text, in rows and buttons, and on its own. */
@Immutable
data class OrbitIconSizes(val s: Dp = 16.dp, val m: Dp = 20.dp, val l: Dp = 24.dp)

/** How wide a column may grow: text to read, a dialog or sheet, a settings page, and the chat. */
@Immutable
data class OrbitWidths(val prose: Dp = 420.dp, val sheet: Dp = 560.dp, val page: Dp = 640.dp, val chat: Dp = 720.dp)

internal val LocalOrbitSpacing = staticCompositionLocalOf { OrbitSpacing() }
internal val LocalOrbitShapeTokens = staticCompositionLocalOf { OrbitShapeTokens() }
internal val LocalOrbitMotionTokens = staticCompositionLocalOf { OrbitMotionTokens() }
internal val LocalOrbitTypography = staticCompositionLocalOf<Typography> { OrbitTypography }
