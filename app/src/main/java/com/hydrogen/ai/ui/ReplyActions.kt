package com.hydrogen.ai.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** What can be done with one reply, shared by the row under the newest reply and the long-press menu of the others. */
internal class ReplyActions(
    val available: List<ReplyAction>,
    val speaking: Boolean,
    /** True for a moment after a copy, while the row shows a check instead of a toast. */
    val justCopied: Boolean,
    private val sending: Boolean,
    private val onPerform: (ReplyAction, fromMenu: Boolean) -> Unit
) {
    fun enabled(action: ReplyAction): Boolean =
        !sending || action !in setOf(ReplyAction.RETRY, ReplyAction.COMPARE, ReplyAction.BRANCH)

    fun perform(action: ReplyAction, fromMenu: Boolean) = onPerform(action, fromMenu)

    fun label(action: ReplyAction): Int = when (action) {
        ReplyAction.COPY -> R.string.markdown_copy
        ReplyAction.READ -> if (speaking) R.string.reply_stop_reading else R.string.reply_read_aloud
        ReplyAction.RETRY -> R.string.reply_try_again
        ReplyAction.SHARE -> R.string.reply_share
        ReplyAction.PICTURE -> R.string.reply_share_picture
        ReplyAction.COMPARE -> R.string.reply_compare
        ReplyAction.BRANCH -> R.string.reply_branch
    }

    fun icon(action: ReplyAction): ImageVector = when (action) {
        ReplyAction.COPY -> OrbitIcons.Copy
        ReplyAction.READ -> if (speaking) OrbitIcons.Stop else OrbitIcons.Speaker
        ReplyAction.RETRY -> OrbitIcons.Refresh
        ReplyAction.SHARE -> OrbitIcons.Share
        ReplyAction.PICTURE -> OrbitIcons.Image
        ReplyAction.COMPARE -> OrbitIcons.Compare
        ReplyAction.BRANCH -> OrbitIcons.Branch
    }
}

/** The actions of [message]. Empty while the reply is on its way. */
@Composable
internal fun rememberReplyActions(
    message: ChatMessage,
    isSending: Boolean,
    onRetry: () -> Unit,
    canRegenerate: Boolean,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onCompare: (() -> Unit)? = null,
    onBranch: (() -> Unit)? = null,
    shareText: String? = null,
    /** The answer as a picture card, when it can be one. */
    pictureText: String? = null
): ReplyActions {
    val resources = LocalResources.current
    val copyWords = remember(resources, resources.configuration) { shareWords(resources) }
    val context = LocalContext.current
    // Resolved here, while composing, so the click handler below does not read resources from the context.
    val shareTitle = stringResource(R.string.reply_share_title)
    val shareFailed = stringResource(R.string.reply_share_failed)
    val haptics = LocalHapticFeedback.current
    var justCopied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(justCopied) {
        if (justCopied) {
            kotlinx.coroutines.delay(1500)
            justCopied = false
        }
    }
    val working = message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING
    val copyText = if (working) "" else ConversationMarkdownExporter.messageText(message, copyWords)
    val available = if (working) emptyList() else buildList {
        if (copyText.isNotEmpty()) add(ReplyAction.COPY)
        if (canRegenerate) add(ReplyAction.RETRY)
        if (message.role == MessageRole.ASSISTANT && message.content.isNotBlank()) add(ReplyAction.READ)
        if (shareText != null) add(ReplyAction.SHARE)
        if (pictureText != null) add(ReplyAction.PICTURE)
        if (onCompare != null) add(ReplyAction.COMPARE)
        if (onBranch != null) add(ReplyAction.BRANCH)
    }
    var picturing by rememberSaveable(message.id) { mutableStateOf(false) }
    if (picturing && pictureText != null) AnswerPictureDialog(pictureText, message.modelId) { picturing = false }

    return ReplyActions(available, isSpeaking, justCopied, isSending) { action, fromMenu ->
        when (action) {
            ReplyAction.COPY -> {
                val copied = copyOrbitText(context, "Orbit message", copyText, haptics)
                when {
                    !copied -> Toast.makeText(context, R.string.markdown_copy_failed, Toast.LENGTH_SHORT).show()
                    !fromMenu -> justCopied = true
                    // A closed menu has no icon left to swap. Android 13 and newer say it themselves.
                    android.os.Build.VERSION.SDK_INT < 33 ->
                        Toast.makeText(context, R.string.markdown_copied, Toast.LENGTH_SHORT).show()
                }
            }
            ReplyAction.READ -> onToggleSpeak()
            ReplyAction.RETRY -> onRetry()
            ReplyAction.SHARE -> {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, shareText.orEmpty())
                runCatching { context.startActivity(Intent.createChooser(send, shareTitle)) }
                    .onFailure { Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show() }
            }
            ReplyAction.PICTURE -> picturing = true
            ReplyAction.COMPARE -> onCompare?.invoke()
            ReplyAction.BRANCH -> {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onBranch?.invoke()
            }
        }
    }
}

