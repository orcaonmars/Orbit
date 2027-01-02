package com.hydrogen.ai.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.hydrogen.ai.model.AccentId
import com.hydrogen.ai.model.ContrastPolicy

/**
 * Graphite surfaces, cool neutral text and one accent, shared with Pagoda Desktop. UI code reads them through
 * [OrbitTheme.colors]; the Material color scheme is derived from the same tokens so stock components match.
 */
@Immutable
data class OrbitPalette(
    val dark: Boolean,
    /** Window and chat background. */
    val bg: Color,
    /** Drawer. */
    val sidebar: Color,
    /** Cards, menus, dialogs. */
    val surface: Color,
    /** Pressed and selected rows, the + button, quiet circles. */
    val surface2: Color,
    /** The composer. */
    val raised: Color,
    /** Your message bubble. */
    val bubble: Color,
    /** Code block body. */
    val code: Color,
    /** Dividers, card edges, the horizon arc, the voice ring at rest. */
    val line: Color,
    /** Borders of text fields and other controls: 3:1 against every surface, unlike [line]. */
    val fieldLine: Color,
    val text: Color,
    /** Long replies and documents: a touch softer than [text] at night, the same on Paper. */
    val textReading: Color,
    /** Secondary text and icons. */
    val muted: Color,
    /** Hints, timestamps, placeholders, the footer. */
    val faint: Color,
    /** Links, focus, the orbit indicator, the waveform. */
    val accent: Color,
    /** The sun button and primary button fill. */
    val accentFill: Color,
    /** Icons and text on [accentFill]. */
    val onAccent: Color,
    /** Selected chips, the active mode pill. */
    val accentSoft: Color,
    val positive: Color,
    val negative: Color,
    /** Setup-needed status text. Orange, because amber is the accent. */
    val warning: Color,
    /** Behind added and removed lines of a change. The words on them stay [text], and each line keeps its + or -. */
    val diffAdd: Color,
    val diffRemove: Color,
    val scrim: Color
)

/** One accent choice: the accent, its fill and the color drawn on it, for Night and for Paper. */
@Immutable
data class OrbitAccent(
    val name: String,
    val nightAccent: Color,
    val nightFill: Color,
    val nightOn: Color,
    val paperAccent: Color,
    val paperFill: Color,
    val paperOn: Color
)

object OrbitAccents {
    // Amber text would be 1.5:1 on Paper, so text there is #8A5A00. The fill stays amber, with an edge (accentEdge).
    val Signal = OrbitAccent("Signal", Color(0xFFFFC53D), Color(0xFFFFC53D), Color(0xFF111315), Color(0xFF8A5A00), Color(0xFFFFC53D), Color(0xFF15181B))
    // Paper Sun text accent is #9A520A (not the first draft's #A65A0A) so links also pass 4.5:1 on surface-2, and
    // its on-accent is dark like Night's: white on #C46F12 was only 3.73:1, #1D1405 is 4.88:1.
    val Sun = OrbitAccent("Sun", Color(0xFFDDA77F), Color(0xFFDDA77F), Color(0xFF24160C), Color(0xFF9A520A), Color(0xFFC46F12), Color(0xFF1D1405))
    // #5FD0BF is only 1.7:1 on Paper, so text there is the darker #0F6B63 and fills are #0F766E with white on top.
    val Tide = OrbitAccent("Tide", Color(0xFF5FD0BF), Color(0xFF5FD0BF), Color(0xFF04201C), Color(0xFF0F6B63), Color(0xFF0F766E), Color.White)
    val Nebula = OrbitAccent("Nebula", Color(0xFFB9A2FF), Color(0xFFB9A2FF), Color(0xFF1A1033), Color(0xFF6142C2), Color(0xFF6D4ACF), Color.White)
    val Ember = OrbitAccent("Ember", Color(0xFFFF8F70), Color(0xFFFF8F70), Color(0xFF2A0C04), Color(0xFFA8401F), Color(0xFFB4472A), Color.White)
    val Glacier = OrbitAccent("Glacier", Color(0xFF8DBDFF), Color(0xFF8DBDFF), Color(0xFF06182F), Color(0xFF2457B5), Color(0xFF2F64C9), Color.White)

