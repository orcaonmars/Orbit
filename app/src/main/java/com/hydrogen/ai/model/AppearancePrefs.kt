package com.hydrogen.ai.model

/** Follow the phone, or force one theme. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

/**
 * Pagoda's accent choices (docs/ORBIT_DESIGN.md, section 3). Each one is contrast-tested in Night, Paper and
 * Midnight (see ThemeContrastTest); order is the picker order.
 */
enum class AccentId(val label: String) {
    /** Android 12+ only: the system's wallpaper colour, or Sun when it cannot be read as text on Pagoda's backgrounds. */
    WALLPAPER("Wallpaper"),
    SIGNAL("Signal"),
    TIDE("Tide"),
    SUN("Sun"),
    NEBULA("Nebula"),
    EMBER("Ember"),
    GLACIER("Glacier");

    companion object {
        /** The accent of a new install. A saved choice always wins, and an updated phone keeps [BEFORE] (AppearanceStore). */
        val DEFAULT = SIGNAL

        /** What Pagoda 1.1 and older showed someone who never chose an accent. */
        val BEFORE = SUN

        /** Accents saved by builds before the Pagoda redesign, mapped to the closest new one. */
        internal val LEGACY: Map<String, AccentId> = mapOf(
            "HYDROGEN" to SUN,
            "OCEAN" to TIDE,
            "AURORA" to TIDE,
            "SUNSET" to EMBER,
            "ORCHID" to NEBULA,
            "GRAPHITE" to GLACIER
        )

        fun fromStored(name: String?): AccentId? =
            values().firstOrNull { it.name == name } ?: LEGACY[name]
    }
}

/**
 * How Pagoda looks. Stored by name so reordering or adding values never shifts saved choices,
 * and an unknown or corrupted value falls back to the default instead of crashing.
 */
data class AppearancePrefs(
    /** Night on a new install. A phone that already had Pagoda keeps following the system (AppearanceStore). */
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accent: AccentId = AccentId.DEFAULT,
    /** Pure black backgrounds for OLED screens; only affects the dark theme. */
    val pureBlack: Boolean = false,
    /** Light taps on send, selection and errors. On by default; the switch turns every tap off. */
    val haptics: Boolean = true,
    /** Show local questions under completed replies. This is never a provider setting. */
    val followUpQuestions: Boolean = true,
    /** Voice chat covers the screen with the ring. Off, it is a bar under the chat. */
    val voiceFullScreen: Boolean = VOICE_FULL_SCREEN
) {
    fun isDark(systemDark: Boolean): Boolean = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    companion object {
        const val VOICE_FULL_SCREEN = false

        /** Recover each malformed preference independently, preserving valid saved choices. */
        internal fun parseStoredValues(
            themeMode: Any?, accent: Any?, pureBlack: Any?, haptics: Any? = null, followUpQuestions: Any? = null,
            voiceFullScreen: Any? = null
        ): AppearancePrefs = parse(
            themeMode as? String, accent as? String, pureBlack as? Boolean ?: false,
            haptics as? Boolean ?: true, followUpQuestions as? Boolean ?: true,
            voiceFullScreen as? Boolean ?: VOICE_FULL_SCREEN
        )

        fun parse(
            themeMode: String?, accent: String?, pureBlack: Boolean, haptics: Boolean = true, followUpQuestions: Boolean = true,
            voiceFullScreen: Boolean = VOICE_FULL_SCREEN
        ): AppearancePrefs = AppearancePrefs(
            themeMode = ThemeMode.values().firstOrNull { it.name == themeMode } ?: ThemeMode.DARK,
            accent = AccentId.fromStored(accent) ?: AccentId.DEFAULT,
            pureBlack = pureBlack,
            haptics = haptics,
            followUpQuestions = followUpQuestions,
            voiceFullScreen = voiceFullScreen
        )
    }
}
