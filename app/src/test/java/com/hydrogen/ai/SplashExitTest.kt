package com.hydrogen.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SplashExitTest {
    private var motion = true
    private var listener: ((String) -> Unit)? = null
    private val removed = mutableListOf<String>()
    private val faded = mutableListOf<String>()

    private fun launch() {
        configureSplashExit<String>({ motion }, { listener = it }, { removed += it }, { faded += it })
    }

    @Test fun noMotionAtLaunchLeavesTheStartingWindowWithTheSystem() {
        motion = false
        launch()
        assertNull("The platform transfers a surface when an exit listener is registered", listener)
    }

    @Test fun normalMotionStillFadesTheProvidedScreen() {
        launch()
        checkNotNull(listener)("first screen")
        assertEquals(listOf("first screen"), faded)
        assertEquals(emptyList<String>(), removed)
    }

    @Test fun turningMotionOffWhileLoadingRemovesTheAlreadyTransferredScreen() {
        launch()
        motion = false
        checkNotNull(listener)("first screen")
        assertEquals(listOf("first screen"), removed)
        assertEquals(emptyList<String>(), faded)
    }
}
