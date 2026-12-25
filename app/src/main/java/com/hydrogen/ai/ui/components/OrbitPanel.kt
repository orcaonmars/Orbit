package com.hydrogen.ai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/**
 * A page of its own over the chat: a form, a list or a preview, where [OrbitDialog] is for one question.
 *
 * [strayTaps] is false when a tap beside it would lose words or answer a question. [secure] keeps it out of screenshots.
 */
@Composable
fun OrbitPanel(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    strayTaps: Boolean = true,
    secure: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = OrbitTheme.colors
    Dialog(onDismiss, DialogProperties(dismissOnClickOutside = strayTaps, usePlatformDefaultWidth = false,
        securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit)) {
        Surface(
            Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth().padding(OrbitTheme.space.l).imePadding().then(modifier),
            color = colors.raised, contentColor = colors.text, shape = OrbitTheme.shapes.xl, content = content
        )
    }
}

/** The title of an [OrbitPanel] with its close button. */
@Composable
fun OrbitPanelTitle(text: String, closeLabel: String, onClose: () -> Unit) {
    val space = OrbitTheme.space
    Row(Modifier.fillMaxWidth().padding(start = space.l, end = space.s, top = space.s), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = OrbitTheme.type.titleMedium)
        OrbitIconButton(OrbitIcons.Close, closeLabel, onClose)
    }
}

/**
 * What went wrong, or what to look out for, beside the thing it is about. The mark carries the color and the words
 * stay easy to read, so nobody has to tell red from gray. Screen readers hear it when it appears.
 */
@Composable
fun OrbitProblem(text: String, modifier: Modifier = Modifier, warning: Boolean = false, style: TextStyle = OrbitTheme.type.bodyMedium) {
    val colors = OrbitTheme.colors
    val mark = OrbitTheme.icon.s
    // Beside the first line, whatever the text size.
    val drop = ((with(LocalDensity.current) { style.lineHeight.toDp() } - mark) / 2).coerceAtLeast(0.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitTheme.space.s)) {
        Icon(if (warning) OrbitIcons.Warning else OrbitIcons.Error, null, Modifier.padding(top = drop).size(mark),
            tint = if (warning) colors.warning else colors.negative)
        Text(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = style, color = colors.text)
    }
}
