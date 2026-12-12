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
    @Test fun spacingFollowsStudioScale() {
        val tokens = OrbitSpacing()
        assertEquals(listOf(2, 4, 8, 12, 16, 20, 24, 32, 48).map { it.dp },
            listOf(tokens.xxs, tokens.xs, tokens.s, tokens.m, tokens.l,
                tokens.xl, tokens.xxl, tokens.xxxl, tokens.huge))
    }

    @Test fun shapesUseConsistentCorners() {
        val tokens = OrbitShapeTokens()
        assertEquals(RoundedCornerShape(6.dp), tokens.xs)
        assertEquals(RoundedCornerShape(12.dp), tokens.m)
        assertEquals(RoundedCornerShape(16.dp), tokens.l)
        assertEquals(RoundedCornerShape(28.dp), tokens.xxl)
        assertEquals(RoundedCornerShape(percent = 50), tokens.pill)
    }

    @Test fun motionIsMonotonicAndMatchesDirectorBrief() {
        val tokens = OrbitMotionTokens()
        assertEquals(listOf(120, 220, 350, 500),
            listOf(tokens.fastMs, tokens.standardMs, tokens.emphasizedMs, tokens.longMs))
        assertTrue(tokens.fastMs < tokens.standardMs)
        assertTrue(tokens.dragSpringDampingRatio in 0.85f..0.9f)
        assertTrue(tokens.dragSpringStiffness in 380f..500f)
    }

    @Test fun easingCurvesKeepDirectionalShape() {
        val tokens = OrbitMotionTokens()
        val standardMid = tokens.standardEasing.transform(0.5f)
        val decelerateMid = tokens.emphasizedDecelerate.transform(0.5f)
        val accelerateMid = tokens.emphasizedAccelerate.transform(0.5f)
        assertTrue(standardMid > 0.5f && standardMid < 1f)
        assertTrue(decelerateMid > 0.5f && decelerateMid < 1f)
        assertTrue(accelerateMid > 0f && accelerateMid < 0.5f)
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

    @Test fun typographyHeadlinesInheritBaseAndMaintainReadableLineHeight() {
        assertEquals((-0.3).sp, OrbitTypography.headlineSmall.letterSpacing)
        assertTrue(OrbitTypography.headlineSmall.letterSpacing.isSpecified)
        assertTrue(OrbitTypography.headlineMedium.letterSpacing.isSpecified)
        assertEquals(FontWeight.SemiBold, OrbitTypography.headlineSmall.fontWeight)
        assertEquals(FontWeight.SemiBold, OrbitTypography.headlineMedium.fontWeight)
        assertTrue(OrbitTypography.headlineSmall.lineHeight.value > OrbitTypography.headlineSmall.fontSize.value)
        assertTrue(OrbitTypography.headlineMedium.lineHeight.value > OrbitTypography.headlineMedium.fontSize.value)
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val l1 = maxOf(a.luminance(), b.luminance())
        val l2 = minOf(a.luminance(), b.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }
}
