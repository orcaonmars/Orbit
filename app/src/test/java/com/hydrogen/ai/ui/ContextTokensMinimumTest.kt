package com.hydrogen.ai.ui

import com.hydrogen.ai.model.HydrogenDefaults
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextTokensMinimumTest {
    @Test
    fun settingsRefusesAContextBudgetBelowWhatOrbitStores() {
        assertFalse(contextTokensAllowed(null))
        assertFalse(contextTokensAllowed(0))
        assertFalse(contextTokensAllowed(2_048))
        assertFalse(contextTokensAllowed(HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS - 1))
        assertTrue(contextTokensAllowed(HydrogenDefaults.MIN_CONTEXT_BUDGET_TOKENS))
        assertTrue(contextTokensAllowed(8_192))
    }
}
