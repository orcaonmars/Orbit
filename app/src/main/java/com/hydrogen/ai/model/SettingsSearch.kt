package com.hydrogen.ai.model

import java.text.Normalizer
import java.util.Locale

/** Search words may match across a destination label, description and section. */
object SettingsSearch {
    private val COMBINING_MARKS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    fun matches(query: String, vararg labels: String): Boolean {
        val normalizedQuery = normalize(query)
        if (normalizedQuery.isEmpty()) return true
        val tokens = normalizedQuery.split(' ')
        val normalizedLabels = labels.map { normalize(it) }
        val compactLabels = normalizedLabels.map { it.replace(" ", "") }
        return tokens.all { token ->
            normalizedLabels.any { it.contains(token) } || compactLabels.any { it == token }
        }
    }

    /**
     * While the IME composes at the end of the query, its last Hangul character may be
     * an unfinished syllable. Earlier syllables still match exactly. Once committed,
     * callers use [matches] again. Mid-query composition keeps committed matching.
     * This does not predict final-consonant migration into the next syllable.
     */
    fun matchesComposing(query: String, composingStart: Int, composingEnd: Int, vararg labels: String): Boolean {
        if (matches(query, *labels)) return true
        if (composingStart < 0 || composingStart >= composingEnd || composingEnd != query.length ||
            query.isEmpty() || !isHangul(query.last())) return false

        val normalizedQuery = normalize(query)
        // Do not pull a committed leading jamo or syllable into the open character.
        if (!normalizedQuery.startsWith(normalize(query.substring(0, composingStart)))) return false
        val tokens = normalizedQuery.split(' ')
        val lastToken = tokens.last()
        if (lastToken.isEmpty() || !isHangul(lastToken.last())) return false
        val normalizedLabels = labels.map { normalize(it) }
        val compactLabels = normalizedLabels.map { it.replace(" ", "") }
        if (!tokens.dropLast(1).all { token ->
                normalizedLabels.any { it.contains(token) } || compactLabels.any { it == token }
            }) return false

        val closedPrefix = lastToken.dropLast(1)
        val openCharacter = Normalizer.normalize(lastToken.takeLast(1), Normalizer.Form.NFKD)
        return (normalizedLabels + compactLabels).any { label ->
            label.indices.any { start ->
                val next = start + closedPrefix.length
                label.startsWith(closedPrefix, start) && next < label.length &&
                    Normalizer.normalize(label[next].toString(), Normalizer.Form.NFKD).startsWith(openCharacter)
            }
        }
    }

    private fun isHangul(character: Char): Boolean =
        character in '\uAC00'..'\uD7A3' || character in '\u1100'..'\u1112' ||
            character in '\u1161'..'\u1175' || character in '\u11A8'..'\u11C2' ||
            character in '\u3131'..'\u3163'

    private fun normalize(text: String): String =
        Normalizer.normalize(
            Normalizer.normalize(text, Normalizer.Form.NFKD)
                .replace(COMBINING_MARKS, ""),
            Normalizer.Form.NFC
        )
            .lowercase(Locale.ROOT)
            .replace('\u03C2', '\u03C3')
            .replace(NON_ALNUM, " ")
            .trim()
}
