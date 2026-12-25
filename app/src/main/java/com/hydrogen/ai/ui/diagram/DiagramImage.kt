package com.hydrogen.ai.ui.diagram

import android.graphics.Bitmap
import android.util.Size
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.DiagramKind
import com.hydrogen.ai.model.DiagramSource
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.ui.LocalStillPicture
import com.hydrogen.ai.ui.OrbitIndicator
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay

/** A diagram that can be shown: its [picture], or only the [size] it had while it is drawn again. */
internal class Diagram(val kind: DiagramKind, val job: DiagramJob, val picture: Bitmap?, val size: Size,
    /** Drawn while the reader looked on, so it fades in. */
    val fresh: Boolean = false)

/** The diagram for [block], or null while the source has to do: other code, not drawn yet, or not drawable. */
@Composable
internal fun rememberDiagram(block: MdBlock.CodeBlock): Diagram? {
    val kind = remember(block) { DiagramSource.kind(block) } ?: return null
    val drawer = LocalDiagramDrawer.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val orbit = OrbitTheme.colors
    val job = remember(block.code, kind, orbit, density) {
        DiagramJob(block.code, DiagramColors(orbit.dark, orbit.code.toArgb(), orbit.raised.toArgb(), orbit.surface2.toArgb(),
            orbit.text.toArgb(), orbit.muted.toArgb(), orbit.muted.toArgb()), density.density, density.fontScale.coerceIn(1f, 2f),
            chart = kind == DiagramKind.CHART)
    }
    var picture by remember(job) { mutableStateOf(drawer.ready(job)) }
    val fresh = remember(job) { picture == null }
    var size by remember(job) { mutableStateOf(drawer.knownSize(job)) }
    if (picture == null) {
        LaunchedEffect(job) {
            picture = drawer.draw(context, job)
            size = picture?.let { Size(it.width, it.height) }
        }
    }
    return size?.let { Diagram(kind, job, picture, it, fresh) }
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
    DiagramKind.MINDMAP -> R.string.diagram_mindmap
    DiagramKind.CHART -> R.string.diagram_chart
    DiagramKind.OTHER -> R.string.diagram_other
}

/**
 * The picture at its own size, or a little smaller when that is all it takes to fit into [room]; a wider one is for the
 * caller to scroll. A screen reader gets the kind of diagram and its source. [onOpen] is for a tap on it.
 */
@Composable
internal fun DiagramImage(diagram: Diagram, room: Dp, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val (width, height) = with(LocalDensity.current) { diagram.size.width.toDp() to diagram.size.height.toDp() }
    val fit = (room / width).takeIf { it in SMALLEST_FIT..1f } ?: 1f
    val open = stringResource(R.string.diagram_open)
    val tap = if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = open, role = Role.Button, onClick = onOpen)
    val place = modifier.then(tap).size(width * fit, height * fit)
    val picture = diagram.picture
    if (picture == null) {
        Box(place, contentAlignment = Alignment.Center) {
            val slow by produceState(false) { delay(300); value = true }
            if (slow) OrbitIndicator(spinning = true, size = 20.dp)
        }
        return
    }
    val motion = OrbitTheme.motion
    val still = LocalStillPicture.current
    val shown = remember(picture) { Animatable(if (diagram.fresh && !still) 0f else 1f) }
    LaunchedEffect(shown) { shown.animateTo(1f, motion.enter()) }
    val image = remember(picture) { picture.asImageBitmap() }
    Image(image,
        contentDescription = stringResource(R.string.diagram_description, stringResource(diagram.kind.label()), diagram.job.source),
        modifier = place.graphicsLayer { alpha = shown.value })
}

private const val SMALLEST_FIT = 0.75f
