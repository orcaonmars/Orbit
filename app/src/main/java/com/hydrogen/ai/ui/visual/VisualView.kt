package com.hydrogen.ai.ui.visual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Visual
import com.hydrogen.ai.model.VisualSource
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonSize
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay

/** Puts a visual's message in the message box, where the person can send it. Null where there is no message box. */
internal val LocalVisualMessage = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** The one visual that runs. Starting another stops it, so a long chat never keeps several busy. */
private var running by mutableStateOf<Any?>(null)

private const val START_LIMIT_MS = 10_000L

/** Runs [visual] in its place in the reply, once the person asks for it. */
@Composable
internal fun VisualView(visual: Visual, modifier: Modifier = Modifier) {
    val me = remember(visual) { Any() }
    val usable = remember { VisualPage.supported }
    val large = remember(visual) { VisualSource.tooLarge(visual.html) }
    var stopped by remember(visual) { mutableStateOf<Int?>(null) }
    DisposableEffect(me) { onDispose { if (running === me) running = null } }
    DisableSelection {
        Column(modifier.fillMaxWidth()) {
            when {
                !usable -> Note(stringResource(R.string.visual_update))
                large -> Note(stringResource(R.string.visual_too_large))
                running === me -> RunningVisual(visual) { why -> stopped = why; if (running === me) running = null }
                else -> Note(stringResource(stopped ?: R.string.visual_offline), alert = stopped != null) {
                    OrbitButton(stringResource(if (stopped == null) R.string.visual_show else R.string.reply_try_again),
                        { stopped = null; running = me }, style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.M)
                }
            }
        }
    }
}

@Composable
private fun RunningVisual(visual: Visual, onStopped: (Int) -> Unit) {
    val context = LocalContext.current
    val orbit = OrbitTheme.colors
    val send = LocalVisualMessage.current
    var height by rememberSaveable { mutableIntStateOf(320) }
    var ready by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<VisualReport.Problem?>(null) }
    var ask by remember { mutableStateOf<String?>(null) }
    var refused by remember { mutableStateOf(false) }
    var sizes by remember { mutableIntStateOf(0) }
    val page = remember(visual, orbit) {
        val colors = VisualColors(orbit.dark, orbit.code.toArgb(), orbit.text.toArgb(), orbit.muted.toArgb(), orbit.line.toArgb(), orbit.accent.toArgb())
        // Android throws when the WebView is missing or being updated.
        try {
            VisualPage(context, visual, colors) { report ->
                when (report) {
                    null -> onStopped(R.string.visual_stopped)
                    VisualReport.Ready -> ready = true
                    // A page as high as its view plus a margin would grow for ever.
                    is VisualReport.Height -> if (sizes++ < 30) height = report.dp
                    is VisualReport.Problem -> problem = report
                    is VisualReport.Ask -> if (!refused && ask == null) ask = report.text
                }
            }
        } catch (_: RuntimeException) { null }
    }
    if (page == null) {
        LaunchedEffect(Unit) { onStopped(R.string.visual_stopped) }
        return
    }
    LaunchedEffect(page) {
        ready = false; problem = null; sizes = 0
        delay(START_LIMIT_MS)
        if (!ready) {
            page.close(stuck = true)
            onStopped(R.string.visual_slow)
        }
    }
    // All pages share one process, so only the time limit above ends it. Another visual may just have started in it.
    DisposableEffect(page) { onDispose { page.close() } }
    androidx.compose.runtime.key(page) { AndroidView({ page.web }, Modifier.fillMaxWidth().height(height.dp)) }
    problem?.let { wrong ->
        val place = if (wrong.line == 0) wrong.message else stringResource(R.string.visual_mistake_line, wrong.line, wrong.message)
        val request = stringResource(R.string.visual_fix_request, visual.title ?: stringResource(R.string.visual_label), place)
        Note(stringResource(R.string.visual_mistake), place, alert = true) {
            if (send != null) OrbitButton(stringResource(R.string.visual_fix), { send(request) }, style = OrbitButtonStyle.Secondary, size = OrbitButtonSize.M)
        }
    }
    if (send != null) ask?.let { text ->
        OrbitDialog(
            visible = true,
            title = stringResource(R.string.visual_ask_title),
            message = text,
            onConfirm = { ask = null; send(text) },
            onDismiss = { ask = null; refused = true },
            confirmLabel = stringResource(R.string.visual_ask_add),
            dismissLabel = stringResource(R.string.visual_ask_no)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Note(text: String, detail: String? = null, alert: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val space = OrbitTheme.space
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = space.l, vertical = space.m), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(space.s), itemVerticalAlignment = Alignment.CenterVertically) {
        Column(if (alert) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier, verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(text, style = OrbitTheme.type.bodyMedium)
            if (detail != null) Text(detail, style = OrbitTheme.type.bodySmall, color = OrbitTheme.colors.muted)
        }
        action?.invoke()
    }
}
