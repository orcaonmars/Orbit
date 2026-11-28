package com.hydrogen.ai.model

import java.text.Normalizer

/** Search suggestions are source-backed presets, not proof that a service is reachable. */
object ProviderCatalog {
    private data class HostPort(val host: String, val port: Int?)

    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val SEPARATORS = Regex("[\\s\\-_.:/\\\\?#@=&,()+]+")

    /**
     * Preserve the provider's curated order. Search all group names, titles, descriptions,
     * and endpoint hostnames, without ever matching API keys or user chat content.
     *
     * Case, underscores and hyphens are folded on both sides, so "lm-studio", "LM_Studio" and "lm studio" find the
     * same card and a hostname copied from a service's docs matches however it is punctuated.
     */
    fun search(query: String, presets: List<ProviderPreset> = ProviderPreset.entries): List<ProviderPreset> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return presets
        val queryAuthority = parseQueryAuthority(trimmed)
        if (queryAuthority != null) {
            val hostMatches = presets.filter { preset ->
                val presetAuthority = parseHostPort(preset.hostLabel.trim()) ?: return@filter false
                hostMatches(queryAuthority, presetAuthority)
            }
            if (hostMatches.isNotEmpty()) return hostMatches
            val fallback = if (queryAuthority.port != null) "${queryAuthority.host} ${queryAuthority.port}" else queryAuthority.host
            return termSearch(fallback, presets)
        }
        return termSearch(trimmed, presets)
    }

    /**
     * Groups of matching providers in catalogue order. A group with no match is left out, so the sheet never shows an
     * empty section under a label.
     */
    fun grouped(
        query: String,
        presets: List<ProviderPreset> = ProviderPreset.entries
    ): Map<PresetGroup, List<ProviderPreset>> {
        val matching = search(query, presets)
        return PresetGroup.entries.associateWith { group ->
            matching.filter { it.group == group }
        }.filterValues { it.isNotEmpty() }
    }

    private fun termSearch(query: String, presets: List<ProviderPreset>): List<ProviderPreset> {
        val terms = fold(query).split(' ').filter { it.isNotEmpty() }
        if (terms.isEmpty()) return presets
        return presets.filter { preset ->
            val searchable = fold(
                listOf(preset.title, preset.subtitle, preset.group.label, preset.name, preset.hostLabel)
                    .joinToString(" ")
            )
            terms.all { term -> term in searchable }
        }
    }

    private fun parseQueryAuthority(trimmed: String): HostPort? {
        val authority = if ("://" in trimmed) {
            trimmed.substringAfter("://")
                .takeWhile { it != '/' && it != '?' && it != '#' && !it.isWhitespace() }
        } else {
            if (trimmed.any { it.isWhitespace() }) return null
            trimmed.takeWhile { it != '/' && it != '?' && it != '#' }
        }
        return parseHostPort(authority.substringAfterLast('@'))
    }

    private fun parseHostPort(raw: String): HostPort? {
        if (raw.isEmpty() || raw.any { it.isWhitespace() }) return null
        val colonIndex = raw.indexOf(':')
        val hostPart: String
        val port: Int?
        if (colonIndex >= 0) {
            if (raw.indexOf(':', colonIndex + 1) >= 0) return null
            hostPart = raw.substring(0, colonIndex)
            val portPart = raw.substring(colonIndex + 1)
            if (portPart.isEmpty() || !portPart.all { it.isDigit() }) return null
            port = portPart.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        } else {
            hostPart = raw
            port = null
        }
        val host = hostPart.trimEnd('.').lowercase()
        if (host.isEmpty() || host.startsWith('.') || ".." in host) return null
        val labels = host.split('.')
        if (labels.any { it.isEmpty() || it.startsWith('-') || it.endsWith('-') || !it.all { ch -> ch in 'a'..'z' || ch in '0'..'9' || ch == '-' } }) {
            return null
        }
        val validShape = host == "localhost" || isIpv4(host) || (labels.size >= 2 && !labels.last().all { it.isDigit() })
        if (!validShape) return null
        return HostPort(host, port)
    }

    private fun isIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { it.length in 1..3 && it.all { ch -> ch.isDigit() } && (it.toIntOrNull() ?: -1) in 0..255 }
    }

    private fun hostMatches(query: HostPort, preset: HostPort): Boolean {
        if (query.port != null && preset.port != null && query.port != preset.port) return false
        if (query.host == preset.host) return true
        return '.' in preset.host && !isIpv4(preset.host) && query.host.endsWith(".${preset.host}")
    }

    /** Lowercases and turns separators into single spaces so a query and the indexed text fold the same way. */
    private fun fold(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFKD)
        val stripped = COMBINING_MARKS.replace(normalized, "")
        return SEPARATORS.replace(stripped.lowercase(), " ").trim()
    }
}
