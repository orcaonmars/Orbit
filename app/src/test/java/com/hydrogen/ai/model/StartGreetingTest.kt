package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartGreetingTest {

    @Test
    fun greetingFollowsTheLocalHour() {
        assertEquals("Still up?", StartGreeting.greeting(4))
        assertEquals("Good morning", StartGreeting.greeting(5))
        assertEquals("Good morning", StartGreeting.greeting(11))
        assertEquals("Good afternoon", StartGreeting.greeting(12))
        assertEquals("Good afternoon", StartGreeting.greeting(17))
        assertEquals("Good evening", StartGreeting.greeting(18))
        assertEquals("Good evening", StartGreeting.greeting(22))
        assertEquals("Still up?", StartGreeting.greeting(23))
        assertEquals("Still up?", StartGreeting.greeting(0))
    }

    @Test
    fun outOfRangeHoursWrapInsteadOfFailing() {
        assertEquals("Good morning", StartGreeting.greeting(24 + 9))
        assertEquals("Good evening", StartGreeting.greeting(-4))
    }

    @Test
    fun aFirstNameIsAddedExceptLateAtNight() {
        assertEquals("Good morning, Sam", StartGreeting.greeting(9, "Sam"))
        assertEquals("Good evening, Sam", StartGreeting.greeting(20, "  Sam  "))
        assertEquals("Still up?", StartGreeting.greeting(2, "Sam"))
        assertEquals("Good afternoon", StartGreeting.greeting(14, "   "))
        assertEquals("Good afternoon", StartGreeting.greeting(14, null))
        val long = "A".repeat(60)
        assertEquals("Good afternoon, " + "A".repeat(24), StartGreeting.greeting(14, long))
    }

    @Test
    fun theNameCapIsTwentyFourCharactersAppliedAfterTrimming() {
        val exact = "B".repeat(24)
        assertEquals("Good morning, $exact", StartGreeting.greeting(9, exact))
        assertEquals("Good morning, $exact", StartGreeting.greeting(9, "   $exact   "))
        assertEquals("Good morning, $exact", StartGreeting.greeting(9, exact + "C"))
    }

    @Test
    fun theNameCapPreservesSupplementaryCharacters() {
        val capped = "A".repeat(23) + "\uD842\uDFB7"
        assertEquals("Good morning, $capped", StartGreeting.greeting(9, capped))
        assertEquals("Good morning, $capped", StartGreeting.greeting(9, "  ${capped}B  "))
    }

    @Test
    fun sublinesAreShortPlainAndNotShouty() {
        assertTrue(StartGreeting.SUBLINES.isNotEmpty())
        StartGreeting.SUBLINES.forEach { line ->
            assertTrue(line, line.length <= 40)
            assertFalse(line, line.contains('!'))
            assertFalse(line, line.contains('—'))
        }
    }
}
