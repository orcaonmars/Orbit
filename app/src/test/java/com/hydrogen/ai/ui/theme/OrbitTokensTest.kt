package com.hydrogen.ai.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitTokensTest {
    @Test fun nightMatchesTheDesktopDeskAndSignal() {
        val night = OrbitPalettes.of(dark = true)
        assertEquals(OrbitPalettes.Night, night)
        assertEquals(Color(0xFF111315), night.bg)
        assertEquals(Color(0xFF15181B), night.sidebar)
        assertEquals(Color(0xFF1B1E22), night.surface)
        assertEquals(Color(0xFF202428), night.raised)
        assertEquals(Color(0xFF272B30), night.surface2)
        assertEquals(Color(0xFF343A40), night.line)
        assertEquals(Color(0xFF6E747B), night.fieldLine)
        assertEquals(Color(0xFFECEEF0), night.text)
        assertEquals(Color(0xFFA6ADB4), night.muted)
        assertEquals(Color(0xFF8E959D), night.faint)
        assertEquals(Color(0xFFFF8A80), night.negative)
        assertEquals(Color(0xFF6FCF8E), night.positive)
        assertEquals(Color(0xFFFFC53D), night.accent)
        assertEquals(night.accent, night.accentFill)
        assertEquals(Color(0xFF111315), night.onAccent)
    }

    @Test fun spacingFollowsStudioScale() {
        val tokens = OrbitSpacing()
        assertEquals(listOf(2, 4, 8, 12, 16, 20, 24, 32, 48).map { it.dp },
            listOf(tokens.xxs, tokens.xs, tokens.s, tokens.m, tokens.l,
                tokens.xl, tokens.xxl, tokens.xxxl, tokens.huge))
    }

    @Test fun shapesUseConsistentCorners() {
        val tokens = OrbitShapeTokens()
        assertEquals(RoundedCornerShape(6.dp), tokens.xs)
        assertEquals(RoundedCornerShape(10.dp), tokens.m)
        assertEquals(RoundedCornerShape(16.dp), tokens.l)
        assertEquals(RoundedCornerShape(20.dp), tokens.xl)
        assertEquals(tokens.xl, tokens.materialShapes().extraLarge)
        assertEquals(RoundedCornerShape(percent = 50), tokens.pill)
    }

    @Test fun columnsHaveFourWidths() {
        assertEquals(listOf(420, 560, 640, 720).map { it.dp }, with(OrbitWidths()) { listOf(prose, sheet, page, chat) })
    }

    @Test fun shortMotionIsOrderedAndNeverOvershoots() {
        val motion = OrbitMotionTokens()
        assertTrue(motion.fastMs in 1 until motion.followMs)
        assertTrue(motion.followMs <= motion.standardMs)
        assertTrue(motion.standardMs < motion.panelMs && motion.panelMs <= 220)
        assertEquals(listOf(0, 100, 128, 150, 200, 300), listOf(motion.instantMs, motion.fastMs, motion.followMs,
            motion.standardMs, motion.panelMs, motion.sheetMs))
        val samples = (0..100).map { motion.standardEasing.transform(it / 100f) }
        assertTrue(samples.all { it in 0f..1f })
        assertTrue(samples.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test fun removingMotionAlsoRemovesTheScrollAndPanelDelays() {
        val motion = OrbitMotionTokens(reduced = true)
        assertEquals(0, motion.tap<Float>().durationMillis)
        assertEquals(0, motion.enter<Float>().durationMillis)
        assertEquals(0, motion.panel<Float>().durationMillis)
        assertEquals(0, motion.followMs)
        assertEquals(0, motion.sheetMs)
    }

    @Test fun typographyReusesExistingAccessibleScale() {
        assertEquals(16.sp, OrbitTypography.bodyLarge.fontSize)
        assertEquals(26.sp, OrbitTypography.bodyLarge.lineHeight)
        assertEquals(28.sp, OrbitTypography.headlineMedium.fontSize)
    }

    @Test fun surfaceContainerHierarchyPreservesDepthAndContrast() {
        for (accent in OrbitAccents.all) {
            val palettes = listOf(
                OrbitPalettes.of(dark = true, pureBlack = false, accent = accent),
                OrbitPalettes.of(dark = true, pureBlack = true, accent = accent),
                OrbitPalettes.of(dark = false, pureBlack = false, accent = accent)
            )
            for (palette in palettes) {
                val scheme = orbitColorScheme(palette)
                assertEquals(palette.raised, scheme.surfaceContainerHigh)
                if (palette.dark) {
                    val levels = listOf(
                        scheme.surfaceContainerLowest.luminance(),
                        scheme.surfaceContainerLow.luminance(),
                        scheme.surfaceContainer.luminance(),
                        scheme.surfaceContainerHigh.luminance(),
                        scheme.surfaceContainerHighest.luminance()
                    )
                    for (i in 0 until levels.lastIndex) {
                        assertTrue(levels[i] < levels[i + 1])
                    }
                }
                assertTrue(contrastRatio(scheme.onSurface, scheme.surfaceContainerHigh) >= 4.5f)
                assertTrue(contrastRatio(scheme.onSurfaceVariant, scheme.surfaceContainerHigh) >= 4.5f)
                assertTrue(contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5f)
                assertTrue(contrastRatio(scheme.onError, scheme.error) >= 4.5f)
                assertTrue(contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f)
                assertTrue(contrastRatio(scheme.onErrorContainer, scheme.errorContainer) >= 4.5f)
            }
        }
    }

    @Test fun everyTitleIsSemiBoldSchibstedGroteskAndCodeIsCommitMono() {
        assertEquals((-0.3).sp, OrbitTypography.headlineSmall.letterSpacing)
        assertTrue(OrbitTypography.headlineSmall.letterSpacing.isSpecified)
        assertTrue(OrbitTypography.headlineMedium.letterSpacing.isSpecified)
        with(OrbitTypography) {
            for (style in listOf(displayLarge, displayMedium, displaySmall, headlineLarge, headlineMedium, headlineSmall, titleLarge)) {
                assertEquals(OrbitFonts.Sans, style.fontFamily)
                assertEquals(FontWeight.SemiBold, style.fontWeight)
            }
            for (style in listOf(bodyLarge, bodyMedium, bodySmall, labelLarge, labelMedium, labelSmall, titleMedium, titleSmall)) {
                assertEquals(OrbitFonts.Sans, style.fontFamily)
            }
            assertEquals(OrbitFonts.Mono, OrbitCodeStyle.fontFamily)
        }
        assertTrue(OrbitTypography.headlineSmall.lineHeight.value > OrbitTypography.headlineSmall.fontSize.value)
        assertTrue(OrbitTypography.headlineMedium.lineHeight.value > OrbitTypography.headlineMedium.fontSize.value)
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val l1 = maxOf(a.luminance(), b.luminance())
        val l2 = minOf(a.luminance(), b.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }
}
