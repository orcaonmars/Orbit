package com.hydrogen.ai.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionPathRootTest {

    @Test
    fun rootHasNoParent() {
        assertNull(CompanionPathHelper.parentPath("/"))
        assertNull(CompanionPathHelper.parentPath("//"))
        assertNull(CompanionPathHelper.parentPath("\\"))
        assertNull(CompanionPathHelper.parentPath("C:\\"))
    }

    @Test
    fun childOfRootStillGoesUpToRoot() {
        assertEquals("/", CompanionPathHelper.parentPath("/apps"))
        assertEquals(".", CompanionPathHelper.parentPath("apps"))
    }
}
