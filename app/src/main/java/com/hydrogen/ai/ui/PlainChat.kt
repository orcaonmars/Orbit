package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hydrogen.ai.R
import com.hydrogen.ai.data.ChatCrashGuard
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.ui.theme.OrbitTheme

/** Null in previews and tests: every chat is drawn normally. */
internal val LocalChatCrashGuard = staticCompositionLocalOf<ChatCrashGuard?> { null }

/** One piece of a message. Long messages are split, because one very tall text can itself fail to draw. */
internal data class PlainRow(
    val messageIndex: Int, val part: Int, val role: MessageRole, val files: List<String>, val text: String, val lastPart: Boolean
)

internal fun plainRows(messages: List<ChatMessage>): List<PlainRow> = messages.flatMapIndexed { index, message ->
    val parts = plainParts(message.content)
    parts.mapIndexed { part, text ->
        PlainRow(index, part, message.role, if (part == 0) (message.attachments + message.missingFiles).map { it.displayName } else emptyList(),
            text, lastPart = part == parts.lastIndex)
    }
}

/** Splits at a line end where there is one, and never inside an emoji. Joining the parts gives [text] back. */
internal fun plainParts(text: String, limit: Int = 4_000): List<String> {
    if (text.length <= limit) return listOf(text)
    val parts = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = minOf(start + limit, text.length)
        if (end < text.length) {
            val line = text.lastIndexOf('\n', end - 1)
            if (line > start + limit / 2) end = line + 1
            else if (text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        }
        parts += text.substring(start, end)
        start = end
    }
    return parts
}

/** What happened to a reply that isn't finished, so a message sent from the plain view never seems to vanish. */
private fun plainStatus(message: ChatMessage, resources: Resources, copy: ProviderCopy): String? = when (message.status) {
    MessageStatus.DISPATCHED, MessageStatus.STREAMING ->
        if (message.content.isBlank()) resources.getString(R.string.ui_thinking) else null
    MessageStatus.CANCELLED -> resources.getString(R.string.reply_stopped_early)
    MessageStatus.FAILED -> message.error?.userMessage?.takeIf { it.isNotBlank() }?.let { copy.message(it) }
        ?: resources.getString(R.string.share_failed)
    else -> null
}

/** The chat as saved: no Markdown, pictures or cards, only text that can be selected and copied. */
@Composable
internal fun PlainChat(messages: List<ChatMessage>, selectedMessage: Int?, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val copy = remember(context, resources.configuration) { ProviderCopy(context, resources) }
    val rows = remember(messages) { plainRows(messages) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (rows.size - 1).coerceAtLeast(0))
    LaunchedEffect(selectedMessage) {
        val row = rows.indexOfFirst { it.messageIndex == selectedMessage }
        if (row >= 0) list.scrollToItem(row)
    }
    // A message sent from here comes into view. Opening the chat or its reply arriving moves nothing.
    val newestQuestion = messages.lastOrNull { it.role == MessageRole.USER }?.id
    var seenQuestion by remember { mutableStateOf(newestQuestion) }
    LaunchedEffect(newestQuestion) {
        if (newestQuestion == seenQuestion) return@LaunchedEffect
        seenQuestion = newestQuestion
        val row = rows.indexOfFirst { messages[it.messageIndex].id == newestQuestion }
        if (row >= 0) list.scrollToItem(row)
    }
    LazyColumn(
        state = list, modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = OrbitTheme.space.l, vertical = OrbitTheme.space.m),
        verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.m)
    ) {
        items(rows, key = { "${it.messageIndex}:${it.part}" }) { row ->
            Column(verticalArrangement = Arrangement.spacedBy(OrbitTheme.space.xs)) {
                if (row.part == 0) {
                    Text(
                        text = resources.getString(when (row.role) {
                            MessageRole.USER -> R.string.ui_you
                            MessageRole.ASSISTANT -> R.string.app_name
                            MessageRole.SYSTEM -> R.string.ui_chat_instructions
                        }),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                if (row.files.isNotEmpty()) {
                    Text(
                        text = row.files.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (row.text.isNotBlank()) {
                    SelectionContainer { Text(row.text.trimEnd('\n'), style = MaterialTheme.typography.bodyLarge) }
                }
                val message = messages[row.messageIndex]
                val status = if (row.lastPart) plainStatus(message, resources, copy) else null
                if (status != null) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (message.status == MessageStatus.FAILED) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
