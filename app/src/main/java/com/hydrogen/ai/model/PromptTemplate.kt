package com.hydrogen.ai.model

import java.util.Locale

/**
 * Saved prompts with blanks: "Explain {{topic}} to a {{audience}}" asks for the topic and audience each time
 * it is used. Only `{{name}}` placeholders with a short, plain name count; anything else stays as written.
 * Names that differ only in case or spacing ("{{Topic}}", "{{ topic }}") are the same blank. Only the first
 * [MAX_VARIABLES] distinct names are blanks; later ones stay as written everywhere, so the preview matches
 * what is sent.
 */
object PromptTemplate {
    const val MAX_VARIABLES = 8
    const val MAX_NAME = 32

    private val placeholder = Regex("\\{\\{([^{}]*)\\}\\}")
    private val validName = Regex("[\\p{L}\\p{N} _-]{1,$MAX_NAME}")
    private val letterOrDigit = Regex("[\\p{L}\\p{N}]")
    private val whitespace = Regex("\\s+")

    /** A placeholder name, or null when it is not one (it needs at least one letter or digit, so a label shows). */
    private fun nameOf(raw: String): String? =
        raw.trim().takeIf { validName.matches(it) && letterOrDigit.containsMatchIn(it) }

    /** Identity of a name: trimmed, inner whitespace collapsed, compared case-insensitively. */
    private fun key(name: String): String = name.trim().replace(whitespace, " ").lowercase(Locale.ROOT)

    /** Keys of the blanks that are asked for: the first [MAX_VARIABLES] distinct ones. */
    private fun activeKeys(text: String): Set<String> = variables(text).mapTo(HashSet(), ::key)

    /** Distinct variable names (first-seen spelling) in order of first appearance, at most [MAX_VARIABLES]. */
    fun variables(text: String): List<String> =
        placeholder.findAll(text)
            .mapNotNull { nameOf(it.groupValues[1]) }
            .distinctBy(::key)
            .take(MAX_VARIABLES)
            .toList()

    /** Replaces each placeholder that has a value; values are inserted literally and never re-scanned. */
    fun fill(text: String, values: Map<String, String>): String {
        if (values.isEmpty()) return text
        val byKey = HashMap<String, String>()
        values.forEach { (name, value) -> byKey.putIfAbsent(key(name), value) }
        val active = activeKeys(text)
        return placeholder.replace(text) { match ->
            val k = nameOf(match.groupValues[1])?.let(::key)
            val value = if (k != null && k in active) byKey[k] else null
            value ?: match.value
        }
    }

    /** One-line preview with each valid blank shown as "___": "Plan a ___-day trip to ___". */
    fun blanked(text: String): String {
        val active = activeKeys(text)
        return placeholder.replace(text) { match ->
            val k = nameOf(match.groupValues[1])?.let(::key)
            if (k != null && k in active) "___" else match.value
        }
            .replace(whitespace, " ")
            .trim()
    }

    /** Ready-made templates offered when the saved-prompt list is empty. */
    val EXAMPLES = listOf(
        "Write a short, friendly email to {{recipient}} about {{subject}}.",
        "Translate this into {{language}}, keeping the tone:\n\n{{text}}",
        "Explain {{topic}} to {{audience}} in five sentences, with one everyday example.",
        "Plan a {{days}}-day trip to {{place}} on a {{budget}} budget, day by day."
    )

    /** Adds the [EXAMPLES] to [prompts] (newest first), skipping any already saved. */
    fun withExamples(prompts: List<SavedPrompt>, idPrefix: String): List<SavedPrompt> =
        EXAMPLES.foldIndexed(prompts) { index, list, text -> PromptLibrary.add(list, text, id = "$idPrefix-$index") }

    /** "topic" -> "Topic", "target_language" -> "Target language", "due-date" -> "Due date". */
    fun label(name: String): String {
        val words = name.replace('_', ' ').replace('-', ' ').trim().replace(whitespace, " ")
        return words.replaceFirstChar { it.uppercaseChar() }
    }
}
