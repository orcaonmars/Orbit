package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class KeyboardSpaceTest {
    private var android: Int? = 0
    private var compose = 0
    private var asked = 0
    private var due = false
    private var answers = true
    private val space = KeyboardSpace({ android }, { compose }, { asked++; if (answers) compose = android!! }) { due = true }

    private fun runChecks(): Int {
        var runs = 0
        while (due) { due = false; space.check(); runs++ }
        return runs
    }

    @Test fun aMissedCloseIsAskedForUntilTheSpaceIsGone() {
        compose = 934
        answers = false
        space.onLayout()
        due = false
        space.check()
        assertEquals(1, asked)
        answers = true
        runChecks()
        assertEquals(0, compose)
        assertFalse(due)
    }

    @Test fun anAnimationThatEndsByItselfAsksForNothing() {
        android = 934
        space.onLayout()
        compose = 934
        runChecks()
        assertEquals(0, asked)
    }

    @Test fun nothingIsAskedWhileBothAgree() {
        repeat(3) { space.onLayout() }
        assertFalse(due)
    }

    @Test fun itStopsWhenAskingDoesNotHelp() {
        compose = 934
        answers = false
        space.onLayout()
        assertEquals(KeyboardSpace.MAX_ASKS, runChecks())
        space.onLayout()
        assertFalse(due)
    }
}
