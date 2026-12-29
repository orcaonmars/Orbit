package com.hydrogen.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileInitialsTest {
    @Test fun keepsTheFirstTwoWordsAndLeavesAnEmptyProfileBlank() {
        assertEquals("", profileInitials(" \t "))
        assertEquals("AL", profileInitials("  ada \t lovelace byron "))
        assertEquals("李", profileInitials("李梅"))
        assertEquals("AL", profileInitials("ada\u00a0lovelace"))
        assertEquals("ßL", profileInitials("ßeta Liu"))
    }

    @Test fun keepsTheWholeFirstLetterWhenItUsesMoreThanOneCodeUnit() {
        assertEquals("E\u0301L", profileInitials("e\u0301va Liu"))
        assertEquals("\uD801\uDC00L", profileInitials("\uD801\uDC28ra Lee"))
        assertEquals("A\uD840\uDC00", profileInitials("Ana \uD840\uDC00"))
    }
}
