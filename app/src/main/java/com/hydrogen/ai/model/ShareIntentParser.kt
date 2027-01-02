package com.hydrogen.ai.model

import kotlinx.serialization.Serializable

/**
 * Content another app shared into Hydrogen (ACTION_SEND / ACTION_SEND_MULTIPLE).
 * It is only ever placed in the composer for the user to review; it is never auto-sent.
 */
@Serializable
data class SharedContent(
    val text: String?,
    val imageUris: List<String>,
    val droppedItems: Int = 0,
    /** Concrete image type the sender declared (never a wildcard), used if the resolver reports none. */
    val declaredImageType: String? = null,
    /** True when the shared text was longer than [ShareIntentParser.MAX_SHARED_TEXT_CHARS] and was cut. */
    val textTruncated: Boolean = false,
    /** Photos past [ShareIntentParser.MAX_SHARED_IMAGES]; counted apart from [droppedItems] so the notice can say why. */
    val overLimit: Int = 0,
    /** Extra copies of a photo the other app listed more than once. The photo itself is added once. */
    val repeated: Int = 0,
    /** Everything that isn't declared as a picture. It goes the same way as a file from the Files button, with its checks. */
    val fileUris: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = text.isNullOrBlank() && imageUris.isEmpty() && fileUris.isEmpty()
}

/** Pure share-intent rules, kept out of Android/Compose so they can be unit tested. */
object ShareIntentParser {
    const val ACTION_SEND = "android.intent.action.SEND"
    const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
    const val MAX_SHARED_TEXT_CHARS = 20_000
    /** Matches what the in-app picker and photo reading handle, so sharing 200 screenshots from the gallery works. */
    const val MAX_SHARED_IMAGES = 500
    private val CONCRETE_IMAGE_TYPE = Regex("image/[a-z0-9.+-]+")

    /**
     * @param streams the EXTRA_STREAM uri(s) as strings, in order.
     * Only `content://` streams are accepted: a `file://` uri could point into Hydrogen's own
     * private storage and must never be read on another app's behalf.
     */
    fun parse(
        action: String?,
        mimeType: String?,
        text: String?,
        subject: String?,
        streams: List<String?>,
        ownPackage: String? = null
    ): SharedContent? {
        if (action != ACTION_SEND && action != ACTION_SEND_MULTIPLE) return null
        val type = mimeType?.lowercase()?.substringBefore(';')?.trim().orEmpty()

        val body = text?.trim().orEmpty()
        val title = subject?.trim().orEmpty()
        val combined = when {
            title.isEmpty() -> body
            body.isEmpty() -> title
            // Only a subject the body already opens with (or a shared link the body repeats) is redundant;
            // a short subject such as "Re" that merely occurs somewhere in the body is kept.
            body.startsWith(title, ignoreCase = true) -> body
            isLink(title) && body.contains(title) -> body
            else -> "$title\n\n$body"
        }
        val textTruncated = combined.length > MAX_SHARED_TEXT_CHARS
        val sharedText = (if (textTruncated) surrogateSafePrefix(combined, MAX_SHARED_TEXT_CHARS) else combined)
            .ifBlank { null }

        val offered = streams.filterNotNull().filter { it.isNotBlank() }
        val accepted = offered.filter { isAcceptableStream(it, ownPackage) }
        val areImages = type.startsWith("image/")
        val streamsOnce = accepted.distinct()
        val images = if (areImages) streamsOnce else emptyList()
        // A mixed share, such as a photo with a PDF, has no single type. Its files are told apart when they are read.
        val files = if (areImages) emptyList() else streamsOnce
        val overLimit = (images.size - MAX_SHARED_IMAGES).coerceAtLeast(0)
        val kept = images.take(MAX_SHARED_IMAGES)
        // Streams we could not take (not content://, or Pagoda's own) are reported, not read; extra photos separately.
        val dropped = offered.distinct().size - streamsOnce.size

        val declaredImageType = type.takeIf { kept.isNotEmpty() && CONCRETE_IMAGE_TYPE.matches(it) }
        val result = SharedContent(
            text = sharedText,
            imageUris = kept,
            droppedItems = dropped,
            overLimit = overLimit,
            repeated = if (areImages) accepted.size - images.size else 0,
            fileUris = files.take(MAX_SHARED_IMAGES),
            declaredImageType = declaredImageType,
            textTruncated = textTruncated
        )
        return result.takeUnless { it.isEmpty && dropped == 0 && overLimit == 0 }
    }

    /** [ownPackage] is the package this build runs as; both shipped app IDs are refused whatever it is. */
    fun isAcceptableStream(uri: String, ownPackage: String? = null): Boolean {
        val trimmed = uri.trim()
        if (!trimmed.regionMatches(0, "content://", 0, 10, ignoreCase = true)) return false
        val afterScheme = trimmed.substring(10)
        // Same boundaries Android's Uri uses, plus '\' which some parsers treat as a path separator.
        val end = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' || it == '\\' }
        val rawAuthority = if (end < 0) afterScheme else afterScheme.substring(0, end)
        val decoded = percentDecodeUtf8(hostOf(rawAuthority)) ?: return false
        // Strip again after decoding so an escaped '@' or ':' cannot hide the host (fails closed).
        val authority = hostOf(decoded).trimEnd('.').lowercase()
        if (authority.isEmpty() || authority.any { it.isWhitespace() || it.isISOControl() }) return false
        // Pagoda's own FileProvider: another app must not be able to make Pagoda read its private cache.
        val own = OWN_PACKAGES + listOfNotNull(ownPackage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() })
        if (own.any { authority == it || authority.startsWith("$it.") }) return false
        return true
    }

    /**
     * The development ID and the released app's ID (app/build.gradle.kts). The FileProvider authority is
     * "<applicationId>.fileprovider", so the released app must be refused here too, not only the debug build.
     */
    private val OWN_PACKAGES = listOf("com.hydrogen.ai", "com.hydrogen.ai.debug", "io.github.orcaonmars.orbit")

    /** Drops userinfo ("user@") and a ":port" from an authority. */
    private fun hostOf(authority: String): String = authority.substringAfterLast('@').substringBefore(':')

    /** Percent-decodes [text] as UTF-8; null for a malformed escape or invalid UTF-8. */
    private fun percentDecodeUtf8(text: String): String? {
        if ('%' !in text) return text
        val bytes = java.io.ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%') {
                if (i + 2 >= text.length) return null
                val hi = Character.digit(text[i + 1], 16)
                val lo = Character.digit(text[i + 2], 16)
                if (hi < 0 || lo < 0) return null
                bytes.write((hi shl 4) or lo)
                i += 3
            } else {
                // Unescaped non-ASCII is never part of a valid authority.
                if (c.code >= 0x80) return null
                bytes.write(c.code)
                i++
            }
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes.toByteArray()))
                .toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            null
        }
    }

    private fun isLink(text: String): Boolean =
        (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) &&
            text.none { it.isWhitespace() }

    private fun surrogateSafePrefix(text: String, limit: Int): String {
        val end = if (limit in 1 until text.length && text[limit - 1].isHighSurrogate()) limit - 1 else limit
        return text.take(end)
    }

    /** Adds shared text to whatever the user had already typed, without losing it. */
    fun mergeIntoDraft(existingDraft: String, sharedText: String?): String {
        val addition = sharedText?.trim().orEmpty()
        if (addition.isEmpty()) return existingDraft
        if (existingDraft.isBlank()) return addition
        return existingDraft.trimEnd() + "\n\n" + addition
    }
}
