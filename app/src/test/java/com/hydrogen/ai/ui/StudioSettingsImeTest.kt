package com.hydrogen.ai.ui

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioSettingsImeTest {
    @Test fun filteringObservesCompositionOnlyChangesWithoutATextChange() {
        val typing = TextFieldValue("\uC11C", selection = TextRange(1), composition = TextRange(0, 1))
        assertTrue(settingsQueryMatches(typing, "\uC124\uC815"))
        assertFalse(settingsQueryMatches(typing.copy(composition = null), "\uC124\uC815"))
        assertTrue(settingsQueryMatches(TextFieldValue("\uC124\uC815"), "\uC124\uC815"))
    }

    @Test fun middleCompositionDoesNotRelaxTheEndOfTheQuery() {
        val editing = TextFieldValue("\uC11C api", composition = TextRange(0, 1))
        assertFalse(settingsQueryMatches(editing, "\uC124\uC815 API"))
    }

    @Test fun restorationKeepsTextAndSelectionButCommitsTheOldComposition() {
        val typing = TextFieldValue("\uC11C", selection = TextRange(1), composition = TextRange(0, 1))
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saver = TextFieldValue.Saver
        val saved = with(saver) { scope.save(typing) }
        val restored = requireNotNull(saver.restore(requireNotNull(saved)))
        assertEquals(typing.text, restored.text)
        assertEquals(typing.selection, restored.selection)
        assertNull(restored.composition)
        assertTrue(settingsQueryMatches(typing, "\uC124\uC815"))
        assertFalse(settingsQueryMatches(restored, "\uC124\uC815"))
    }
}
