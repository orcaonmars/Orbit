package com.hydrogen.ai.desktop

/**
 * The optional US-dollar spending cap a phone can send with a shared-folder Fleet task. Orbit Desktop enforces it as a
 * hard cap for the whole task and accepts US$0.01 to US$1,000 (docs/PROTOCOL.md in orbit-desktop).
 */
internal object FleetSpendCap {
    const val MIN_USD = 0.01
    const val MAX_USD = 1000.0

    /** True when the field is empty (no cap) or holds an amount Orbit Desktop accepts. */
    fun valid(text: String): Boolean = text.isBlank() || parse(text) != null

    /** The cap to send, or null for an empty or unusable field. */
    fun parse(text: String): Double? {
        val cleaned = text.trim().removePrefix("US$").removePrefix("$").trim().replace(',', '.')
        if (cleaned.isEmpty() || !Regex("""\d{1,4}(\.\d{1,2})?|\.\d{1,2}""").matches(cleaned)) return null
        return cleaned.toDoubleOrNull()?.takeIf { it in MIN_USD..MAX_USD }
    }
}
