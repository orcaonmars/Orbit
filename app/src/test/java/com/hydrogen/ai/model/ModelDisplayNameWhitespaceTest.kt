package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelDisplayNameWhitespaceTest {
    @Test fun slashesAndWhitespaceOnlyReadAsPlaceholder() {
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of("/ /"))
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of("///   ///"))
        assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of("\\ \t \\"))
    }

    @Test fun whitespaceAroundSeparatorsAndLatestTagIsTrimmed() {
        assertEquals("gemma-3", ModelDisplayName.of("models/ gemma-3 "))
        assertEquals("gemma-3", ModelDisplayName.of("models/gemma-3 /"))
        assertEquals("gemma-3", ModelDisplayName.of("models/gemma-3 :latest"))
    }

    @Test fun bareLatestTagIsPreserved() {
        assertEquals(":latest", ModelDisplayName.of("models/ :latest"))
    }
}
