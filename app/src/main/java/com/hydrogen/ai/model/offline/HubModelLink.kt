package com.hydrogen.ai.model.offline

import java.net.URI

internal data class HubModelLink(val repo: String, val revision: String? = null, val file: String? = null) {
    companion object {
        private val component = Regex("[A-Za-z0-9_][A-Za-z0-9._-]{0,95}")
        internal fun validRepo(s: String): Boolean {
            if (s.length !in 1..193) return false // At most two 96-character components and a slash.
            val parts = s.split('/')
            return parts.size in 1..2 && parts.all { component.matches(it) && !it.contains("..") && !it.endsWith(".git") }
        }
        internal fun validModelRepo(s: String) = validRepo(s) &&
            s.substringBefore('/') !in setOf("datasets", "spaces", "api", "models")

        internal fun validFile(s: String): Boolean = s.length in 1..1024 && s.split('/').all {
            it.isNotEmpty() && it != "." && it != ".." && it.none { c ->
                c < ' ' || c == '\u007f' || c in "\\:%?#"
            }
        }

        /** Parse locally; never resolve a redirect or fetch a pasted URL. */
        fun parse(input: String): HubModelLink? {
            if (input.length > 4096) return null
            val uri = runCatching { URI(input.trim()) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", true) || uri.host?.lowercase() !in setOf("huggingface.co", "hf.co") ||
                uri.rawUserInfo != null || uri.port !in listOf(-1,443) || uri.rawFragment != null ||
                uri.rawQuery !in listOf(null, "download=true", "download=false", "download=1")) return null
            val path = uri.rawPath ?: return null
            if (!path.startsWith("/") || path.contains("%2f", true) || path.contains("%5c", true)) return null
            val parts = uri.path.removePrefix("/").removeSuffix("/").split('/')
            // A canonical namespaced repository takes precedence over a legacy one-part repo.
            // "blob" and "resolve" are valid repo names as well as route markers.
            val marker = listOf(2, 1).firstOrNull { i -> parts.getOrNull(i) in listOf("blob", "resolve") && parts.size >= i + 3 }
            val repo = parts.take(marker ?: parts.size).joinToString("/")
            if (!validModelRepo(repo)) return null
            if (marker == null) return HubModelLink(repo)
            if (path.endsWith('/')) return null
            val revision = parts[marker + 1]
            val file = parts.drop(marker + 2).joinToString("/")
            if (!component.matches(revision) || revision.contains("..") || !validFile(file)) return null
            return HubModelLink(repo, revision, file)
        }
    }
}
