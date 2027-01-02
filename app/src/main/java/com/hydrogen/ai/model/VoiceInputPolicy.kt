package com.hydrogen.ai.model

/**
 * Pure rules for voice input. Pagoda listens through the phone's speech recognizer (on-device when the phone
 * has one) and gets text back; audio is never saved. Dictated text only lands in the composer for the user
 * to review.
 */
object VoiceInputPolicy {
    const val MAX_TRANSCRIPT_CHARS = 5_000

    private val CLOSING_PUNCTUATION = setOf(
        ','.code, '.'.code, '?'.code, '!'.code, ':'.code, ';'.code,
        '，'.code, '。'.code, '、'.code, '．'.code, '？'.code, '！'.code, '：'.code, '；'.code
    )

    /** Blocks whose Common-script punctuation and marks (e.g. 。、「」ー！) belong to CJK text. */
    private val CJK_CONTEXT_BLOCKS = setOf(
        Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION,
        Character.UnicodeBlock.HIRAGANA,
        Character.UnicodeBlock.KATAKANA,
        Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
    )

    /** The recognizer's best (first non-blank) result, trimmed and capped; null if nothing usable. */
    fun bestTranscript(results: List<String?>?): String? =
        results.orEmpty()
            .firstNotNullOfOrNull { candidate -> candidate?.trim()?.takeIf { it.isNotEmpty() } }
            ?.let { capCodePointSafe(it, MAX_TRANSCRIPT_CHARS) }

    /** Appends dictated text to the draft with exactly one separating space. */
    fun mergeIntoDraft(draft: String, transcript: String): String {
        val spoken = transcript.trim()
        if (spoken.isEmpty()) return draft
        if (draft.isBlank()) return spoken
        val lastDraftCp = draft.codePointBefore(draft.length)
        val firstSpokenCp = spoken.codePointAt(0)
        val needsSpace = !Character.isWhitespace(lastDraftCp) &&
            !isClosingPunctuation(firstSpokenCp) &&
            !isOpeningPunctuation(lastDraftCp) &&
            !(isCjkNoSpaceContext(lastDraftCp) && isCjkNoSpaceContext(firstSpokenCp))
        val separator = if (needsSpace) " " else ""
        return draft + separator + spoken
    }

    private fun capCodePointSafe(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val end = if (maxChars > 0 && text[maxChars - 1].isHighSurrogate()) maxChars - 1 else maxChars
        return text.substring(0, end)
    }

    private fun isClosingPunctuation(codePoint: Int): Boolean {
        if (codePoint in CLOSING_PUNCTUATION) return true
        val type = Character.getType(codePoint)
        return type == Character.END_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt()
    }

    private fun isOpeningPunctuation(codePoint: Int): Boolean {
        val type = Character.getType(codePoint)
        return type == Character.START_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt()
    }

    private fun isCjkNoSpaceScript(codePoint: Int): Boolean = when (Character.UnicodeScript.of(codePoint)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA -> true
        else -> false
    }

    private fun isCjkNoSpaceContext(codePoint: Int): Boolean =
        isCjkNoSpaceScript(codePoint) || Character.UnicodeBlock.of(codePoint) in CJK_CONTEXT_BLOCKS

    /** Voice chat sends what it hears by itself, so it only starts while there is nothing waiting to be sent. */
    fun canStartVoiceChat(
        voiceAvailable: Boolean,
        isSending: Boolean,
        draftText: String,
        hasAttachments: Boolean
    ): Boolean = voiceAvailable && !isSending && draftText.isBlank() && !hasAttachments
}
