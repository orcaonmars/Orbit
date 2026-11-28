package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CustomPersonaLibraryUniqueIdTest {

    private fun sampleShared(name: String, instructions: String): SharedPersona =
        PersonaShareCodec.fromPersona(Personas.all.first()).copy(name = name, instructions = instructions)

    @Test
    fun createFailsOnDuplicateId() {
        val first = sampleShared("Alpha", "Help with alpha tasks.")
        val second = sampleShared("Beta", "Help with beta tasks.")
        val initial = CustomPersonaLibrary.create(emptyList(), first, "custom-1").getOrThrow()

        val duplicate = CustomPersonaLibrary.create(initial, second, "custom-1")

        assertTrue(duplicate.isFailure)
        assertTrue(duplicate.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun addThrowsOnDuplicateId() {
        val first = sampleShared("Alpha", "Help with alpha tasks.")
        val second = sampleShared("Beta", "Help with beta tasks.")
        val initial = CustomPersonaLibrary.add(emptyList(), first, "custom-1")

        try {
            CustomPersonaLibrary.add(initial, second, "custom-1")
            fail("Expected IllegalArgumentException for duplicate id")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun distinctIdsRoundTripThroughEncodeAndDecode() {
        val first = sampleShared("Alpha", "Help with alpha tasks.")
        val second = sampleShared("Beta", "Help with beta tasks.")
        val withFirst = CustomPersonaLibrary.create(emptyList(), first, "custom-1").getOrThrow()
        val library = CustomPersonaLibrary.create(withFirst, second, "custom-2").getOrThrow()

        val encoded = CustomPersonaLibrary.encode(library)
        val decoded = CustomPersonaLibrary.decode(encoded)

        assertEquals(library, decoded)
    }
}
