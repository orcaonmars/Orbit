package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.ui.components.OrbitDialog
import com.hydrogen.ai.ui.components.OrbitDialogAction
import com.hydrogen.ai.ui.components.OrbitSheet
import com.hydrogen.ai.ui.theme.OrbitIcons
import com.hydrogen.ai.ui.theme.OrbitTheme

/** One thing to do with a message. [copy] answers in its own row with a check; every other choice closes the sheet first. */
internal class MessageChoice(
    val label: Int, val icon: ImageVector, val enabled: Boolean = true, val negative: Boolean = false,
    val copy: (() -> Boolean)? = null, val onPick: () -> Unit = {}
)

/** [plain] is [text] without its Markdown signs. Where the two differ, each has its own row. */
internal fun copyChoices(text: String, plain: String, copy: (String) -> Boolean): List<MessageChoice> {
    if (text.isBlank()) return emptyList()
    if (plain.isEmpty() || plain == text.trim()) return listOf(MessageChoice(R.string.reply_code_copy, OrbitIcons.Copy, copy = { copy(text) }))
    return listOf(
        MessageChoice(R.string.message_copy_text, OrbitIcons.Copy, copy = { copy(plain) }),
        MessageChoice(R.string.message_copy_markdown, OrbitIcons.Copy, copy = { copy(text) })
    )
}

/** The same choices for TalkBack, without opening the sheet. Asked for only when something reads the screen. */
@Composable
internal fun Modifier.messageActions(choices: () -> List<MessageChoice>): Modifier {
    val resources = LocalResources.current
    return semantics {
        customActions = choices().filter { it.enabled }.map { choice ->
            CustomAccessibilityAction(resources.getString(choice.label)) {
                val copy = choice.copy
                if (copy != null) copy() else { choice.onPick(); true }
            }
        }
    }
}

/** What a long press on a message opens: its first lines, then one row for each choice, with Delete last. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageSheet(preview: String, choices: List<MessageChoice>, onClose: () -> Unit) {
    val space = OrbitTheme.space
    val colors = OrbitTheme.colors
    val copied = rememberCopyMark()
    var copiedRow by remember { mutableStateOf<Int?>(null) }
    CloseAfterCopy(copied.on, onClose)
    OrbitSheet(onDismiss = onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = space.s).padding(bottom = space.l)) {
            // TalkBack has just read the message.
            Text(preview, Modifier.fillMaxWidth().padding(horizontal = space.m).padding(bottom = space.m).semantics { hideFromAccessibility() },
                style = OrbitTheme.type.bodyMedium, color = colors.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            for (choice in choices) {
                if (choice.negative) HorizontalDivider(Modifier.padding(horizontal = space.m, vertical = space.xs), 1.dp, colors.line)
                val done = copied.on && copiedRow == choice.label
                val color = if (choice.negative) colors.negative else if (choice.enabled) colors.text else colors.faint
                Surface(
                    onClick = {
                        val copy = choice.copy
                        if (copy != null) { copiedRow = choice.label; copied.after(copy()) } else { onClose(); choice.onPick() }
                    },
                    enabled = choice.enabled,
                    modifier = Modifier.fillMaxWidth().semantics {
                        role = Role.Button
                        if (done) liveRegion = LiveRegionMode.Polite
                    },
                    shape = OrbitTheme.shapes.m, color = colors.raised, contentColor = color
                ) {
                    Row(Modifier.heightIn(min = space.touch).padding(horizontal = space.m, vertical = space.s),
                        Arrangement.spacedBy(space.m), Alignment.CenterVertically) {
                        Icon(if (done) OrbitIcons.Check else choice.icon, contentDescription = null, Modifier.size(OrbitTheme.icon.m),
                            tint = if (choice.negative || !choice.enabled) color else colors.muted)
                        Text(stringResource(if (done) R.string.reply_code_copied else choice.label), style = OrbitTheme.type.bodyMedium)
                    }
                }
            }
        }
    }
}

/** Says what goes before anything does. [removed] starts with the message itself. */
@Composable
internal fun DeleteMessageDialog(removed: List<ChatMessage>, onDelete: () -> Unit, onDismiss: () -> Unit) {
    // A reply that finished or started meanwhile can make this impossible.
    if (removed.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    val replies = removed.size - 1
    val reply = removed.first().role != MessageRole.USER
    val versions = removed.any { MessageVersions.count(it) > 1 }
    OrbitDialog(
        title = stringResource(if (reply) R.string.message_delete_reply_title else R.string.message_delete_title),
        onDismiss = onDismiss,
        confirm = OrbitDialogAction(stringResource(R.string.saved_prompts_delete), destructive = true) { onDismiss(); onDelete() },
        dismiss = OrbitDialogAction(stringResource(R.string.saved_prompts_cancel), onClick = onDismiss)
    ) {
        Text(when {
            reply -> stringResource(R.string.message_delete_reply_text)
            replies > 0 -> pluralStringResource(R.plurals.message_delete_with_replies, replies, replies)
            else -> stringResource(R.string.message_delete_text)
        }, style = OrbitTheme.type.bodyMedium)
        if (versions) Text(stringResource(R.string.message_delete_versions), style = OrbitTheme.type.bodyMedium)
    }
}
