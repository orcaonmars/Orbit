package com.hydrogen.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlin.math.cos
import kotlin.math.sin

/*
 * Orbit's one mark: a C that reads as a speech bubble, with a flat dot in its opening. The system surfaces use
 * vector copies of it (res/drawable/ic_launcher_*, ic_splash_mark_art, ic_orbit_glyph) and the web page has
 * docs/site/mark.svg. BrandMarkTest checks that they all share these shapes.
 */

/** Where the dot rests when nothing is happening: in the middle of the C's opening, as in the logo. */
internal const val REST_DEGREES = -45f

/** The bubble's tail, in the 108-unit launcher grid. */
internal const val MARK_TAIL = "M33.35 67.62Q34.1 68.75 33.83 70.45L32.58 76.68Q32.28 78.04 33.63 77.66L40.15 75.8Q41.52 75.42 " +
    "42.76 76.05L43.5 72.2L37 66.25Z"

private val tail by lazy { PathParser().parsePathString(MARK_TAIL).toPath() }

/** The mark at the bolder weight of ic_orbit_glyph, turned so that its dot is at [degrees]. */
internal fun DrawScope.drawOrbitMark(ringColor: Color, dotColor: Color, degrees: Float = REST_DEGREES) {
    val unit = size.minDimension / 60f
    withTransform({
        rotate(degrees - REST_DEGREES)
        translate(center.x - 54f * unit, center.y - 54f * unit)
        scale(unit, unit, Offset.Zero)
    }) {
        drawPath(tail, ringColor)
        drawArc(ringColor, startAngle = 0f, sweepAngle = 270f, useCenter = false,
            topLeft = Offset(33.5f, 33.5f), size = Size(41f, 41f), style = Stroke(10f, cap = StrokeCap.Round))
        drawCircle(dotColor, radius = 6.5f, center = Offset(68.5f, 39.5f))
    }
}

/**
 * The mark as a thin line, for the Stop button's edge and the voice screen, where the full weight would cover
 * what is inside it. It leaves out the tail but keeps the C and the dot. The opening is as wide as it looks in
 * the full mark, where the round ends of the heavy C take up a third of it.
 */
internal fun DrawScope.drawThinOrbitMark(
    ringColor: Color, dotColor: Color, degrees: Float, radius: Float, ringWidth: Float, dotRadius: Float
) {
    drawArc(ringColor, startAngle = degrees + 30f, sweepAngle = 300f, useCenter = false,
        topLeft = center - Offset(radius, radius), size = Size(radius * 2f, radius * 2f),
        style = Stroke(ringWidth, cap = StrokeCap.Round))
    val turn = Math.toRadians(degrees.toDouble())
    drawCircle(dotColor, dotRadius, center + Offset(radius * cos(turn).toFloat(), radius * sin(turn).toFloat()))
}

/** The mark beside a title. Decorative. */
@Composable
fun OrbitMark(size: Dp, modifier: Modifier = Modifier) {
    val colors = OrbitTheme.colors
    Canvas(modifier.size(size)) { drawOrbitMark(colors.text, colors.accent) }
}
