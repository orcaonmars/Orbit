package com.hydrogen.ai.model

import com.hydrogen.ai.ui.memorySectionLabel
import com.hydrogen.ai.ui.memoryStatusSummary
import com.hydrogen.ai.ui.visibleMemoryItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioMemorySearchTest {
    @Test fun pinningRoundTripsWithoutChangingOtherNotes() {
        val notes = listOf(MemoryItem("a", "First note", 1), MemoryItem("b", "Second note", 2))
        val updated = UserMemory.setPinned(notes, "a", true)
        assertTrue(updated.first().pinned)
        assertEquals(notes[1], updated[1])
        assertEquals(updated, UserMemory.decode(UserMemory.encode(updated)))
        assertEquals(notes, UserMemory.setPinned(updated, "a", false))
        assertTrue(UserMemory.systemBlock(updated)!!.indexOf("First note") < UserMemory.systemBlock(updated)!!.indexOf("Second note"))
    }

    @Test fun searchIsLocalAccentInsensitiveAndStable() {
        val items = listOf(MemoryItem("a", "Caf\u00e9 in Paris", 1), MemoryItem("b", "Paris metro", 2), MemoryItem("c", "Tea", 3))
        assertEquals(items.take(2), UserMemory.search(items, " PARIS "))
        assertEquals(items.take(1), UserMemory.search(items, "cafe paris"))
        assertEquals(items, UserMemory.search(items, " "))
        assertTrue(UserMemory.search(items, "missing").isEmpty())
        assertEquals(3, items.size)
    }

    @Test fun statusSummaryReflectsEnabledStateCountsAndPins() {
        assertEquals("On: no notes saved yet.", memoryStatusSummary(0, 0, enabled = true))
        assertEquals("Off: paused and no notes saved.", memoryStatusSummary(0, 0, enabled = false))
        assertEquals("On: 1 note added to every chat.", memoryStatusSummary(1, 0, enabled = true))
        assertEquals("On: 3 notes (1 pinned) added to every chat.", memoryStatusSummary(3, 1, enabled = true))
        assertEquals("Off: 2 notes (2 pinned) kept on device, not sent.", memoryStatusSummary(2, 2, enabled = false))
    }

    @Test fun sectionLabelSwitchesBetweenSavedAndMatchingCounts() {
        assertEquals("Saved notes (3 of ${UserMemory.MAX_ITEMS})", memorySectionLabel(3, 3, ""))
        assertEquals("Saved notes (3 of ${UserMemory.MAX_ITEMS})", memorySectionLabel(3, 3, "   "))
        assertEquals("Matching notes (1 of 3)", memorySectionLabel(3, 1, "paris"))
    }

    @Test fun visibleItemsKeepPinnedFirstAndPreserveEditingItem() {
        val items = listOf(
            MemoryItem("a", "First note", 1, pinned = false),
            MemoryItem("b", "Pinned Paris note", 2, pinned = true),
            MemoryItem("c", "Tea note", 3, pinned = false)
        )
        assertEquals(listOf("b", "a", "c"), visibleMemoryItems(items, "", null).map { it.id })
        assertEquals(listOf("b"), visibleMemoryItems(items, "paris", null).map { it.id })
        assertEquals(listOf("b", "c"), visibleMemoryItems(items, "paris", editingId = "c").map { it.id })
    }
}
