package com.hydrogen.ai.model

import com.hydrogen.ai.companion.AskPcProposals

/**
 * Pure, Android-free conversion of a conversation into shareable Markdown.
 *
 * Privacy: only titles, message text, source links, model ids and attachment display names are exported.
 * Local URIs, technical error details, tool metadata and thought summaries are never included.
 */
object ConversationMarkdownExporter {

    private val english = ShareWords()

    fun export(conversation: Conversation, words: ShareWords = english): String = buildString {
        val title = headingSafe(conversation.title).ifBlank { words.untitled }
        append("# ").append(title).append('\n')
        append('\n').append("_").append(words.exported)
            .append(headingSafe(conversation.modelId)).append("_\n")

        conversation.messages.forEach { message ->
            if (!isVisible(message)) return@forEach
            val body = messageText(message, words)
            val names = (message.attachments.orEmpty() + message.missingFiles)
                .map { escapeInline(singleLine(it.displayName)).ifBlank { words.attachment } }
            if (body.isEmpty() && names.isEmpty()) return@forEach

            append('\n').append("## ").append(heading(message, words)).append("\n\n")
            if (names.isNotEmpty()) {
                append(words.attachments).append(names.joinToString(words.separator)).append("\n\n")
            }
            if (body.isNotEmpty()) append(closeOpenCodeFence(normalizeLineEndings(body))).append('\n')
            when (message.status) {
                MessageStatus.FAILED -> append("\n_${words.failed}_\n")
                MessageStatus.CANCELLED -> append("\n_${words.cancelled}_\n")
                MessageStatus.DISPATCHED, MessageStatus.STREAMING -> append("\n_${words.inProgress}_\n")
                else -> Unit
            }
        }
    }

    /**
     * Every chat in one readable Markdown file, newest first, separated by horizontal rules.
     * Chats with nothing exportable (new, empty chats) are left out. Same privacy rules as [export].
     */
    fun exportAll(conversations: List<Conversation>, words: ShareWords = english): String =
        buildString { writeAll(conversations, this, words) }

    /** Keep at most one formatted chat in memory when saving a large library to a document provider. */
    internal fun writeAll(conversations: List<Conversation>, destination: Appendable, words: ShareWords = english) {
        var first = true
        for (chat in conversations.filterNot { it.temporary }.sortedByDescending { it.updatedAtEpochMs }) {
            if (!hasContent(chat)) continue
            if (!first) destination.append("\n---\n\n")
            destination.append(export(chat, words).trimEnd()).append('\n')
            first = false
        }
    }

    internal fun hasContent(chat: Conversation): Boolean = chat.messages.any {
        isVisible(it) && (it.attachments.orEmpty().isNotEmpty() || it.missingFiles.isNotEmpty() || messageText(it).isNotBlank())
    }

    /** Text placed on the clipboard when a single message is copied (document tags left out). */
    fun messageText(message: ChatMessage, words: ShareWords = english): String = when (message.role) {
        MessageRole.SYSTEM -> ""
        MessageRole.USER -> message.content.trim()
        MessageRole.ASSISTANT -> {
            val text = PdfMarkdown.plainText(AskPcProposals.displayText(message.content).trim()) { title, json -> "$title\n\n```json\n$json\n```" }.trim()
            val sources = message.turnMetadata?.webSearch?.safeSources().orEmpty()
            // Use the validated host as the Markdown label. Source titles can contain arbitrary markup.
            text + GroundingSources.toMarkdownFooter(sources.map { it.copy(title = it.domain) }, words.sources)
        }
    }

    private fun isVisible(message: ChatMessage): Boolean =
        message.role != MessageRole.SYSTEM && message.status != MessageStatus.STAGED

    private fun heading(message: ChatMessage, words: ShareWords): String = when (message.role) {
        MessageRole.USER -> words.you
        MessageRole.ASSISTANT -> "${words.assistant} (${headingSafe(message.modelId)})"
        MessageRole.SYSTEM -> "System"
    }

    /** Collapses newlines and strips leading `#` runs so the value cannot inject a Markdown heading. */
    private fun headingSafe(value: String): String =
        escapeInline(singleLine(value).replace(Regex("^#+\\s*"), ""))

    /** Backslash-escapes Markdown inline punctuation that could break emphasis or link syntax. */
    private fun escapeInline(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace(Regex("[\\\\`*_\\[\\]{}()#+!|~]")) { "\\${it.value}" }

    private fun singleLine(value: String): String =
        value.replace(Regex("[\\r\\n\\u0085\\u2028\\u2029]+"), " ").trim()

    private fun normalizeLineEndings(value: String): String =
        value.replace("\r\n", "\n").replace('\r', '\n')

    /** Closes any unclosed fenced code block in [body] so it cannot swallow following Markdown structure. */
    private fun closeOpenCodeFence(body: String): String {
        var openChar: Char? = null
        var openLen = 0
        for (line in body.lines()) {
            val trimmed = line.trimStart(' ')
            if (line.length - trimmed.length > 3) continue
            if (openChar == null) {
                val first = trimmed.firstOrNull()
                if (first == '`' || first == '~') {
                    val runLen = trimmed.takeWhile { it == first }.length
                    if (runLen >= 3) {
                        val rest = trimmed.substring(runLen)
                        if (first == '~' || !rest.contains('`')) {
                            openChar = first
                            openLen = runLen
                        }
                    }
                }
            } else if (trimmed.startsWith(openChar.toString().repeat(openLen))) {
                val runLen = trimmed.takeWhile { it == openChar }.length
                if (runLen >= openLen && trimmed.substring(runLen).all { it == ' ' || it == '\t' }) {
                    openChar = null
                    openLen = 0
                }
            }
        }
        return if (openChar != null) body + "\n" + openChar.toString().repeat(openLen) else body
    }
}
