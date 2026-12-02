package com.hydrogen.ai.model

/** Up to three one-tap replies under the latest answer: "Yes, please" to an offer, "Explain this code", ... */
object QuickReplies {
    const val MAX = 3
    const val LONG_ANSWER = 600

    const val YES = "Yes, please"
    const val NO = "No, thanks"
    const val EXPLAIN_CODE = "Explain this code"
    const val SHORTER = "Make it shorter"
    const val MORE = "Tell me more"

    private val offerStarts = listOf("would you", "do you want", "shall i", "should i", "want me", "can i", "may i")
    private val leadIn = Regex("^(so,?\\s+|and\\s+)")
    private val sentenceBreak = Regex("(?<=[.!?])\\s+|\\n")
    private val alternativeOr = Regex("\\s+or\\s+(?!(?:not|so)\\b)")
    private val fencedCode = Regex("(?m)^[ \\t]*```")

    fun suggest(answer: String): List<String> {
        if (answer.isBlank()) return emptyList()
        val replies = LinkedHashSet<String>()
        if (endsWithOffer(answer)) {
            replies += YES
            replies += NO
        }
        if (fencedCode.containsMatchIn(answer)) replies += EXPLAIN_CODE
        if (answer.length >= LONG_ANSWER) replies += SHORTER
        if (replies.size < MAX) replies += MORE
        return replies.take(MAX)
    }

    /** True when the last sentence (ignoring a trailing code block) is an offer such as "Shall I continue?". */
    fun endsWithOffer(answer: String): Boolean {
        var text = trimTrailingDecorations(answer, preserveBackticks = true)
        while (text.endsWith("```")) {
            val open = text.lastIndexOf("```", text.length - 4)
            if (open < 0) break
            text = text.substring(0, open).trimEnd()
        }
        text = trimTrailingDecorations(text)
        val last = text.split(sentenceBreak).lastOrNull { it.isNotBlank() } ?: return false
        val sentence = trimTrailingDecorations(last.trim())
        if (!sentence.endsWith("?")) return false
        val start = sentence.trimStart { !it.isLetter() }.lowercase().replace(leadIn, "")
        if (alternativeOr.containsMatchIn(start)) return false
        return offerStarts.any { prefix ->
            start.startsWith(prefix) && (start.length == prefix.length || !start[prefix.length].isLetter())
        }
    }

    private fun trimTrailingDecorations(s: String, preserveBackticks: Boolean = false): String {
        var end = s.length
        while (end > 0) {
            val cp = s.codePointBefore(end)
            if (preserveBackticks && cp == '`'.code) break
            if (!isTrailingDecoration(cp)) break
            end -= Character.charCount(cp)
        }
        return s.substring(0, end)
    }

    private fun isTrailingDecoration(cp: Int): Boolean {
        if (Character.isWhitespace(cp)) return true
        if (cp == '*'.code || cp == '_'.code || cp == '~'.code || cp == '`'.code ||
            cp == '"'.code || cp == '\''.code) return true
        return when (Character.getType(cp).toByte()) {
            Character.END_PUNCTUATION,
            Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_SYMBOL,
            Character.MODIFIER_SYMBOL,
            Character.NON_SPACING_MARK,
            Character.FORMAT -> true
            else -> false
        }
    }
}
