package com.hydrogen.ai.model

import java.util.Locale

object ModelCatalogSearch {
    /** Keep the clear control available when a refresh or free-only filter shrinks the catalog. */
    fun shouldShowSearch(modelCount: Int, visibleLimit: Int, query: String): Boolean =
        modelCount > visibleLimit || query.isNotBlank()

    fun matches(fields: List<String>, query: String): Boolean {
        val terms = tokenize(query)
        if (terms.isEmpty()) return true
        val indexed = fields.mapNotNull { field ->
            val tokens = tokenize(field)
            if (tokens.isEmpty()) null else tokens.joinToString(" ") to tokens.joinToString("")
        }
        return terms.all { term ->
            indexed.any { (normalized, compact) ->
                normalized.contains(term) || compact.contains(term)
            }
        }
    }

    fun filter(ids: List<String>, query: String): List<String> {
        val terms = tokenize(query)
        if (terms.isEmpty()) return ids

        val compactQuery = terms.joinToString("")
        val boundaryTerms = terms.map { " $it" }
        val tier0 = ArrayList<String>()
        val tier1 = ArrayList<String>()
        val tier2 = ArrayList<String>()
        val tier3 = ArrayList<String>()

        for (id in ids) {
            val tokens = tokenize(id)
            val normalized = tokens.joinToString(" ")
            val compact = tokens.joinToString("")

            var matchesAll = true
            for (term in terms) {
                if (!normalized.contains(term) && !compact.contains(term)) {
                    matchesAll = false
                    break
                }
            }
            if (!matchesAll) continue

            val slashIndex = id.lastIndexOf('/')
            val compactName = if (slashIndex < 0) compact else compactOf(id, slashIndex + 1)

            when {
                compactQuery == compact || compactQuery == compactName -> tier0.add(id)
                compactName.startsWith(compactQuery) -> tier1.add(id)
                terms.indices.all { i ->
                    normalized.startsWith(terms[i]) || normalized.contains(boundaryTerms[i])
                } -> tier2.add(id)
                else -> tier3.add(id)
            }
        }

        val result = ArrayList<String>(tier0.size + tier1.size + tier2.size + tier3.size)
        result.addAll(tier0)
        result.addAll(tier1)
        result.addAll(tier2)
        result.addAll(tier3)
        return result
    }

    private fun tokenize(input: String): List<String> {
        val lower = input.lowercase(Locale.ROOT)
        val tokens = ArrayList<String>()
        var start = -1
        for (i in lower.indices) {
            if (isSeparator(lower[i])) {
                if (start >= 0) {
                    tokens.add(lower.substring(start, i))
                    start = -1
                }
            } else if (start < 0) {
                start = i
            }
        }
        if (start >= 0) {
            tokens.add(lower.substring(start))
        }
        return tokens
    }

    private fun compactOf(input: String, startIndex: Int): String {
        val lower = input.substring(startIndex).lowercase(Locale.ROOT)
        val sb = StringBuilder(lower.length)
        for (c in lower) {
            if (!isSeparator(c)) sb.append(c)
        }
        return sb.toString()
    }

    private fun isSeparator(c: Char): Boolean =
        c == '-' || c == '_' || c == '.' || c == '/' || c == ':' || c.isWhitespace() ||
            c == '\u2013' || c == '\u2014'
}
