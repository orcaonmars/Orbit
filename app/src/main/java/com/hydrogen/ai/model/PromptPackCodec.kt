package com.hydrogen.ai.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * Turns a set of saved prompts into one line of plain text ("orbit-prompts:v1:" + URL-safe Base64 JSON) that can
 * be pasted into any chat app, and back. Decoding never throws: anything odd yields a short plain-English message,
 * and every field is cleaned and length-checked, so a pasted pack is only ever data (never code or a URL).
 */
object PromptPackCodec {
    const val PREFIX = "orbit-prompts:v1:"
    const val MAX_PROMPTS = 20
    const val MAX_TITLE = 60
    const val MAX_TEXT = 4000
    const val MAX_TOKEN = 120_000
    private const val AUTO_TITLE = 40

    @Serializable
    data class SharedPrompt(val title: String, val text: String)

    @Serializable
    private data class Pack(val prompts: List<SharedPrompt> = emptyList())

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Encodes up to [MAX_PROMPTS] prompts (extra ones dropped; titles and texts trimmed and clipped to the limits;
     * entries with a blank text dropped; a blank title becomes the first 40 characters of the text's first line).
     * Trailing prompts are also dropped until the encoded token fits [MAX_TOKEN].
     */
    fun encode(prompts: List<SharedPrompt>): String {
        var clean = prompts.mapNotNull { prompt ->
            val text = clip(clean(prompt.text).trim(), MAX_TEXT).trim()
            if (text.isEmpty()) return@mapNotNull null
            val title = clip(clean(prompt.title).trim().ifEmpty { autoTitle(text) }, MAX_TITLE).trim()
            SharedPrompt(title, text)
        }.distinct().take(MAX_PROMPTS)
        while (true) {
            val bytes = json.encodeToString(Pack(clean)).toByteArray(Charsets.UTF_8)
            val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            if (token.length <= MAX_TOKEN) return PREFIX + token
            clean = clean.dropLast(1)
        }
    }

    /** Convenience for the Saved prompts dialog. */
    fun fromSaved(prompts: List<SavedPrompt>): List<SharedPrompt> = prompts.map { SharedPrompt(it.title, it.text) }

    /**
     * Adds [imported] prompts to the top of the local library, skipping any whose text is already saved, and keeps
     * the library's own limits. Ids are made locally from [idPrefix] (never taken from the code). Returns the new
     * library and how many prompts were actually added.
     */
    fun mergeInto(existing: List<SavedPrompt>, imported: List<SharedPrompt>, idPrefix: String): Pair<List<SavedPrompt>, Int> {
        val remaining = (PromptLibrary.MAX_PROMPTS - existing.size).coerceAtLeast(0)
        if (remaining == 0) return existing.take(PromptLibrary.MAX_PROMPTS) to 0
        val known = existing.map { it.text.trim() }.toMutableSet()
        val usedIds = existing.map { it.id }.toMutableSet()
        val added = imported.mapIndexedNotNull { index, prompt ->
            val text = PromptLibrary.clip(prompt.text, PromptLibrary.MAX_TEXT_LENGTH)
            if (text.isBlank() || !known.add(text.trim())) return@mapIndexedNotNull null
            var id = "$idPrefix-$index"
            var suffix = 1
            while (!usedIds.add(id)) {
                id = "$idPrefix-$index-$suffix"
                suffix++
            }
            val title = PromptLibrary.titleFor(prompt.title) ?: PromptLibrary.titleFor(text) ?: "Prompt"
            SavedPrompt(id = id, title = title, text = text)
        }.take(remaining)
        return (added + existing).take(PromptLibrary.MAX_PROMPTS) to added.size
    }

    /** Finds [PREFIX] anywhere in [text] (for example inside a whole pasted message) and reads the pack. */
    fun decode(text: String): Result<List<SharedPrompt>> {
        val start = text.indexOf(PREFIX)
        if (start < 0) {
            return failure(
                if (text.contains("orbit-prompts:")) "This prompt pack is from a newer Pagoda version."
                else "No Pagoda prompt pack found."
            )
        }
        val token = text.substring(start + PREFIX.length).takeWhile { !it.isWhitespace() }
        if (token.isEmpty()) return failure("The prompt pack is empty.")
        if (token.length > MAX_TOKEN) return failure("The prompt pack is too long.")
        // A pasted code often ends in a wrapper or punctuation ("`", ")", "."): none of it is part of the token.
        val base64 = token.trimEnd { !isBase64Char(it) && it != '=' }.trimEnd('=')
        val decoded = try {
            String(Base64.getUrlDecoder().decode(base64), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            return failure("The prompt pack is damaged.")
        }
        val pack = try {
            json.decodeFromString<Pack>(decoded)
        } catch (e: Exception) {
            return failure("The prompt pack is damaged.")
        }
        if (pack.prompts.isEmpty()) return failure("The prompt pack has no prompts.")
        if (pack.prompts.size > MAX_PROMPTS) return failure("A prompt pack can hold at most $MAX_PROMPTS prompts.")
        val prompts = pack.prompts.map { prompt ->
            val title = clean(prompt.title).trim()
            val body = clean(prompt.text).trim()
            if (title.length > MAX_TITLE) return failure("Prompt titles must be $MAX_TITLE characters or fewer.")
            if (body.isEmpty()) return failure("Every prompt in the pack needs text.")
            if (body.length > MAX_TEXT) return failure("Prompt texts must be $MAX_TEXT characters or fewer.")
            // Preserve original title even if empty; auto-generate only when title is truly empty
            SharedPrompt(title.ifEmpty { autoTitle(body) }, body)
        }
        return Result.success(prompts.distinct())
    }

    private fun isBase64Char(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_'

    private fun autoTitle(text: String): String =
        clip(text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty(), AUTO_TITLE).trim()

    /** Takes at most [max] chars without leaving half of a surrogate pair (e.g. an emoji) at the end. */
    private fun clip(text: String, max: Int): String =
        text.take(max).let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }

    /** Drops ASCII control characters except newline and tab (also removes stray carriage returns). */
    private fun clean(text: String): String =
        text.filter { it == '\n' || it == '\t' || !(it < ' ' || it == '\u007F') }

    private fun failure(message: String): Result<List<SharedPrompt>> = Result.failure(IllegalArgumentException(message))
}