    val all: List<OrbitAccent> = listOf(Signal, Tide, Sun, Nebula, Ember, Glacier)

    /** The accent of a new install. */
    val Default: OrbitAccent = of(AccentId.DEFAULT)

    /** The static accent for [id]. Wallpaper has no fixed colour, so it is Sun here; [resolve] reads the wallpaper. */
    fun of(id: AccentId): OrbitAccent = when (id) {
        AccentId.WALLPAPER -> Sun
        AccentId.SIGNAL -> Signal
        AccentId.TIDE -> Tide
        AccentId.SUN -> Sun
        AccentId.NEBULA -> Nebula
        AccentId.EMBER -> Ember
        AccentId.GLACIER -> Glacier
    }
}

/**
 * Resolves an accent choice to colours. Wallpaper takes the system's primary colour for each theme (Android 12+) and
 * keeps it only when labels remain readable on both the page and selected rows; otherwise Sun.
 */
fun resolveAccent(context: Context, id: AccentId): OrbitAccent {
    if (id != AccentId.WALLPAPER) return OrbitAccents.of(id)
    if (Build.VERSION.SDK_INT < 31) return OrbitAccents.Sun
    val nightPrimary = dynamicDarkColorScheme(context).primary
    val paperPrimary = dynamicLightColorScheme(context).primary
    return wallpaperAccent(nightPrimary, paperPrimary)
}

internal fun wallpaperAccent(nightPrimary: Color, paperPrimary: Color): OrbitAccent {
    if (!OrbitPalettes.Night.supports(nightPrimary) || !OrbitPalettes.Paper.supports(paperPrimary)) {
        return OrbitAccents.Sun
    }
    return OrbitAccent(
        name = "Wallpaper",
        nightAccent = nightPrimary,
        nightFill = nightPrimary,
        nightOn = onColorFor(nightPrimary),
        paperAccent = paperPrimary,
        paperFill = paperPrimary,
        paperOn = onColorFor(paperPrimary)
    )
}

// A wallpaper accent that reads on the page can disappear on an already raised, tinted selection.
private fun OrbitPalette.supports(primary: Color): Boolean {
    val selected = primary.copy(alpha = accentSoft.alpha).compositeOver(surface2)
    return ContrastPolicy.meetsAa(primary.toArgb(), bg.toArgb()) &&
        ContrastPolicy.meetsAa(primary.toArgb(), selected.toArgb())
}

private fun onColorFor(fill: Color): Color {
    val onBlack = ContrastPolicy.contrastRatio(Color.Black.toArgb(), fill.toArgb())
    val onWhite = ContrastPolicy.contrastRatio(Color.White.toArgb(), fill.toArgb())
    return if (onBlack >= onWhite) Color.Black else Color.White
}

object OrbitPalettes {
    val Night = OrbitPalette(
        dark = true,
        bg = Color(0xFF111315),
        sidebar = Color(0xFF15181B),
        surface = Color(0xFF1B1E22),
        surface2 = Color(0xFF272B30),
        raised = Color(0xFF202428),
        bubble = Color(0xFF272B30),
        code = Color(0xFF0C0E10),
        line = Color(0xFF343A40),
        fieldLine = Color(0xFF6E747B),
        text = Color(0xFFECEEF0),
        textReading = Color(0xFFDCDFE3),
        muted = Color(0xFFA6ADB4),
        faint = Color(0xFF8E959D),
        accent = OrbitAccents.Default.nightAccent,
        accentFill = OrbitAccents.Default.nightFill,
        onAccent = OrbitAccents.Default.nightOn,
        accentSoft = OrbitAccents.Default.nightFill.copy(alpha = 0.14f),
        positive = Color(0xFF6FCF8E),
        negative = Color(0xFFFF8A80),
        warning = Color(0xFFFF9548),
        diffAdd = Color(0xFF213A2B),
        diffRemove = Color(0xFF4A221D),
        scrim = Color(0xFF080A0C).copy(alpha = 0.68f)
    )

