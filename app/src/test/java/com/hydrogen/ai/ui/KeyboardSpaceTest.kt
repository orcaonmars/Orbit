package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSpaceTest {
    private var height = 0
    private var asked = 0
    private val space = KeyboardSpace({ height }) { asked++ }

    @Test fun aKeyboardThatClosesWhileOrbitStartsIsAskedForAgain() {
        height = 934
        space.onLayout()
        height = 0
        space.onLayout()
        assertEquals(2, asked)
    }

    @Test fun aLayoutWithoutAChangeAsksForNothing() {
        repeat(3) { space.onLayout() }
        assertEquals(0, asked)
        height = 934
        repeat(3) { space.onLayout() }
        assertEquals(1, asked)
    }
}
