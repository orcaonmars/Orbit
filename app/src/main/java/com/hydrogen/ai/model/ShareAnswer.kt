package com.hydrogen.ai.model

/** Plain text for the share sheet: the question that was asked, then the finished answer. */
object ShareAnswer {
    const val MAX_QUESTION = 500
    const val MAX_TOTAL = 50_000

    /**
     * Text to share for the assistant message at [index], or null when it is not a finished, non-empty answer.
     * The question is the closest earlier sent user message, if it has text (shortened past [MAX_QUESTION]); the whole text
     * is capped at [MAX_TOTAL] characters so it always fits through the share intent.
     */
    fun text(messages: List<ChatMessage>, index: Int, words: ShareWords = ShareWords()): String? {
        val answer = messages.getOrNull(index) ?: return null
        if (answer.role != MessageRole.ASSISTANT || answer.status != MessageStatus.COMPLETED) return null
        val body = ConversationMarkdownExporter.messageText(answer, words)
        if (body.isEmpty()) return null
        val question = (index - 1 downTo 0).asSequence()
            .map { messages[it] }
            .firstOrNull { it.role == MessageRole.USER && it.status != MessageStatus.STAGED }
            ?.content?.trim()?.takeIf { it.isNotBlank() }
            ?.let(::shortenQuestion)
        val head = if (question == null) "" else "${words.question}$question\n\n${words.answer}"
        val full = head + body
        return if (full.length > MAX_TOTAL) shortened(head, body, "\n\n" + words.shortened) else full
    }

    private const val QUESTION_WORD_WINDOW = 40

    /** At most [MAX_QUESTION] chars, ending at a word boundary when one is within the last few words. */
    private fun shortenQuestion(question: String): String {
        if (question.length <= MAX_QUESTION) return question
        val cut = safePrefix(question, MAX_QUESTION - 1)
        if (!question[cut.length].isWhitespace()) {
            val space = cut.indexOfLast { it.isWhitespace() }
            if (space >= cut.length - QUESTION_WORD_WINDOW && space > 0 && cut.substring(0, space).isNotBlank()) {
                return cut.substring(0, space).trimEnd() + "…"
            }
        }
        return cut.trimEnd() + "…"
    }

    /**
     * [head] plus as much of [body] as fits, cut at a line break (or a space), with any open code fence closed and
     * a visible marker, all within [MAX_TOTAL].
     */
    private fun shortened(head: String, body: String, mark: String): String {
        var budget = (MAX_TOTAL - head.length - mark.length).coerceAtLeast(0)
        while (true) {
            val kept = cutAt(body, budget)
            val fence = openFence(kept)
            val result = head + kept + (if (fence != null) "\n$fence" else "") + mark
            val overflow = result.length - MAX_TOTAL
            if (overflow <= 0 || budget == 0) return result
            // Make room for the closing fence and try again; the budget only ever shrinks, so this ends.
            budget = (minOf(budget, kept.length) - overflow).coerceAtLeast(0)
        }
    }

    /**
     * A prefix of [text] of at most [budget] chars: up to the last line break when that keeps at least half of the
     * budget, otherwise up to the last whitespace (same rule), otherwise a surrogate-safe cut.
     */
    private fun cutAt(text: String, budget: Int): String {
        if (text.length <= budget) return text.trimEnd()
        val safe = safePrefix(text, budget)
        if (safe.isEmpty()) return ""
        // The char right after the cut ends the line or word, so the whole prefix is already a clean cut.
        val next = text[safe.length]
        if (next == '\n') return safe.trimEnd()
        val minimum = safe.length / 2
        val lineBreak = safe.lastIndexOf('\n')
        if (lineBreak >= minimum && lineBreak > 0) return safe.substring(0, lineBreak).trimEnd()
        if (next.isWhitespace()) return safe.trimEnd()
        val space = safe.indexOfLast { it.isWhitespace() }
        if (space >= minimum && space > 0) return safe.substring(0, space).trimEnd()
        return safe
    }

    /**
     * The closing fence for a fenced code block left open at the end of [text], or null. Follows CommonMark: an
     * opening fence is 3+ backticks or tildes indented at most 3 spaces (a backtick fence's info string has no
     * backtick); it closes only on a line of the same char, at least as long, followed by nothing but spaces.
     */
    private fun openFence(text: String): String? {
        var openChar = ' '
        var openLength = 0
        for (line in text.lineSequence()) {
            val content = line.trimStart(' ')
            if (line.length - content.length > 3) continue
            val c = content.firstOrNull() ?: continue
            if (c != '`' && c != '~') continue
            val run = content.takeWhile { it == c }.length
            if (run < 3) continue
            val rest = content.substring(run)
            if (openLength == 0) {
                if (c == '`' && '`' in rest) continue
                openChar = c
                openLength = run
            } else if (c == openChar && run >= openLength && rest.isBlank()) {
                openLength = 0
            }
        }
        return if (openLength == 0) null else openChar.toString().repeat(openLength)
    }

    private fun safePrefix(text: String, limit: Int): String {
        val end = if (limit < text.length && limit > 0 && Character.isHighSurrogate(text[limit - 1])) limit - 1 else limit
        return text.take(end)
    }
}
