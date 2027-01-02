package com.hydrogen.ai.model

/**
 * What TalkBack says for one chat message: who said it, when, and what it contains, e.g.
 * "Pagoda, 2 minutes ago, 1 code block: Here is the fix…". Markdown symbols are stripped by
 * [SpeakableText] so nobody hears "asterisk asterisk".
 */
object MessageA11y {
    const val MAX_BODY_CHARS = 400
    const val EMPTY_BODY = "(empty message)"

    /**
     * Marks where a code block sits in the spoken body. The header already says "1 code block", so the
     * longer read-aloud note ([SpeakableText.CODE_BLOCK_NOTE]) would make TalkBack say it twice.
     */
    const val CODE_MARK = "(code)"

    private val CJK_BREAK_PUNCTUATION = charArrayOf('。', '！', '？', '，', '、', '；', '：')

    enum class Span { MINUTES, HOURS, DAYS }
    enum class Part { CODE_BLOCK, TABLE, ATTACHMENT }

    /** The words of a label. The app passes the phone's language; plain English is the default. */
    interface Words {
        fun speaker(role: MessageRole): String
        val error: String
        val justNow: String
        val yesterday: String
        fun ago(span: Span, count: Int): String
        fun parts(part: Part, count: Int): String
        val codeMark: String
        val emptyBody: String
        val separator: String get() = ", "
        fun withBody(header: String, body: String): String = "$header: $body"
    }

    object English : Words {
        override fun speaker(role: MessageRole): String = when (role) {
            MessageRole.USER -> "You"
            MessageRole.ASSISTANT -> "Pagoda"
            MessageRole.SYSTEM -> "Instructions"
        }
        override val error = "error"
        override val justNow = "just now"
        override val yesterday = "yesterday"
        override fun ago(span: Span, count: Int) = plural(count, span.name.lowercase().removeSuffix("s")) + " ago"
        override fun parts(part: Part, count: Int) = plural(count, part.name.lowercase().replace('_', ' '))
        override val codeMark = CODE_MARK
        override val emptyBody = EMPTY_BODY
        private fun plural(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
    }

    fun speaker(role: MessageRole): String = English.speaker(role)

    /**
     * True when a reply holds something to act on, such as a link or a code block's Copy button. TalkBack then stops
     * inside the reply anyway, so the label names the message and leaves its text to those stops.
     */
    fun hasStops(markdown: String): Boolean = MarkdownParser.parse(markdown).any { block ->
        when (block) {
            is MdBlock.CodeBlock, is MdBlock.Table -> true
            is MdBlock.Paragraph -> block.spans.any { it.url != null }
            is MdBlock.Heading -> block.spans.any { it.url != null }
            is MdBlock.ListItem -> block.spans.any { it.url != null }
            is MdBlock.Quote -> block.spans.any { it.url != null }
            is MdBlock.Math, MdBlock.Rule -> false
        }
    }

    /**
     * Code blocks (``` or ~~~; an unclosed fence still counts) and tables, counted from the same
     * [MarkdownParser] blocks the screen draws, so TalkBack names exactly what a sighted user sees:
     * one-column tables count, and a table written inside a code block does not.
     */
    fun blockCounts(markdown: String): Pair<Int, Int> {
        if ('`' !in markdown && '~' !in markdown && '|' !in markdown) return 0 to 0
        var code = 0
        var tables = 0
        for (block in MarkdownParser.parse(markdown)) {
            when (block) {
                is MdBlock.CodeBlock -> code++
                is MdBlock.Table -> tables++
                else -> Unit
            }
        }
        return code to tables
    }

    /** Number of fenced code blocks, as drawn on screen. */
    fun codeBlockCount(markdown: String): Int = blockCounts(markdown).first

    /** Number of Markdown tables, as drawn on screen (including one-column tables). */
    fun tableCount(markdown: String): Int = blockCounts(markdown).second

    fun relativeTime(createdAtMs: Long, nowMs: Long, words: Words = English): String {
        val seconds = (nowMs - createdAtMs) / 1000
        val minutes = seconds / 60
        val hours = minutes / 60
        val days = hours / 24
        return when {
            seconds < 60 -> words.justNow // includes a clock that runs slightly behind
            minutes < 60 -> words.ago(Span.MINUTES, minutes.toInt())
            hours < 24 -> words.ago(Span.HOURS, hours.toInt())
            days < 2 -> words.yesterday
            days < 7 -> words.ago(Span.DAYS, days.toInt())
            // "376 days ago" makes a listener do the arithmetic; past a week, say the date.
            else -> longDate(createdAtMs)
        }
    }

    fun longDate(epochMs: Long): String =
        java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG)
            .withLocale(java.util.Locale.getDefault())
            .format(java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()))

    /** "Pagoda, 2 minutes ago, 1 code block, 2 attachments" — everything except the message text. */
    fun header(
        role: MessageRole,
        content: String,
        createdAtMs: Long,
        nowMs: Long,
        attachmentCount: Int = 0,
        isError: Boolean = false,
        words: Words = English
    ): String {
        val parts = mutableListOf(words.speaker(role))
        if (isError) parts += words.error
        parts += relativeTime(createdAtMs, nowMs, words)
        val (codeBlocks, tables) = blockCounts(content)
        codeBlocks.takeIf { it > 0 }?.let { parts += words.parts(Part.CODE_BLOCK, it) }
        tables.takeIf { it > 0 }?.let { parts += words.parts(Part.TABLE, it) }
        attachmentCount.takeIf { it > 0 }?.let { parts += words.parts(Part.ATTACHMENT, it) }
        return parts.joinToString(words.separator)
    }

    /**
     * Header plus the spoken body. The body is cut at [maxBodyChars] (on a word boundary, with "…")
     * so a long reply doesn't become one endless announcement; pass Int.MAX_VALUE to keep it whole.
     */
    fun label(
        role: MessageRole,
        content: String,
        createdAtMs: Long,
        nowMs: Long,
        attachmentCount: Int = 0,
        isError: Boolean = false,
        maxBodyChars: Int = MAX_BODY_CHARS,
        words: Words = English
    ): String {
        val spoken = SpeakableText.fromMarkdown(content).replace(SpeakableText.CODE_BLOCK_NOTE, words.codeMark)
        val body = when {
            spoken.isBlank() -> words.emptyBody
            else -> truncateBody(spoken, maxBodyChars)
        }
        return words.withBody(header(role, content, createdAtMs, nowMs, attachmentCount, isError, words), body)
    }

    internal fun truncateBody(spoken: String, maxBodyChars: Int): String {
        if (spoken.length <= maxBodyChars) return spoken
        if (maxBodyChars <= 0) return "…"
        val minCut = maxBodyChars / 2
        var cut = -1
        for (i in maxBodyChars downTo minCut + 1) {
            if (spoken[i].isWhitespace() || spoken[i - 1] in CJK_BREAK_PUNCTUATION) {
                cut = i
                break
            }
        }
        if (cut == -1) {
            cut = maxBodyChars
            if (cut > 0 && cut < spoken.length &&
                spoken[cut - 1].isHighSurrogate() && spoken[cut].isLowSurrogate()
            ) {
                cut--
            }
        }
        return spoken.substring(0, cut).trimEnd() + "…"
    }
}
