package com.hydrogen.ai.model

import com.hydrogen.ai.companion.AskPcProposals

/**
 * Pure, Android-free conversion of a conversation into shareable Markdown.
 *
 * Privacy: only titles, message text, source links, model ids and attachment display names are exported.
 * Local URIs, technical error details, tool metadata and thought summaries are never included.
 */
object ConversationMarkdownExporter {

    fun export(conversation: Conversation): String = buildString {
        val title = headingSafe(conversation.title).ifBlank { "Orbit chat" }
        append("# ").append(title).append('\n')
        append('\n').append("_Exported from Orbit, model: ")
            .append(headingSafe(conversation.modelId)).append("_\n")

        conversation.messages.forEach { message ->
            if (!isVisible(message)) return@forEach
            val body = messageText(message)
            val names = message.attachments.orEmpty()
                .map { escapeInline(singleLine(it.displayName)).ifBlank { "attachment" } }
            if (body.isEmpty() && names.isEmpty()) return@forEach

            append('\n').append("## ").append(heading(message)).append("\n\n")
            if (names.isNotEmpty()) {
                append("Attachments: ").append(names.joinToString(", ")).append("\n\n")
            }
            if (body.isNotEmpty()) append(closeOpenCodeFence(normalizeLineEndings(body))).append('\n')
            when (message.status) {
                MessageStatus.FAILED -> append("\n_(request failed)_\n")
                MessageStatus.CANCELLED -> append("\n_(cancelled; partial output)_\n")
                MessageStatus.DISPATCHED, MessageStatus.STREAMING -> append("\n_(response still in progress)_\n")
                else -> Unit
            }
        }
    }

    /**
     * Every chat in one readable Markdown file, newest first, separated by horizontal rules.
     * Chats with nothing exportable (new, empty chats) are left out. Same privacy rules as [export].
     */
    fun exportAll(conversations: List<Conversation>): String {
        val parts = conversations
            .filter { conversation ->
                !conversation.temporary && conversation.messages.any {
                    isVisible(it) && (messageText(it).isNotBlank() || it.attachments.orEmpty().isNotEmpty())
                }
            }
            .sortedByDescending { it.updatedAtEpochMs }
            .map { export(it).trimEnd() }
        return if (parts.isEmpty()) "" else parts.joinToString("\n\n---\n\n") + "\n"
    }

    /** Text placed on the clipboard when a single message is copied (document tags left out). */
    fun messageText(message: ChatMessage): String = when (message.role) {
        MessageRole.SYSTEM -> ""
        MessageRole.USER -> message.content.trim()
        MessageRole.ASSISTANT -> {
            val text = PdfMarkdown.plainText(AskPcProposals.displayText(message.content).trim()).trim()
            val sources = message.turnMetadata?.webSearch?.safeSources().orEmpty()
            // Use the validated host as the Markdown label. Source titles can contain arbitrary markup.
            text + GroundingSources.toMarkdownFooter(sources.map { it.copy(title = it.domain) })
        }
    }

    private fun isVisible(message: ChatMessage): Boolean =
        message.role != MessageRole.SYSTEM && message.status != MessageStatus.STAGED

    private fun heading(message: ChatMessage): String = when (message.role) {
        MessageRole.USER -> "You"
        MessageRole.ASSISTANT -> "Assistant (${headingSafe(message.modelId)})"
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
