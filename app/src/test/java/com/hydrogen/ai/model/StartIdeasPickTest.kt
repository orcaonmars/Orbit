package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartIdeasPickTest {
    @Test fun catalogHasEightIdeasOneForEachKind() {
        assertEquals(
            listOf("trip", "summarize", "explain", "writing", "reply", "ideas", "learn", "decide"),
            StartIdeas.ALL.map { it.id }
        )
        assertEquals(StartIdea.Kind.values().toSet(), StartIdeas.ALL.map { it.kind }.toSet())
        assertEquals(StartIdea.Kind.values().size, StartIdeas.ALL.size)
    }

    @Test fun zeroCountGivesNothingAndDefaultIsThree() {
        assertTrue(StartIdeas.pick(7L, 0).isEmpty())
        assertEquals(StartIdeas.pick(7L, 3), StartIdeas.pick(7L))
    }

    @Test fun fullCountIsAPermutationOfTheCatalog() {
        for (seed in listOf(0L, 1L, -1L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            val all = StartIdeas.pick(seed, StartIdeas.ALL.size)
            assertEquals(StartIdeas.ALL.size, all.size)
            assertEquals(StartIdeas.ALL.toSet(), all.toSet())
        }
    }

    @Test fun smallerCountsArePrefixesOfTheSameShuffle() {
        for (seed in 0L..20L) {
            val full = StartIdeas.pick(seed, StartIdeas.ALL.size)
            for (count in 0..StartIdeas.ALL.size) {
                assertEquals(full.take(count), StartIdeas.pick(seed, count))
            }
        }
    }

    @Test fun pickingNeverReordersTheCatalogItself() {
        val before = StartIdeas.ALL.toList()
        StartIdeas.pick(123L, StartIdeas.ALL.size)
        StartIdeas.pick(456L)
        assertEquals(before, StartIdeas.ALL)
    }

    @Test fun differentSeedsDoNotAlwaysLeadWithTheSameIdea() {
        val leaders = (0L until 50L).map { StartIdeas.pick(it, 1).single().id }.toSet()
        assertTrue(leaders.toString(), leaders.size > 1)
    }
}
