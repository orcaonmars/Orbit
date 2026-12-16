package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class EmptyChatLayoutPolicyTest {
    @Test fun clockRefreshesAtTheMinuteBoundaryWithoutBusyWaiting() {
        assertEquals(60_000L, millisUntilNextMinute(LocalTime.MIDNIGHT))
        assertEquals(1L, millisUntilNextMinute(LocalTime.of(22, 59, 59, 999_999_999)))
        assertEquals(751L, millisUntilNextMinute(LocalTime.of(4, 59, 59, 249_000_000)))
    }

    @Test fun compactLandscapeShrinksHeroAndSpacing() {
        val portrait = EmptyChatLayoutPolicy.resolve(
            maxHeightDp = 780f,
            fontScale = 1.0f,
            configured = true,
            temporary = false,
            hasProject = false,
            showAssistants = false
        )
        val landscape = EmptyChatLayoutPolicy.resolve(
            maxHeightDp = 390f,
            fontScale = 1.0f,
            configured = true,
            temporary = false,
            hasProject = false,
            showAssistants = false
        )
        assertTrue(landscape.heroSizeDp < portrait.heroSizeDp)
        assertTrue(landscape.topSpacerDp < portrait.topSpacerDp)
        assertTrue(landscape.verticalPaddingDp < portrait.verticalPaddingDp)
    }

    @Test fun largeFontScale200ShrinksHeroAndPadding() {
        val normal = EmptyChatLayoutPolicy.resolve(
            maxHeightDp = 780f,
            fontScale = 1.0f,
            configured = true,
            temporary = false,
            hasProject = false,
            showAssistants = false
        )
        val scaled = EmptyChatLayoutPolicy.resolve(
            maxHeightDp = 780f,
            fontScale = 2.0f,
            configured = true,
            temporary = false,
            hasProject = false,
            showAssistants = false
        )
        assertTrue(scaled.heroSizeDp < normal.heroSizeDp)
        assertTrue(scaled.verticalPaddingDp < normal.verticalPaddingDp)
    }

    @Test fun promptCardsRespectModesAndFirstRun() {
        assertTrue(
            EmptyChatLayoutPolicy.resolve(780f, 1.0f, configured = true, temporary = false, hasProject = false, showAssistants = false).showPromptCards
        )
        assertFalse(
            EmptyChatLayoutPolicy.resolve(780f, 1.0f, configured = true, temporary = true, hasProject = false, showAssistants = false).showPromptCards
        )
        assertFalse(
            EmptyChatLayoutPolicy.resolve(780f, 1.0f, configured = true, temporary = false, hasProject = true, showAssistants = false).showPromptCards
        )
        assertFalse(
            EmptyChatLayoutPolicy.resolve(780f, 1.0f, configured = true, temporary = false, hasProject = false, showAssistants = true).showPromptCards
        )
        val firstRun = EmptyChatLayoutPolicy.resolve(780f, 1.0f, configured = false, temporary = false, hasProject = false, showAssistants = false)
        assertTrue(firstRun.heroSizeDp < 196)
        for ((height, scale) in listOf(479f to 1f, 780f to 1.5f, 320f to 2f)) {
            val compact = EmptyChatLayoutPolicy.resolve(height, scale, false, false, false, false)
            assertTrue(compact.heroSizeDp in 1 until firstRun.heroSizeDp)
            assertFalse(compact.showPromptCards)
        }
        assertFalse(firstRun.showPromptCards)
    }
}
