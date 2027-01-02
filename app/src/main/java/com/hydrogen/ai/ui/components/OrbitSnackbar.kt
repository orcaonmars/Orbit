package com.hydrogen.ai.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A verb for the one thing a notice offers, such as Undo. */
class OrbitNoticeAction(val label: String, val onClick: () -> Unit)

internal class OrbitNotice(val text: String?, @StringRes val textId: Int, val action: OrbitNoticeAction?) {
    /** The host that showed it first. */
    var shownBy by mutableStateOf<Any?>(null)
    fun saysTheSameAs(other: OrbitNotice) = text == other.text && textId == other.textId && action == null && other.action == null
}

/**
 * Short messages that need no answer, one at a time. Any thread may add one. They wait while Pagoda is in the
 * background, so a save that ends there is still reported on the way back.
 */
object OrbitNotices {
    private val queue = MutableStateFlow<List<OrbitNotice>>(emptyList())
    internal val waiting: StateFlow<List<OrbitNotice>> = queue.asStateFlow()

    /** A sheet is a window over the chat, so the host that opened last is the one people can see. */
    internal val hosts = mutableStateListOf<Any>()

    /** A notice stays where it began, so it never lands on the buttons of a sheet that opens after it. */
    internal fun hostFor(notice: OrbitNotice) = notice.shownBy?.takeIf { it in hosts } ?: hosts.lastOrNull()

    fun show(text: String, action: OrbitNoticeAction? = null) = add(OrbitNotice(text, 0, action))
    fun show(@StringRes text: Int) = add(OrbitNotice(null, text, null))

    private fun add(notice: OrbitNotice) = queue.update { now ->
        if (now.lastOrNull()?.saysTheSameAs(notice) == true) now else now + notice
    }

    internal fun done(notice: OrbitNotice) = queue.update { now -> now.filter { it !== notice } }
    internal fun clear() = queue.update { emptyList() }
}

/** Draws [OrbitNotices] at the bottom of a screen or sheet. */
@Composable
fun OrbitSnackbarHost(modifier: Modifier = Modifier) {
    val me = remember { Any() }
    DisposableEffect(me) {
        OrbitNotices.hosts += me
        onDispose { OrbitNotices.hosts -= me }
    }
    val waiting by OrbitNotices.waiting.collectAsStateWithLifecycle()
    val next = waiting.firstOrNull()?.takeIf { OrbitNotices.hostFor(it) === me }
    val motion = OrbitTheme.motion
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val timing = LocalAccessibilityManager.current
    var drawn by remember { mutableStateOf<OrbitNotice?>(null) }
    val seen = remember { Animatable(0f) }
    val drop = remember { Animatable(0f) }
    LaunchedEffect(next) {
        if (drawn != null && drawn !== next) seen.animateTo(0f, motion.tap())
        drawn = next
        if (next == null) return@LaunchedEffect
        next.shownBy = me
        drop.snapTo(1f)
        launch { drop.animateTo(0f, if (motion.reduced) snap() else spring(dampingRatio = 0.9f, stiffness = 1_400f)) }
        launch { seen.animateTo(1f, motion.enter()) }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // People who need longer can ask the phone for it.
            delay(timing?.calculateRecommendedTimeoutMillis(NOTICE_MS, containsIcons = false, containsText = true,
                containsControls = next.action != null) ?: NOTICE_MS)
            OrbitNotices.done(next)
        }
    }
    val notice = drawn ?: return
    val colors = OrbitTheme.colors
    val space = OrbitTheme.space
    Box(modifier.fillMaxWidth().padding(horizontal = space.l, vertical = space.s), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = OrbitTheme.width.sheet).fillMaxWidth()
                .graphicsLayer { alpha = seen.value; translationY = drop.value * 8.dp.toPx() }
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.surface2, contentColor = colors.text, shape = OrbitTheme.shapes.m,
            border = BorderStroke(1.dp, colors.line)
        ) {
            Row(
                Modifier.heightIn(min = space.touch).padding(start = space.l, end = if (notice.action == null) space.l else space.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(notice.text ?: stringResource(notice.textId), Modifier.weight(1f).padding(vertical = space.m),
                    style = OrbitTheme.type.bodyMedium)
                notice.action?.let { action ->
                    TextButton(
                        onClick = { OrbitNotices.done(notice); action.onClick() },
                        modifier = Modifier.heightIn(min = space.touch),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.accent)
                    ) { Text(action.label) }
                }
            }
        }
    }
}

private const val NOTICE_MS = 4_000L

/** [content] with room for notices at its bottom edge. For sheets and pages that cover the chat's own host, while [shown]. */
@Composable
fun OrbitNoticesOver(modifier: Modifier = Modifier, shown: Boolean = true, content: @Composable () -> Unit) {
    Box(modifier) {
        content()
        if (shown) Box(Modifier.matchParentSize().windowInsetsPadding(WindowInsets.navigationBars), contentAlignment = Alignment.BottomCenter) {
            OrbitSnackbarHost()
        }
    }
}
