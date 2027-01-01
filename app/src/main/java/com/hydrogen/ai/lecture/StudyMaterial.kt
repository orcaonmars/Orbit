package com.hydrogen.ai.lecture

import java.text.BreakIterator
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
data class LectureSegment(val startMs: Long, val endMs: Long, val text: String)

@Serializable
data class LectureNote(val timestampMs: Long, val text: String)

@Serializable
data class LectureFlashcard(val timestampMs: Long, val question: String, val answer: String)

@Serializable
data class StudyMaterials(val notes: List<LectureNote>, val flashcards: List<LectureFlashcard>)

/**
 * Offline, editable draft excerpts and cloze cards. This is not a semantic summary:
 * every word comes from a transcript segment and is anchored to that segment's start.
 */
internal object StudyMaterial {
    private const val MAX_ITEMS = 40
    private const val MAX_TEXT = 1000
    private const val BLANK = "…"

    private data class Source(val segment: LectureSegment, val firstWord: Int)
    private data class Span(val start: Int, val end: Int, val score: Int)

    fun generate(segments: List<LectureSegment>): StudyMaterials {
        val sources = segments.mapNotNull { segment ->
            if (segment.startMs < 0 || segment.endMs <= segment.startMs) null
            else firstWord(segment.text)?.let { Source(segment, it) }
        }.sortedWith(compareBy({ it.segment.startMs }, { it.segment.endMs }))

        // Sample the whole class rather than filling every slot with the opening few minutes.
        // Long arithmetic keeps the evenly spaced indices safe even for a very large input.
        val selected = if (sources.size <= MAX_ITEMS) sources else List(MAX_ITEMS) { index ->
            sources[(index.toLong() * sources.lastIndex / (MAX_ITEMS - 1)).toInt()]
        }
        val notes = selected.map { source -> LectureNote(source.segment.startMs, excerpt(source)) }
        val cards = notes.mapNotNull { note ->
            cloze(note.text)?.let { span ->
                LectureFlashcard(
                    note.timestampMs,
                    note.text.substring(0, span.start) + BLANK + note.text.substring(span.end),
                    note.text.substring(span.start, span.end)
                )
            }
        }
        return StudyMaterials(notes, cards)
    }

    /** Reject damaged UTF-16, control data and segments with no words. */
    private fun firstWord(text: String): Int? {
        var word: Int? = null
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char.isLowSurrogate() || char.isHighSurrogate() &&
                (index + 1 >= text.length || !text[index + 1].isLowSurrogate())) return null
            val point = text.codePointAt(index)
            if (Character.isISOControl(point) && point != 9 && point != 10 && point != 13) return null
            if (word == null && Character.isLetterOrDigit(point)) word = index
            index += Character.charCount(point)
        }
        return word
    }

    /** Keep the actual contiguous source excerpt, never add generated words or cut a surrogate pair. */
    private fun excerpt(source: Source): String {
        val text = source.segment.text
        var start = text.indexOfFirst { !it.isWhitespace() }
        val firstWordWidth = Character.charCount(text.codePointAt(source.firstWord))
        if (source.firstWord - start > MAX_TEXT - firstWordWidth) start = source.firstWord
        var end = start + minOf(MAX_TEXT, text.length - start)
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        return text.substring(start, end).trimEnd()
    }

    private fun letters(text: String, start: Int = 0, end: Int = text.length): Int {
        var count = 0
        var index = start
        while (index < end) {
            val point = text.codePointAt(index)
            if (Character.isLetterOrDigit(point)) count++
            index += Character.charCount(point)
        }
        return count
    }

    private fun cjk(point: Int): Boolean = when (Character.UnicodeScript.of(point)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL -> true
        else -> false
    }

    private fun cloze(text: String): Span? {
        // Don't create an ambiguous second blank in an excerpt that already contains one.
        if (BLANK in text) return null
        val total = letters(text)
        if (total < 5) return null
        val words = BreakIterator.getWordInstance(Locale.ROOT).apply { setText(text) }
        var best: Span? = null
        var start = words.first()
        var end = words.next()
        while (end != BreakIterator.DONE) {
            val count = letters(text, start, end)
            // Pick an actual word/number, with enough surrounding context for a useful card.
            // Allow short CJK words and numbers; don't turn a long unbroken identifier into an answer.
            if (count > 0 && total - count >= 3 && end - start <= 48 &&
                (count >= 2 || cjk(text.codePointAt(start)) || Character.isDigit(text.codePointAt(start))) &&
                (best == null || count > best.score)) best = Span(start, end, count)
            start = end
            end = words.next()
        }
        if (best != null) return best

        // Some platform word iterators return an entire CJK sentence as one word. Preserve a
        // short contiguous excerpt instead, with context and code-point boundaries intact.
        var offset = 0
        while (offset < text.length) {
            val point = text.codePointAt(offset)
            val next = offset + Character.charCount(point)
            if (cjk(point) && next < text.length && cjk(text.codePointAt(next))) {
                val after = next + Character.charCount(text.codePointAt(next))
                if (total - letters(text, offset, after) >= 3) return Span(offset, after, 2)
            }
            offset = next
        }
        return null
    }
}
