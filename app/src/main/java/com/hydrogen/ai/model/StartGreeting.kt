package com.hydrogen.ai.model

/**
 * Words for the empty chat (docs/ORBIT_DESIGN.md, "Empty state"). Pure so it can be tested
 * without a clock: callers pass the local hour of the day.
 */
object StartGreeting {

    /** One of these sits under the greeting, picked once per new chat. */
    val SUBLINES: List<String> = listOf(
        "What are we working on?",
        "Where should we start?",
        "Ask me anything, or add a photo."
    )

    /** "Good morning" and friends by local hour. Adds ", name" when a first name is known, except late at night. */
    enum class Period { MORNING, AFTERNOON, EVENING, LATE }
    fun greeting(hour: Int, firstName: String? = null, format: (Period, String?) -> String = { period, name ->
        val base = when (period) {
            Period.MORNING -> "Good morning"
            Period.AFTERNOON -> "Good afternoon"
            Period.EVENING -> "Good evening"
            Period.LATE -> "Still up?"
        }
        if (name == null) base else "$base, $name"
    }): String {
        val h = Math.floorMod(hour, 24)
        val base = when (h) {
            in 5..11 -> Period.MORNING
            in 12..17 -> Period.AFTERNOON
            in 18..22 -> Period.EVENING
            else -> return format(Period.LATE, null)
        }
        val name = firstName?.trim()?.takeIf { it.isNotEmpty() }?.let { trimmed ->
            val count = minOf(MAX_NAME_LENGTH, Character.codePointCount(trimmed, 0, trimmed.length))
            val end = Character.offsetByCodePoints(trimmed, 0, count)
            trimmed.substring(0, end)
        }
        return format(base, name)
    }

    private const val MAX_NAME_LENGTH = 24
}
