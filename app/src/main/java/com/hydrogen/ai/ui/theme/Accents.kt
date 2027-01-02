package com.hydrogen.ai.ui.theme

import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.ContrastPolicy

/*
 * Pagoda has one accent at a time and no gradients (docs/ORBIT_DESIGN.md, section 1). The choices live in
 * [OrbitAccents]; these helpers give an accent's colors for the theme in effect, e.g. for the picker swatches,
 * which show every accent at once.
 */

/** The accent's fill (the sun button color) in a dark or light theme. */
fun OrbitAccent.fillFor(dark: Boolean): Color = if (dark) nightFill else paperFill

/** The color drawn on [fillFor]. */
fun OrbitAccent.onFillFor(dark: Boolean): Color = if (dark) nightOn else paperOn

/** The text-safe accent (links, the orbit dot) in a dark or light theme. */
fun OrbitAccent.textFor(dark: Boolean): Color = if (dark) nightAccent else paperAccent

/** The outline that keeps an accent fill visible: the fill itself, or the text-safe accent where the fill is too close to the page. */
fun OrbitAccent.edgeFor(dark: Boolean): Color =
    edge(fillFor(dark), textFor(dark), (if (dark) OrbitPalettes.Night else OrbitPalettes.Paper).bg)

/** [OrbitAccent.edgeFor] for the accent in effect. */
val OrbitPalette.accentEdge: Color get() = edge(accentFill, accent, bg)

private fun edge(fill: Color, accent: Color, page: Color): Color =
    if (ContrastPolicy.contrastRatio(fill.toArgb(), page.toArgb()) >= 3.0) fill else accent

/** Outlines an accent fill with [edge] where it needs one, and draws nothing where it does not. */
fun Modifier.accentEdge(fill: Color, edge: Color, shape: Shape): Modifier =
    if (edge == fill) this else border(1.dp, edge, shape)

fun Modifier.accentEdge(palette: OrbitPalette, shape: Shape): Modifier = accentEdge(palette.accentFill, palette.accentEdge, shape)
