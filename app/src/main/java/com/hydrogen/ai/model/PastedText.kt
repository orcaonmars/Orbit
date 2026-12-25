package com.hydrogen.ai.model

/**
 * Long pasted text shown as a small card, so it doesn't push your own words out of the message box. The draft always
 * holds the whole message, exactly as it will be sent. [pastes] only says which part of its end to show folded.
 */
object PastedText {
    const val MAX_KEPT = 8
    private const val LONG_CHARS = 1_000
    private const val LONG_LINES = 20
    private const val GAP = "\n\n"

    class Folded(val typed: String, val pastes: List<String>)

    fun isLong(text: String): Boolean = text.length > LONG_CHARS || lines(text) > LONG_LINES

    fun lines(text: String): Int = text.trim().let { body -> if (body.isEmpty()) 0 else body.count { it == '\n' } + 1 }

    /** Known pastes at the end of [draft], and what stands before them. Any other draft is all typed. */
    fun fold(draft: String, pastes: List<String>): Folded {
        var typed = draft
        val folded = ArrayDeque<String>()
        while (typed.isNotEmpty()) {
            val left = typed
            val paste = pastes.filter { it.isNotEmpty() && (left == it || left.endsWith(GAP + it)) }.maxByOrNull { it.length } ?: break
            folded.addFirst(paste)
            typed = if (left.length == paste.length) "" else left.dropLast(GAP.length + paste.length)
        }
        return Folded(typed, folded)
    }

    fun join(typed: String, pastes: List<String>): String =
        (listOf(typed).filter { it.isNotEmpty() } + pastes).joinToString(GAP)

    class Paste(val typed: String, val text: String)

    /** What one change to the message box put in, when that is long enough to fold. Null for typing and short pastes. */
    fun pasted(before: String, after: String): Paste? {
        if (after.length - before.length < LONG_LINES) return null
        val start = before.commonPrefixWith(after).length
        val end = before.substring(start).commonSuffixWith(after.substring(start)).length
        val text = after.substring(start, after.length - end)
        if (!isLong(text)) return null
        return Paste(after.substring(0, start) + after.substring(after.length - end), text.trim('\n'))
    }
}
