package com.hydrogen.ai.model

/**
 * Words and sky position for the empty chat (docs/ORBIT_DESIGN.md, "Empty state"). Pure so it can be tested
 * without a clock: callers pass the local hour or minute of the day.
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

    /**
     * Where the dot sits on the horizon arc. [fraction] runs 0 (left end) to 1 (right end) through the top.
     * By day the sun rises at 06:00 on the left, peaks at 12:00 and sets at 18:00 on the right. By night the
     * moon takes the same path from 18:00 to 06:00.
     */
    data class SkyPosition(val fraction: Float, val day: Boolean)

    fun skyPosition(minuteOfDay: Int): SkyPosition {
        val m = Math.floorMod(minuteOfDay, MINUTES_PER_DAY)
        return if (m in SUNRISE until SUNSET) {
            SkyPosition((m - SUNRISE) / HALF_DAY.toFloat(), day = true)
        } else {
            SkyPosition(Math.floorMod(m - SUNSET, MINUTES_PER_DAY) / HALF_DAY.toFloat(), day = false)
        }
    }

    private const val MAX_NAME_LENGTH = 24
    private const val MINUTES_PER_DAY = 24 * 60
    private const val HALF_DAY = 12 * 60
    private const val SUNRISE = 6 * 60
    private const val SUNSET = 18 * 60
}
