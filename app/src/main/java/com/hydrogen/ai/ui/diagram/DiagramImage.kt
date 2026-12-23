package com.hydrogen.ai.ui.diagram

import android.graphics.Bitmap
import android.util.Size
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.hydrogen.ai.R
import com.hydrogen.ai.model.DiagramKind
import com.hydrogen.ai.model.DiagramSource
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.ui.theme.OrbitTheme

/** A diagram that can be shown: its [picture], or only the [size] it had while it is drawn again. */
internal class Diagram(val kind: DiagramKind, val source: String, val picture: Bitmap?, val size: Size)

/** The diagram for [block], or null while the source has to do: other code, not drawn yet, or not drawable. */
@Composable
internal fun rememberDiagram(block: MdBlock.CodeBlock): Diagram? {
    val kind = remember(block) { DiagramSource.kind(block) } ?: return null
    val drawer = LocalDiagramDrawer.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val orbit = OrbitTheme.colors
    val job = remember(block.code, orbit, density) {
        DiagramJob(block.code, DiagramColors(orbit.dark, orbit.code.toArgb(), orbit.raised.toArgb(), orbit.surface2.toArgb(),
            orbit.text.toArgb(), orbit.muted.toArgb(), orbit.muted.toArgb()), density.density, density.fontScale.coerceIn(1f, 2f))
    }
    var picture by remember(job) { mutableStateOf(drawer.ready(job)) }
    var size by remember(job) { mutableStateOf(drawer.knownSize(job)) }
    if (picture == null) {
        LaunchedEffect(job) {
            picture = drawer.draw(context, job)
            size = picture?.let { Size(it.width, it.height) }
        }
    }
    return size?.let { Diagram(kind, block.code, picture, it) }
}

@StringRes
internal fun DiagramKind.label(): Int = when (this) {
    DiagramKind.FLOWCHART -> R.string.diagram_flowchart
    DiagramKind.SEQUENCE -> R.string.diagram_sequence
    DiagramKind.CLASS -> R.string.diagram_class
    DiagramKind.STATE -> R.string.diagram_state
    DiagramKind.ENTITY -> R.string.diagram_entity
    DiagramKind.GANTT -> R.string.diagram_gantt
    DiagramKind.PIE -> R.string.diagram_pie
    DiagramKind.OTHER -> R.string.diagram_other
}

/** The picture at its own size. A screen reader gets the kind of diagram and its source. */
@Composable
internal fun DiagramImage(diagram: Diagram, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val place = with(density) { modifier.size(diagram.size.width.toDp(), diagram.size.height.toDp()) }
    val picture = diagram.picture
    if (picture == null) Box(place)
    else Image(remember(picture) { picture.asImageBitmap() },
        contentDescription = stringResource(R.string.diagram_description, stringResource(diagram.kind.label()), diagram.source),
        modifier = place)
}
