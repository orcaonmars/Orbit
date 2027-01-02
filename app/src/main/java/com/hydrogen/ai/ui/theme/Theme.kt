package com.hydrogen.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hydrogen.ai.model.AppearancePrefs

/**
 * The Material color scheme, derived from Pagoda's tokens so stock components (sheets, dialogs, menus, switches,
 * text fields) match the screens drawn with [OrbitTheme.colors].
 *
 * - `primary` and `tertiary` are the text-safe `accent`, not `accent-fill`: Material draws TextButton labels,
 *   links, switches and focused labels in them, and the Paper fills are too light for text. The sun button
 *   draws `accent-fill` itself.
 * - `on-` colors on the accent and on errors are `bg`. Every accent is at least 4.5:1 on `bg` (it is used for
 *   links), and contrast is symmetric, so `bg` reads on every accent too.
 * - Containers are `bg` with a little of the fill (14%) or the error color (18%), with `text` on top.
 *
 * ThemeContrastTest checks the mapped text and control pairs in Night, Paper and Midnight with every accent.
 */
internal fun orbitColorScheme(p: OrbitPalette): ColorScheme {
    val accentContainer = lerp(p.bg, p.accentFill, 0.14f)
    val base = if (p.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = p.accent,
        onPrimary = p.bg,
        primaryContainer = accentContainer,
        onPrimaryContainer = p.text,
        inversePrimary = p.bg,
        secondary = p.muted,
        onSecondary = p.bg,
        secondaryContainer = p.surface2,
        onSecondaryContainer = p.text,
        tertiary = p.accent,
        onTertiary = p.bg,
        tertiaryContainer = accentContainer,
        onTertiaryContainer = p.text,
        background = p.bg,
        onBackground = p.text,
        surface = p.bg,
        onSurface = p.text,
        surfaceVariant = p.surface2,
        onSurfaceVariant = p.muted,
        // Elevated surfaces get a neutral lift, never an accent tint.
        surfaceTint = p.line,
        inverseSurface = p.text,
        inverseOnSurface = p.bg,
        error = p.negative,
        onError = p.bg,
        errorContainer = lerp(p.bg, p.negative, 0.18f),
        onErrorContainer = p.text,
        outline = p.fieldLine,
        outlineVariant = p.line,
        // Material applies its own alpha to the scrim.
        scrim = p.scrim.copy(alpha = 1f),
        surfaceBright = p.surface2,
        surfaceDim = p.bg,
        surfaceContainerLowest = p.bg,
        surfaceContainerLow = p.sidebar,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.raised,
        surfaceContainerHighest = p.surface2
    )
}

/** Every Material text style in [family]; this Material3 version has no single default-family parameter. */
private fun Typography.withFamily(family: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family)
)

private val base = Typography().withFamily(OrbitFonts.Sans)

/**
 * Bundled Schibsted Grotesk throughout. Greetings, empty states and page titles are at weight 600.
 * Sizes are sp / line height. The reply style is bodyLarge (16/26), the UI style bodyMedium
 * (15/21), labels are labelMedium (13/18) and captions bodySmall (12/16). labelLarge and
 * labelSmall are not for screens: only stock Material components read them. Code uses [OrbitFonts.Mono] at 13.5/20.
 */
internal val OrbitTypography = base.copy(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.SemiBold),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
    displaySmall = base.displaySmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = base.headlineSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineMedium = base.headlineMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.28).sp
    ),
    titleLarge = base.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    bodyLarge = base.bodyLarge.copy(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 26.sp, letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
    bodySmall = base.bodySmall.copy(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp)
)

/** Monospaced blocks follow the same font scale as the rest of the document. */
internal val OrbitCodeStyle = OrbitTypography.bodyMedium.copy(
    fontFamily = OrbitFonts.Mono, fontSize = 13.5.sp, lineHeight = 20.sp
)

/** For a technical report that is read once. */
internal val OrbitCodeSmall = OrbitCodeStyle.copy(fontSize = 12.sp, lineHeight = 18.sp)

/** Current appearance plus a way to change it, for the Appearance sheet. Null in previews and tests. */
@Immutable
data class AppearanceController(
    val prefs: AppearancePrefs,
    val onChange: (AppearancePrefs) -> Unit
)

val LocalAppearanceController = compositionLocalOf<AppearanceController?> { null }

@Composable
fun HydrogenAITheme(
    appearance: AppearancePrefs = AppearancePrefs(),
    darkTheme: Boolean = appearance.isDark(isSystemInDarkTheme()),
    controller: AppearanceController? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val palette = remember(darkTheme, appearance.pureBlack, appearance.accent) {
        OrbitPalettes.of(dark = darkTheme, pureBlack = appearance.pureBlack, accent = resolveAccent(context, appearance.accent))
    }
    val scheme = remember(palette) { orbitColorScheme(palette) }
    val shapes = remember { OrbitShapeTokens() }
    val spacing = remember { OrbitSpacing() }
    val haptics = rememberGatedHaptics(appearance.haptics)
    CompositionLocalProvider(
        LocalHapticFeedback provides haptics,
        LocalOrbitPalette provides palette,
        LocalOrbitSpacing provides spacing,
        LocalOrbitShapeTokens provides shapes,
        LocalOrbitMotionTokens provides rememberOrbitMotion(),
        LocalOrbitTypography provides OrbitTypography,
        LocalAppearanceController provides controller
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = remember(shapes) { shapes.materialShapes() },
            typography = OrbitTypography,
            content = content
        )
    }
}
