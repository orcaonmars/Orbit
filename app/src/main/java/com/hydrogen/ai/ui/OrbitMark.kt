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
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlin.math.cos
import kotlin.math.sin

/*
 * Pagoda's one mark: a tilted orbit with a flat dot in its gap. The drawings are the files in docs/brand/source. The
 * system surfaces use vector copies of them (res/drawable/ic_launcher_*, ic_splash_mark_art, ic_orbit_glyph) and the
 * web page has docs/site/mark.svg. BrandMarkTest checks that they all share these shapes.
 */

/** Where the dot rests when nothing is happening: in the orbit's gap, as in the logo. */
internal const val REST_DEGREES = -65f

/** The orbit in app.svg, in the 108-unit launcher grid. */
internal const val MARK_ORBIT = "M46.44 43.95A30 12.5 -30 1 0 73.39 35.6"

/** The orbit in micro.svg, in a 16-unit grid: rounder and heavier, for less than 24 dp. */
internal const val SMALL_MARK_ORBIT = "M5.57 6.57A6.5 2.9 -28 1 0 12.75 4.69"

private val orbit by lazy { PathParser().parsePathString(MARK_ORBIT).toPath() }
private val smallOrbit by lazy { PathParser().parsePathString(SMALL_MARK_ORBIT).toPath() }

internal fun DrawScope.drawOrbitMark(ringColor: Color, dotColor: Color) {
    val small = size.minDimension < 24.dp.toPx()
    val unit = size.minDimension / if (small) 16f else 60f
    val middle = if (small) 8f else 54f
    withTransform({
        translate(center.x - middle * unit, center.y - middle * unit)
        scale(unit, unit, Offset.Zero)
    }) {
        drawPath(if (small) smallOrbit else orbit, ringColor,
            style = Stroke(if (small) 1.5f else 4.5f, cap = StrokeCap.Round))
        if (small) drawCircle(dotColor, radius = 2f, center = Offset(9f, 5f))
        else drawCircle(dotColor, radius = 6f, center = Offset(59.32f, 37.85f))
    }
}

/** How far the thinking orbit leans, up to the right. */
internal const val ORBIT_TILT = -30f

/** The orbit's height for its width. */
internal const val ORBIT_FLATNESS = 12.5f / 30f

/** Pagoda thinking: a flat dot at [degrees] of a tilted hairline ellipse. */
internal fun DrawScope.drawThinkingOrbit(ringColor: Color, dotColor: Color, degrees: Float) {
    val dot = size.minDimension * 0.1f
    val a = size.minDimension / 2f - dot
    val b = a * ORBIT_FLATNESS
    val turn = Math.toRadians(degrees.toDouble())
    withTransform({ rotate(ORBIT_TILT) }) {
        drawOval(ringColor, center - Offset(a, b), Size(a * 2f, b * 2f), style = Stroke(1.dp.toPx()))
        drawCircle(dotColor, dot, center + Offset(a * cos(turn).toFloat(), b * sin(turn).toFloat()))
    }
}

/**
 * A thin ring with a dot in its gap, for the Stop button's edge and the voice screen, where a tilted orbit would
 * cross what is inside it.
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
