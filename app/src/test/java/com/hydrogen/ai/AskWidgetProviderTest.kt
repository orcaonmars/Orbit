package com.hydrogen.ai

import android.content.Intent
import com.hydrogen.ai.model.QuickAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AskWidgetProviderTest {

    @Test
    fun launchFlagsIncludeNewTaskClearTopAndSingleTop() {
        val flags = AskWidgetProvider.LAUNCH_FLAGS
        assertNotEquals(0, flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        assertNotEquals(0, flags and Intent.FLAG_ACTIVITY_CLEAR_TOP)
        assertNotEquals(0, flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    @Test
    fun launchFlagsAddNothingBeyondNewTaskClearTopAndSingleTop() {
        val expected = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(expected, AskWidgetProvider.LAUNCH_FLAGS)
    }

    @Test
    fun widgetQuickActionsHaveDistinctOrdinalsAndIntentActions() {
        val actions = listOf(QuickAction.NEW_CHAT, QuickAction.ASK_PHOTO, QuickAction.VOICE)
        assertEquals(actions.size, actions.map { it.ordinal }.toSet().size)
        assertEquals(actions.size, actions.map { it.intentAction }.toSet().size)
        actions.forEach { assertTrue(it.intentAction.isNotBlank()) }
    }
}
