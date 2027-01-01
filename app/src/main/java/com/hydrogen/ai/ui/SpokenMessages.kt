package com.hydrogen.ai.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import kotlinx.coroutines.delay

/** [MessageA11y] in the phone's language. */
internal class SpokenMessageWords(private val resources: Resources) : MessageA11y.Words {
    override fun speaker(role: MessageRole): String = resources.getString(when (role) {
        MessageRole.USER -> R.string.message_spoken_you
        MessageRole.ASSISTANT -> R.string.message_spoken_orbit
        MessageRole.SYSTEM -> R.string.message_spoken_instructions
    })
    override val error: String get() = resources.getString(R.string.message_spoken_error)
    override val justNow: String get() = resources.getString(R.string.message_spoken_just_now)
    override val yesterday: String get() = resources.getString(R.string.message_spoken_yesterday)
    override fun ago(span: MessageA11y.Span, count: Int): String = resources.getQuantityString(when (span) {
        MessageA11y.Span.MINUTES -> R.plurals.message_spoken_minutes_ago
        MessageA11y.Span.HOURS -> R.plurals.message_spoken_hours_ago
        MessageA11y.Span.DAYS -> R.plurals.message_spoken_days_ago
    }, count, count)
    override fun parts(part: MessageA11y.Part, count: Int): String = resources.getQuantityString(when (part) {
        MessageA11y.Part.CODE_BLOCK -> R.plurals.message_spoken_code_blocks
        MessageA11y.Part.TABLE -> R.plurals.message_spoken_tables
        MessageA11y.Part.ATTACHMENT -> R.plurals.message_spoken_attachments
    }, count, count)
    override val codeMark: String get() = resources.getString(R.string.message_spoken_code)
    override val emptyBody: String get() = resources.getString(R.string.message_spoken_empty)
    override val separator: String get() = resources.getString(R.string.message_spoken_separator)
    override fun withBody(header: String, body: String): String = resources.getString(R.string.message_spoken_body, header, body)
}

/**
 * Tells a screen reader once that a reply is being written, and once how it ended. Words are never announced as they
 * arrive, and a reply that had already ended when the chat was opened says nothing. The line is invisible and goes
 * away by itself, so it is not a lasting stop.
 */
@Composable
internal fun ReplyAnnouncer(chatId: String?, newest: ChatMessage, modifier: Modifier = Modifier, errorCopy: (String) -> String) {
    val resources = LocalResources.current
    var writing by remember(chatId) { mutableStateOf<String?>(null) }
    var spoken by remember(chatId) { mutableStateOf<String?>(null) }
    LaunchedEffect(chatId, newest.id, newest.status) {
        if (newest.role != MessageRole.ASSISTANT) return@LaunchedEffect
        when (newest.status) {
            MessageStatus.DISPATCHED, MessageStatus.STREAMING -> {
                // The first words arriving is the same reply going on, not news.
                if (writing != newest.id) {
                    writing = newest.id
                    spoken = resources.getString(R.string.reply_spoken_started)
                }
                delay(SPOKEN_MS)
                spoken = null
            }
            else -> if (writing == newest.id) {
                writing = null
                // A saved partial reply also has COMPLETED status. Say why it stopped.
                val meta = newest.turnMetadata
                spoken = when (newest.status) {
                    MessageStatus.CANCELLED -> resources.getString(R.string.reply_spoken_stopped)
                    MessageStatus.FAILED -> resources.getString(R.string.reply_spoken_failed,
                        newest.error?.userMessage?.takeIf { it.isNotBlank() }?.let(errorCopy).orEmpty()).trim()
                    else -> resources.getString(when {
                        meta?.isTruncated != true -> R.string.reply_spoken_ready
                        meta.finishReason == "stream_interrupted" -> R.string.locale_connection_ended_early
                        meta.finishReason == "tool_call_incomplete" -> R.string.locale_an_incomplete_tool_request_was_discarded
                        else -> R.string.locale_reply_reached_its_output_limit
                    })
                }
                delay(SPOKEN_MS)
                spoken = null
            }
        }
    }
    Spacer(modifier.size(1.dp).semantics {
        liveRegion = LiveRegionMode.Polite
        spoken?.let { contentDescription = it }
    })
}

private const val SPOKEN_MS = 4_000L
