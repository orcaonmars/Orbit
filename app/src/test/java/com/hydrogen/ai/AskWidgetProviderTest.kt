package com.hydrogen.ai

import com.hydrogen.ai.model.QuickAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AskWidgetProviderTest {

    @Test
    fun widgetQuickActionsHaveDistinctOrdinalsAndIntentActions() {
        val actions = listOf(QuickAction.NEW_CHAT, QuickAction.ASK_PHOTO, QuickAction.VOICE)
        assertEquals(actions.size, actions.map { it.ordinal }.toSet().size)
        assertEquals(actions.size, actions.map { it.intentAction }.toSet().size)
        actions.forEach { assertTrue(it.intentAction.isNotBlank()) }
    }
}