/** The row under a reply: the few common actions, with the rest behind More. */
@Composable
internal fun ReplyActionRow(message: ChatMessage, actions: ReplyActions) {
    // A reply that finishes on screen fades its row in; one that was already done shows it at once.
    val finishedHere = remember(message.id) { booleanArrayOf(false) }
    if (message.status == MessageStatus.DISPATCHED || message.status == MessageStatus.STREAMING) {
        // Hold the row's height while the reply streams, so the list does not jump up when it finishes.
        if (message.role == MessageRole.ASSISTANT) Spacer(Modifier.height(OrbitTheme.space.huge))
        finishedHere[0] = true
        return
    }
    val motion = OrbitTheme.motion
    val reveal = remember(message.id) { Animatable(if (finishedHere[0] && !motion.reduced) 0f else 1f) }
    if (finishedHere[0]) LaunchedEffect(message.id, motion) { reveal.animateTo(1f, motion.enter()) }
    if (actions.available.isEmpty()) return
    val tint = OrbitTheme.colors.faint
    var menuOpen by remember(message.id) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val plan = ReplyActionLayout.plan(actions.available, maxWidth.value, actions.speaking)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (finishedHere[0]) Modifier.graphicsLayer { alpha = reveal.value } else Modifier
        ) {
            for (action in plan.inline) {
                val speaking = action == ReplyAction.READ && actions.speaking
                val showCheck = action == ReplyAction.COPY && actions.justCopied
                IconButton(
                    onClick = { actions.perform(action, fromMenu = false) },
                    enabled = actions.enabled(action),
                    modifier = Modifier.size(OrbitTheme.space.touch)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(40.dp).clip(CircleShape)
                            .background(if (speaking) OrbitTheme.colors.accentSoft else Color.Transparent)
                    ) {
                        Icon(
                            if (showCheck) OrbitIcons.Check else actions.icon(action),
                            contentDescription = stringResource(if (showCheck) R.string.markdown_copied else actions.label(action)),
                            tint = if (speaking || showCheck) OrbitTheme.colors.accent else tint,
                            // Live only while it says "Copied", so going back to "Copy" is not read out.
                            modifier = Modifier.size(20.dp)
                                .then(if (showCheck) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
                        )
                    }
                }
            }
            if (plan.overflow.isNotEmpty()) {
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(OrbitTheme.space.touch)) {
                        Icon(
                            OrbitIcons.MoreHorizontal,
                            contentDescription = stringResource(R.string.reply_more_actions),
                            tint = tint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    OrbitMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        ReplyMenuItems(actions, plan.overflow) { menuOpen = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyMenuItems(actions: ReplyActions, shown: List<ReplyAction>, onClose: () -> Unit) {
    for (action in shown) {
        OrbitMenuItem(
            text = { Text(stringResource(actions.label(action))) },
            leadingIcon = { Icon(actions.icon(action), contentDescription = null) },
            enabled = actions.enabled(action),
            onClick = { onClose(); actions.perform(action, fromMenu = true) }
        )
    }
}

/** Everything an older reply can do, opened by a long press on it. */
@Composable
internal fun ReplyMenu(actions: ReplyActions, expanded: Boolean, onSelectText: (() -> Unit)?, onClose: () -> Unit) {
    OrbitMenu(expanded = expanded, onDismissRequest = onClose) {
        ReplyMenuItems(actions, actions.available, onClose)
        // The long press opens this menu, so picking out a few words is asked for here.
        if (onSelectText != null) OrbitMenuItem(
            text = { Text(stringResource(R.string.reply_select_text)) },
            leadingIcon = { Icon(OrbitIcons.SelectText, contentDescription = null) },
            onClick = { onClose(); onSelectText() }
        )
    }
}