    val Paper = OrbitPalette(
        dark = false,
        bg = Color(0xFFF6F7F8),
        sidebar = Color(0xFFEFF1F3),
        surface = Color.White,
        surface2 = Color(0xFFECEEF0),
        raised = Color.White,
        bubble = Color(0xFFECEEF0),
        code = Color(0xFFF1F3F5),
        line = Color(0xFFDADDE1),
        fieldLine = Color(0xFF7B828A),
        text = Color(0xFF15181B),
        textReading = Color(0xFF15181B),
        muted = Color(0xFF4A5158),
        faint = Color(0xFF5F666E),
        accent = OrbitAccents.Default.paperAccent,
        accentFill = OrbitAccents.Default.paperFill,
        onAccent = OrbitAccents.Default.paperOn,
        accentSoft = OrbitAccents.Default.paperFill.copy(alpha = 0.07f),
        positive = Color(0xFF2F6B3A),
        negative = Color(0xFFB3261E),
        warning = Color(0xFFA34A00),
        diffAdd = Color(0xFFDAFBE1),
        diffRemove = Color(0xFFFFEBE9),
        scrim = Color(0xFF15181B).copy(alpha = 0.38f)
    )

    /** Night on true black, for OLED screens. */
    val Midnight = Night.copy(
        bg = Color.Black,
        sidebar = Color(0xFF0B0C0D),
        surface = Color(0xFF111315),
        surface2 = Color(0xFF1B1E22),
        raised = Color(0xFF15181B),
        bubble = Color(0xFF1B1E22),
        code = Color(0xFF0B0C0D),
        line = Color(0xFF2A2F34)
    )

    fun of(dark: Boolean, pureBlack: Boolean = false, accent: OrbitAccent = OrbitAccents.Default): OrbitPalette {
        val base = when {
            !dark -> Paper
            pureBlack -> Midnight
            else -> Night
        }
        val fill = accent.fillFor(dark)
        return base.copy(
            accent = accent.textFor(dark),
            accentFill = fill,
            onAccent = accent.onFillFor(dark),
            accentSoft = fill.copy(alpha = base.accentSoft.alpha)
        )
    }
}

val LocalOrbitPalette = staticCompositionLocalOf { OrbitPalettes.Night }

object OrbitTheme {
    val colors: OrbitPalette @Composable @ReadOnlyComposable get() = LocalOrbitPalette.current
    val space: OrbitSpacing @Composable @ReadOnlyComposable get() = LocalOrbitSpacing.current
    val icon = OrbitIconSizes()
    val width = OrbitWidths()
    val shapes: OrbitShapeTokens @Composable @ReadOnlyComposable get() = LocalOrbitShapeTokens.current
    val motion: OrbitMotionTokens @Composable @ReadOnlyComposable get() = LocalOrbitMotionTokens.current
    val type: androidx.compose.material3.Typography @Composable @ReadOnlyComposable get() = LocalOrbitTypography.current
}

/**
 * Token colours for the `code` background. Keywords follow the accent, and comments and punctuation use the text tiers.
 * Every one meets WCAG AA (4.5:1) on `code` in Night, Paper and Midnight (see ThemeContrastTest).
 */
internal data class CodePalette(val keyword: Color, val string: Color, val comment: Color, val number: Color, val punctuation: Color)

internal fun codePaletteFor(palette: OrbitPalette) = CodePalette(
    keyword = palette.accent,
    string = if (palette.dark) Color(0xFFABD0A0) else Color(0xFF44702A),
    comment = palette.faint,
    number = if (palette.dark) Color(0xFFE9AB9A) else Color(0xFFA8401F),
    punctuation = palette.muted
)
