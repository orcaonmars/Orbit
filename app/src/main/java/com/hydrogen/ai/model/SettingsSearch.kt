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
