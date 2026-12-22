package com.hydrogen.ai.model

import java.net.URI
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class WebSource(
    val title: String,
    val url: String,
    val domain: String,
    /** UTF-16 offsets after the cited phrases in the final answer. */
    val ends: List<Int> = emptyList()
)

/**
 * Pure Kotlin parser for Gemini `groundingMetadata` search results.
 * Never throws on malformed or unexpected JSON shapes.
 */
object GroundingSources {

    const val MAX_SOURCES = 8
    const val MAX_TITLE = 80
    const val MAX_URL = 2048
    const val MAX_MENTIONS = 8
    private const val MAX_SEARCH_QUERIES = 5
    private const val ELLIPSIS = "…"

    fun parse(candidate: JsonObject): List<WebSource> {
        val metadata = candidate["groundingMetadata"] as? JsonObject ?: return emptyList()
        val chunks = metadata["groundingChunks"] as? JsonArray ?: return emptyList()

        val seenUrls = HashSet<String>()
        val sources = ArrayList<WebSource>(minOf(chunks.size, MAX_SOURCES))

        for (chunk in chunks) {
            if (sources.size >= MAX_SOURCES) break

            val web = (chunk as? JsonObject)?.get("web") as? JsonObject ?: continue
            val rawUri = (web["uri"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: continue

            val rawTitle = (web["title"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                .orEmpty()
            val source = source(rawUri, rawTitle) ?: continue
            if (seenUrls.add(urlKey(source.url))) sources.add(source)
        }

        return sources
    }

    /**
     * Adds the sources in one raw response or stream event ([payload] JSON with `candidates`) to
     * [previous], keeping order, dropping repeated URLs and capping at [MAX_SOURCES]. Never throws.
     */
    fun collect(payload: String, previous: List<WebSource> = emptyList()): List<WebSource> {
        if (!payload.contains("groundingMetadata")) return previous
        val root = runCatching { Json.parseToJsonElement(payload) }.getOrNull() ?: return previous
        val responses = when (root) {
            is JsonArray -> root.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(root)
            else -> emptyList()
        }
        val found = responses.flatMap { response ->
            val first = (response["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
            if (first == null) emptyList() else parse(first)
        }
        if (found.isEmpty()) return previous
        return (previous + found).distinctBy { urlKey(it.url) }.take(MAX_SOURCES)
    }

    fun searchQueries(candidate: JsonObject): List<String> {
        val metadata = candidate["groundingMetadata"] as? JsonObject ?: return emptyList()
        val queries = metadata["webSearchQueries"] as? JsonArray ?: return emptyList()

        val result = ArrayList<String>(minOf(queries.size, MAX_SEARCH_QUERIES))
        for (item in queries) {
            if (result.size >= MAX_SEARCH_QUERIES) break
            val text = (item as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.let(::stripControlChars)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: continue
            result.add(text)
        }
        return result
    }

    fun toMarkdownFooter(sources: List<WebSource>, heading: String = "Sources"): String {
        if (sources.isEmpty()) return ""
        return buildString {
            append("\n\n**").append(heading).append("**\n")
            sources.forEachIndexed { index, source ->
                if (index > 0) append('\n')
                val displayTitle = source.title.ifBlank { source.domain }
                append(index + 1)
                append(". [")
                append(escapeMarkdownTitle(displayTitle))
                append("](")
                append(encodeMarkdownUrl(source.url))
                append(')')
            }
        }
    }

    /** Same validation at ingestion and after reading untrusted imported history. */
    internal fun source(url: String, title: String, ends: List<Int> = emptyList()): WebSource? {
        if (url.length !in 1..MAX_URL || url.any { it.isISOControl() || it.isDirectionalControl() }) return null
        val domain = extractValidDomain(url) ?: return null
        return WebSource(cleanAndTruncateTitle(title.take(512), domain), url, domain, ends.take(MAX_MENTIONS))
    }

    private fun Char.isDirectionalControl() = this in '\u202a'..'\u202e' || this in '\u2066'..'\u2069'

    private fun extractValidDomain(rawUri: String): String? {
        val uri = try {
            URI(rawUri)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.isOpaque) return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null

        val host = uri.host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return host.removePrefix("www.").ifBlank { host }
    }

    /**
     * Duplicate-detection key only (the shown/linked URL stays the first one received): scheme and host are
     * case-insensitive, a default port and an empty path equal their omitted / "/" forms. Path, query and
     * fragment stay case-sensitive. Unparseable input falls back to the trimmed text.
     */
    internal fun urlKey(rawUri: String): String {
        val uri = runCatching { URI(rawUri.trim()) }.getOrNull() ?: return rawUri.trim()
        val scheme = uri.scheme?.lowercase() ?: return rawUri.trim()
        val host = uri.host?.lowercase() ?: return rawUri.trim()
        val port = when {
            uri.port == -1 -> ""
            scheme == "http" && uri.port == 80 -> ""
            scheme == "https" && uri.port == 443 -> ""
            else -> ":${uri.port}"
        }
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        return "$scheme://$host$port$path$query$fragment"
    }

    private fun cleanAndTruncateTitle(rawTitle: String, fallbackDomain: String): String {
        val cleaned = stripControlChars(rawTitle).trim()
        val base = cleaned.ifBlank { fallbackDomain }
        if (base.length <= MAX_TITLE) return base

        var end = MAX_TITLE - ELLIPSIS.length
        if (end > 0 && base[end - 1].isHighSurrogate()) {
            end--
        }
        val prefix = base.substring(0, end).trimEnd()
        return if (prefix.isEmpty()) fallbackDomain.take(MAX_TITLE) else prefix + ELLIPSIS
    }

    private fun stripControlChars(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (!ch.isISOControl() && !ch.isDirectionalControl() && ch != '\u2028' && ch != '\u2029') {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun escapeMarkdownTitle(title: String): String {
        val sb = StringBuilder(title.length)
        for (ch in title) {
            when (ch) {
                '\\', '[', ']', '(', ')' -> {
                    sb.append('\\')
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun encodeMarkdownUrl(url: String): String {
        val sb = StringBuilder(url.length)
        for (ch in url) {
            when (ch) {
                ' ' -> sb.append("%20")
                '(' -> sb.append("%28")
                ')' -> sb.append("%29")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
