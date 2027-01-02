package com.hydrogen.ai.network

import java.net.URLEncoder

/**
 * Hides API keys and tokens in text that may be shown, copied or saved (error details, the error log, a support
 * report). Some services echo part of a rejected key in their error message, and a pasted curl line can carry one.
 * Redaction is best effort and pattern based, so error text is also never sent anywhere by Pagoda itself.
 */
object SecretRedactor {
    const val HIDDEN = "[hidden]"
    private const val WHOLE_TOKEN_BELOW = 6

    /** Known key shapes, longest prefixes first so "sk-ant-" wins over "sk-". */
    private val KEY_SHAPES = listOf(
        Regex("""sk-ant-[A-Za-z0-9_\-]{6,}"""),
        Regex("""sk-or-[A-Za-z0-9_\-]{6,}"""),
        Regex("""sk-proj-[A-Za-z0-9_\-]{6,}"""),
        Regex("""sk-svcacct-[A-Za-z0-9_\-]{6,}"""),
        Regex("""sk-[A-Za-z0-9_\-*]{12,}"""),
        Regex("""AQ\.[A-Za-z0-9_-]{8,}(?:\.[A-Za-z0-9_-]+)*"""),
        Regex("""AIza[0-9A-Za-z_\-]{20,}"""),
        Regex("""gsk_[A-Za-z0-9]{10,}"""),
        Regex("""xai-[A-Za-z0-9]{10,}"""),
        Regex("""hf_[A-Za-z0-9]{10,}"""),
        Regex("""nvapi-[A-Za-z0-9_\-]{10,}"""),
        Regex("""fw_[A-Za-z0-9]{10,}"""),
        Regex("""csk-[A-Za-z0-9]{10,}"""),
        Regex("""pplx-[A-Za-z0-9]{10,}"""),
        Regex("""github_pat_[A-Za-z0-9_]{16,}"""),
        Regex("""gh[pos]_[A-Za-z0-9]{16,}"""),
        Regex("""ya29\.[A-Za-z0-9_\-\.]{16,}"""),
        Regex("""r8_[A-Za-z0-9]{10,}"""),
        Regex("""eyJ[A-Za-z0-9_\-]{6,}\.eyJ[A-Za-z0-9_\-]{6,}\.[A-Za-z0-9_\-]{6,}"""),
        // Shorter key-shaped URL segments must not leak in diagnostic paths.
        // Keep the separators so the remaining route is still useful.
        Regex("""(?i)(?<=/)sk-[A-Za-z0-9_\-]{6,}(?=[/?#\s"'>,;)]|$)""")
    )

    /** Whole provider credentials only. A JWT can itself be a short-lived authorization code. */
    internal fun isProviderKey(text: String): Boolean =
        !text.startsWith("eyJ") && KEY_SHAPES.any { it.matches(text) }

    /** "Bearer abc...", "x-api-key: abc...", "api_key=abc..." and similar, whatever the key looks like. */
    private val LABELLED = listOf(
        Regex("""(?i)(bearer\s+)([A-Za-z0-9._~+/=\-]{8,})"""),
        Regex("""(?i)(authorization["']?\s*[:=]\s*["']?(?:basic|token|apikey)\s+)([^\s"',}&]{6,})"""),
        Regex("""(?i)((?:x-api-key|x-goog-api-key|authorization|api[_-]?key|access[_-]?token)["']?\s*[:=]\s*["']?)([^\s"',}&]{8,})"""),
        Regex("""(?i)([?&](?:key|token|api_key)=)([^\s&"']{8,})"""),
        Regex("""(?i)((?:token|secret|password|api[_-]?key)["']?\s*[:=]\s*["']?)([^\s"',}&]{6,})"""),
        // The password in a URL authority.
        Regex("""(?i)(\b[a-z][a-z0-9+.\-]*://[^/\s:@]*:)([^/\s@]+)(?=@)""")
    )

    fun redact(text: String, knownSecrets: Collection<String?> = emptyList()): String {
        if (text.isEmpty()) return text
        var out = text
        val candidates = linkedSetOf<String>()
        for (secret in knownSecrets) {
            val s = secret?.trim().orEmpty()
            if (s.isEmpty()) continue
            candidates.add(s)
            val urlEncoded = runCatching { URLEncoder.encode(s, "UTF-8") }.getOrNull()
            if (!urlEncoded.isNullOrEmpty() && urlEncoded != s) {
                candidates.add(urlEncoded)
                candidates.add(urlEncoded.replace("+", "%20"))
            }
            val jsonEscaped = escapeJson(s)
            if (jsonEscaped != s) candidates.add(jsonEscaped)
        }
        for (candidate in candidates.sortedByDescending { it.length }) {
            // A very short value, such as a placeholder key for a local server, is hidden only where it stands on its
            // own. Replacing it inside words would turn "max retries exceeded" into "ma[hidden] retries e[hidden]ceeded".
            out = if (candidate.length >= WHOLE_TOKEN_BELOW) out.replace(candidate, HIDDEN)
            else Regex("(?<![A-Za-z0-9_-])" + Regex.escape(candidate) + "(?![A-Za-z0-9_-])").replace(out, HIDDEN)
        }
        for (pattern in LABELLED) {
            out = pattern.replace(out) { m -> m.groupValues[1] + HIDDEN }
        }
        for (pattern in KEY_SHAPES) {
            out = pattern.replace(out, HIDDEN)
        }
        return out
    }

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '/' -> append("\\/")
                '\b' -> append("\\b")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}
