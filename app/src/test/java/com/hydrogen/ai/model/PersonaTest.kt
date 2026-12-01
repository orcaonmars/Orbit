package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaTest {

    @Test
    fun personasAreUniqueCompleteAndFitTheInstructionLimit() {
        assertEquals(Personas.all.size, Personas.all.map { it.id }.toSet().size)
        assertEquals(Personas.all.size, Personas.all.map { it.name }.toSet().size)
        Personas.all.forEach { p ->
            assertTrue(p.name.isNotBlank() && p.tagline.isNotBlank() && p.greeting.isNotBlank())
            assertEquals("instructions of ${p.id} must survive normalization", p.instructions,
                SystemPromptPolicy.normalize(p.instructions))
            assertTrue(p.instructions.length <= SystemPromptPolicy.MAX_LENGTH)
            // Names must fit a chip on a 320dp phone.
            assertTrue(p.name.length <= 12)
        }
    }

    @Test
    fun everyPersonaHasFourDistinctStartersWithKnownIcons() {
        Personas.all.forEach { p ->
            assertEquals("${p.id} needs a full 2x2 grid", 4, p.starters.size)
            assertEquals(4, p.starters.map { it.title }.toSet().size)
            p.starters.forEach { s ->
                assertTrue(s.title.isNotBlank() && s.hint.isNotBlank() && s.prompt.isNotBlank())
                // Titles share a half-width card on a 320dp phone.
                assertTrue("${s.title} too long", s.title.length <= 12)
                assertTrue("unknown icon ${s.icon}", s.icon in Personas.STARTER_ICONS)
                // The prompt is a draft the user finishes, so it must leave room to type.
                assertTrue(s.prompt.endsWith(" ") || s.prompt.endsWith("\n") || s.prompt.endsWith("."))
            }
        }
    }

    @Test
    fun matchingFindsThePersonaFromAChatsInstructions() {
        Personas.all.forEach { p ->
            assertEquals(p, Personas.matching(p.instructions))
            assertEquals(p, Personas.matching("  ${p.instructions}\n"))
            assertEquals(p, Personas.byId(p.id))
        }
        assertNull(Personas.matching(""))
        assertNull(Personas.matching("   "))
        assertNull(Personas.matching("Answer like a pirate."))
        assertNull(Personas.byId("nope"))
    }

    @Test
    fun customInstructionsAreNeverMistakenForAPersona() {
        assertFalse(Personas.hasCustomInstructions(""))
        assertFalse(Personas.hasCustomInstructions(Personas.all.first().instructions))
        assertTrue(Personas.hasCustomInstructions("Answer like a pirate."))
        assertTrue(Personas.hasCustomInstructions(Personas.all.first().instructions + " Also be brief."))
    }

    @Test
    fun importedPersonasAreRecognizedButNeverShadowABuiltIn() {
        val imported = Persona(
            id = "release-notes",
            name = "Releases",
            tagline = "Changelogs, fast",
            greeting = "What shipped?",
            instructions = "You are a concise release-notes writer. Summarize changes as short bullet points."
        )
        // Without the imported list the text is the user's own; with it, the chat is using that persona.
        assertNull(Personas.matching(imported.instructions))
        assertTrue(Personas.hasCustomInstructions(imported.instructions))
        assertEquals(imported, Personas.matching("  ${imported.instructions}\n", listOf(imported)))
        assertFalse(Personas.hasCustomInstructions(imported.instructions, listOf(imported)))
        // An import that copies a built-in's instructions must not take over that built-in.
        val tutor = Personas.byId("tutor")!!
        val copy = imported.copy(id = "fake-tutor", instructions = tutor.instructions)
        assertEquals(tutor, Personas.matching(tutor.instructions, listOf(copy)))
    }
}
