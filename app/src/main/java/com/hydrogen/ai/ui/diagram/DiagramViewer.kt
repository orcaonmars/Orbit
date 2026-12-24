package com.hydrogen.ai.ui.diagram

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One drawing on the whole screen, drawn live so it stays sharp when zoomed. The picture from the reply stands in its place
 * until then, and stays when this phone can't open the page. The page is closed together with the view.
 */
@Composable
internal fun DiagramViewer(diagram: Diagram, onClose: () -> Unit) {
    val name = stringResource(diagram.kind.label())
    val spoken = stringResource(R.string.diagram_description, name, diagram.job.source)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val space = OrbitTheme.space
        val colors = OrbitTheme.colors
        // The colour the drawing was made for.
        Surface(color = colors.code, contentColor = colors.text, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().semantics { paneTitle = name }) {
                Row(Modifier.padding(space.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose, modifier = Modifier.size(space.touch)) {
                        Icon(OrbitIcons.Close, stringResource(R.string.ui_close))
                    }
                    Text(name, Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
                }
                Box(Modifier.weight(1f).fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
                    LiveDrawing(diagram)
                }
            }
        }
    }
}

@Composable
private fun LiveDrawing(diagram: Diagram) {
    val context = LocalContext.current
    // Android throws when the WebView is missing or being updated.
    val page = remember(diagram.job) { try { DiagramPage(context, onScreen = true) } catch (_: RuntimeException) { null } }
    var live by remember(page) { mutableStateOf(false) }
    if (page != null) {
        LaunchedEffect(page) {
            live = withTimeoutOrNull(HiddenPageDrawer.DRAW_LIMIT_MS) {
                page.open()
                page.show(diagram.job)
            } == true
        }
        DisposableEffect(page) { onDispose { page.close(stuck = false) } }
        AndroidView({
            page.web.apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        },
            Modifier.fillMaxSize().alpha(if (live) 1f else 0f))
    }
    val picture = diagram.picture
    if (!live && picture != null) {
        Image(remember(picture) { picture.asImageBitmap() }, contentDescription = null,
            modifier = Modifier.fillMaxSize().padding(OrbitTheme.space.l), contentScale = ContentScale.Fit)
    }
}
