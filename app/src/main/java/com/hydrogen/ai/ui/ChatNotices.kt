package com.hydrogen.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** What a notice is about. The mark and its color say it, and the text says it in words. */
internal enum class NoticeKind(val icon: ImageVector) {
    INFO(OrbitIcons.Info), WARNING(OrbitIcons.Warning), ERROR(OrbitIcons.Error);

    val color: Color @Composable get() = when (this) {
        INFO -> OrbitTheme.colors.muted
        WARNING -> OrbitTheme.colors.warning
        ERROR -> OrbitTheme.colors.negative
    }
}

internal class ChatNoticeAction(val label: String, val run: () -> Unit)

internal class ChatNotice(val kind: NoticeKind, val text: String, val action: ChatNoticeAction? = null,
    /** A second way to answer, beside [action]. */
    val other: ChatNoticeAction? = null)

/** The height closed notices may use, the text of the notice the reader opened, and whether all notices show. */
internal class NoticeRoom(val height: Dp, opened: MutableState<String?>, all: MutableState<Boolean>) {
    var open by opened
    var all by all
}

/** Leave at least half of the available height to the conversation, even with a keyboard. Opened notices may use it all. */
@Composable
internal fun ChatNotices(content: @Composable (NoticeRoom) -> Unit) {
    val opened = remember { mutableStateOf<String?>(null) }
    val all = remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = maxHeight / 2
        val room = remember(height) { NoticeRoom(height, opened, all) }
        val closed = opened.value == null && !all.value
        Column(Modifier.fillMaxWidth().heightIn(max = if (closed) height else maxHeight).verticalScroll(rememberScrollState())) {
            content(room)
        }
    }
}

/** The first of [notices], and a button that shows the others. */
@Composable
internal fun NoticeStack(notices: List<ChatNotice>, room: NoticeRoom) {
    val more = notices.size - 1
    DisposableEffect(more > 0) { onDispose { room.all = false } }
    if (notices.isEmpty()) return
    val uiResources = LocalResources.current
    val shown = if (room.all) notices else notices.take(1)
    shown.forEach { NoticeCard(it.kind, it.text, it.action, room, other = it.other, below = if (more > 0) OrbitTheme.space.touch else 0.dp) }
    if (more > 0) {
        TextButton(
            onClick = { room.all = !room.all },
            modifier = Modifier.padding(horizontal = OrbitTheme.space.m).heightIn(min = OrbitTheme.space.touch).semantics {
                liveRegion = LiveRegionMode.Polite
                stateDescription = uiResources.getString(if (room.all) R.string.ui_expanded else R.string.ui_collapsed)
            }
        ) {
            Text(if (room.all) uiResources.getString(R.string.notices_fewer) else uiResources.getString(R.string.notices_more, more),
                color = OrbitTheme.colors.muted)
        }
    }
}

/**
 * Small rounded notice used for setup hints and preflight warnings instead of full-width coloured slabs. A text too
 * long for [room], with [below] kept free under it, ends in whole lines and opens on tap. Screen readers always get all
 * of it. A notice with an action is never shortened: the reader must be able to see what they agree to before the button.
 */
@Composable
internal fun NoticeCard(kind: NoticeKind, text: String, action: ChatNoticeAction? = null, room: NoticeRoom? = null, below: Dp = 0.dp,
    other: ChatNoticeAction? = null) {
    val uiResources = LocalResources.current
    val space = OrbitTheme.space
    val style = MaterialTheme.typography.bodySmall
    val fits = room.takeIf { action == null }
    val open = fits != null && fits.open == text
    val lines = if (fits == null || open) Int.MAX_VALUE else with(LocalDensity.current) {
        ((fits.height - below - (space.xs + space.s) * 2) / style.lineHeight.toDp()).toInt().coerceAtLeast(1)
    }
    var cut by remember(text, lines) { mutableStateOf(false) }
    if (fits != null) DisposableEffect(fits, text) { onDispose { if (fits.open == text) fits.open = null } }
    Surface(
        shape = OrbitTheme.shapes.m,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OrbitTheme.space.m, vertical = OrbitTheme.space.xs)
    ) {
        Row(
            Modifier
                .then(
                    if (!cut && !open) Modifier else Modifier
                        .clickable(role = Role.Button) { fits?.open = if (open) null else text }
                        .semantics { stateDescription = uiResources.getString(if (open) R.string.ui_expanded else R.string.ui_collapsed) }
                )
                .padding(horizontal = space.m, vertical = space.s),
            horizontalArrangement = Arrangement.spacedBy(space.s)
        ) {
            // Beside the first line, whatever the text size.
            val mark = OrbitTheme.icon.s
            val drop = ((with(LocalDensity.current) { style.lineHeight.toDp() } - mark) / 2).coerceAtLeast(0.dp)
            Icon(kind.icon, contentDescription = null, tint = kind.color,
                modifier = Modifier.padding(top = drop).size(mark))
            Column(Modifier.weight(1f)) {
                Text(
                    text = text,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { cut = it.hasVisualOverflow },
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                if (action != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(space.s)) {
                        listOfNotNull(action, other).forEach {
                            TextButton(onClick = it.run, contentPadding = PaddingValues(end = space.m)) { Text(it.label) }
                        }
                    }
                }
            }
        }
    }
}
