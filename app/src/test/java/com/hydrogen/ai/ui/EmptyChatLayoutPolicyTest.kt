package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyChatLayoutPolicyTest {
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
        assertTrue(firstRun.showHero)
        assertTrue(firstRun.heroSizeDp < 196)
        assertFalse(EmptyChatLayoutPolicy.resolve(479f, 1f, false, false, false, false).showHero)
        assertFalse(EmptyChatLayoutPolicy.resolve(780f, 1.5f, false, false, false, false).showHero)
        assertFalse(firstRun.showPromptCards)
    }

    @Test fun reducedMotionDisablesCardEntranceTiming() {
        assertEquals(0L, EmptyChatLayoutPolicy.cardEntranceDelayMs(2, reducedMotion = true))
        assertEquals(0, EmptyChatLayoutPolicy.cardEntranceDurationMs(reducedMotion = true, standardLongMs = 500))
        assertTrue(
            EmptyChatLayoutPolicy.cardEntranceDelayMs(2, reducedMotion = false) >
                EmptyChatLayoutPolicy.cardEntranceDelayMs(0, reducedMotion = false)
        )
        assertEquals(500, EmptyChatLayoutPolicy.cardEntranceDurationMs(reducedMotion = false, standardLongMs = 500))
    }
}
