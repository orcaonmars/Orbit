package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaDraft
import com.hydrogen.ai.model.PersonaEditor
import com.hydrogen.ai.model.Personas
import com.hydrogen.ai.model.SharedPersona
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Orbit13PersonasContractAcceptanceTest {

    private val chefRules = "Speak like a cheerful ship's cook."
    private val bakerRules = "Answer every question as a patient village baker."

    private val chefDraft = PersonaDraft(name = "Chef", instructions = chefRules)
    private val bakerDraft = PersonaDraft(name = "Baker", instructions = bakerRules)

    private fun built(draft: PersonaDraft): SharedPersona = PersonaEditor.build(draft).getOrThrow()

    private fun libraryOf(vararg entries: Pair<PersonaDraft, String>): List<Persona> {
        var list = emptyList<Persona>()
        entries.forEach { (draft, id) -> list = CustomPersonaLibrary.create(list, built(draft), id).getOrThrow() }
        return list
    }

    @Test
    fun createdAssistantIsRecognizedInItsChatAndNotOverwritten() {
        val library = libraryOf(chefDraft to "custom-1")

        assertEquals("custom-1", Personas.matching(chefRules, library)?.id)
        assertEquals("custom-1", Personas.matching("  $chefRules\n", library)?.id)
        assertFalse(Personas.hasCustomInstructions(chefRules, library))
        // Without the library the same text reads as user-written and must be protected.
        assertNull(Personas.matching(chefRules))
        assertTrue(Personas.hasCustomInstructions(chefRules))
    }

    @Test
    fun editingInstructionsMovesTheChatMatchToTheNewText() {
        val library = libraryOf(chefDraft to "custom-1", bakerDraft to "custom-2")
        assertEquals(listOf("custom-2", "custom-1"), library.map { it.id })

        val newRules = "Cook only vegetarian dishes."
        val updated = CustomPersonaLibrary.update(library, "custom-1", built(chefDraft.copy(instructions = newRules))).getOrThrow()

        assertEquals(listOf("custom-2", "custom-1"), updated.map { it.id })
        assertSame(library[0], updated[0])
        assertEquals("Chef", updated[1].name)
        assertEquals("custom-1", Personas.matching(newRules, updated)?.id)
        assertNull(Personas.matching(chefRules, updated))
        assertTrue(Personas.hasCustomInstructions(chefRules, updated))
    }

    @Test
    fun removingAnAssistantLeavesItsChatInstructionsAsUserWritten() {
        val library = libraryOf(chefDraft to "custom-1", bakerDraft to "custom-2")

        assertEquals(library, CustomPersonaLibrary.remove(library, "custom-missing"))

        val remaining = CustomPersonaLibrary.remove(library, "custom-1")
        assertEquals(listOf("custom-2"), remaining.map { it.id })
        assertNull(Personas.matching(chefRules, remaining))
        assertTrue(Personas.hasCustomInstructions(chefRules, remaining))
        assertEquals("custom-2", Personas.matching(bakerRules, remaining)?.id)
    }

    @Test
    fun renamingFreesTheOldNameForANewAssistant() {
        val library = libraryOf(chefDraft to "custom-1")
        val renamed = CustomPersonaLibrary.update(library, "custom-1", built(chefDraft.copy(name = "Head chef"))).getOrThrow()
        assertEquals(listOf("Head chef"), renamed.map { it.name })

        val withNewChef = CustomPersonaLibrary.create(renamed, built(chefDraft.copy(instructions = bakerRules)), "custom-2").getOrThrow()
        assertEquals(listOf("custom-2", "custom-1"), withNewChef.map { it.id })
        assertEquals(listOf("Chef", "Head chef"), withNewChef.map { it.name })

        val clash = CustomPersonaLibrary.create(withNewChef, built(chefDraft.copy(name = "head chef")), "custom-3")
        assertEquals("You already have an assistant called head chef.", clash.exceptionOrNull()?.message)
    }

    @Test
    fun failedUpdatesExplainTheProblemAndKeepTheLibrary() {
        val library = libraryOf(chefDraft to "custom-1", bakerDraft to "custom-2")

        assertEquals(
            "You already have an assistant called baker.",
            CustomPersonaLibrary.update(library, "custom-1", built(chefDraft.copy(name = "baker"))).exceptionOrNull()?.message
        )
        assertEquals(
            "You already have an assistant called coder.",
            CustomPersonaLibrary.update(library, "custom-1", built(chefDraft.copy(name = "coder"))).exceptionOrNull()?.message
        )
        assertEquals(
            "The persona needs instructions.",
            CustomPersonaLibrary.update(library, "custom-1", SharedPersona(name = "Chef", instructions = "\n")).exceptionOrNull()?.message
        )
        assertEquals(
            "This assistant no longer exists.",
            CustomPersonaLibrary.update(library, "custom-gone", built(chefDraft)).exceptionOrNull()?.message
        )
        assertEquals(listOf("Baker", "Chef"), library.map { it.name })
        assertEquals("custom-1", Personas.matching(chefRules, library)?.id)
    }

    @Test
    fun fullLibraryAcceptsANewAssistantOnlyAfterOneIsRemoved() {
        var library = emptyList<Persona>()
        (1..CustomPersonaLibrary.MAX_PERSONAS).forEach {
            library = CustomPersonaLibrary.create(library, built(PersonaDraft(name = "P$it", instructions = "Rule $it.")), "custom-$it").getOrThrow()
        }
        assertEquals(CustomPersonaLibrary.MAX_PERSONAS, library.size)

        val refused = CustomPersonaLibrary.create(library, built(chefDraft), "custom-new")
        assertEquals(
            "You can keep up to ${CustomPersonaLibrary.MAX_PERSONAS} assistants. Remove one first.",
            refused.exceptionOrNull()?.message
        )

        val trimmed = CustomPersonaLibrary.remove(library, "custom-1")
        assertEquals(CustomPersonaLibrary.MAX_PERSONAS - 1, trimmed.size)
        val accepted = CustomPersonaLibrary.create(trimmed, built(chefDraft), "custom-new").getOrThrow()
        assertEquals(CustomPersonaLibrary.MAX_PERSONAS, accepted.size)
        assertEquals("custom-new", accepted.first().id)
        assertTrue(accepted.none { it.id == "custom-1" })
    }

    @Test
    fun savedAssistantReopensInTheEditorWithCleanedFields() {
        val draft = PersonaDraft(
            name = "  Chef ",
            tagline = "  Recipes in minutes ",
            greeting = " Hungry? ",
            instructions = chefRules,
            starterPrompts = listOf("  Write a haiku about the sea ", "", "Suggest a recipe with ")
        )
        val library = CustomPersonaLibrary.create(emptyList(), built(draft), "custom-1").getOrThrow()
        val saved = library.single()

        assertEquals(listOf("Write a haiku", "Suggest a recipe"), saved.starters.map { it.title })
        assertEquals(listOf("about the sea", "with"), saved.starters.map { it.hint })
        assertEquals(
            PersonaDraft(
                name = "Chef",
                tagline = "Recipes in minutes",
                greeting = "Hungry?",
                instructions = chefRules,
                starterPrompts = listOf("Write a haiku about the sea", "Suggest a recipe with")
            ),
            PersonaEditor.fromPersona(saved)
        )
    }

    @Test
    fun clearingTheGreetingWhileRenamingRegeneratesTheDefault() {
        val library = libraryOf(chefDraft to "custom-1")
        assertEquals("Hi, I'm Chef. How can I help?", library.single().greeting)

        val reopened = PersonaEditor.fromPersona(library.single())
        val edited = built(reopened.copy(name = "Baker", greeting = ""))
        val updated = CustomPersonaLibrary.update(library, "custom-1", edited).getOrThrow()

        assertEquals("custom-1", updated.single().id)
        assertEquals("Baker", updated.single().name)
        assertEquals("Hi, I'm Baker. How can I help?", updated.single().greeting)
        assertEquals(PersonaEditor.DEFAULT_TAGLINE, updated.single().tagline)
    }

    @Test
    fun createRefusesReusedAndNonCustomIds() {
        val library = libraryOf(chefDraft to "custom-1")

        val reused = CustomPersonaLibrary.create(library, built(bakerDraft), "custom-1")
        assertEquals("Custom persona id already exists: custom-1", reused.exceptionOrNull()?.message)

        try {
            CustomPersonaLibrary.create(library, built(bakerDraft), "tutor")
            fail("A built-in style id must be rejected")
        } catch (expected: IllegalArgumentException) {
            // Expected: custom ids must carry the custom prefix.
        }
        assertEquals(listOf("custom-1"), library.map { it.id })
        assertTrue(CustomPersonaLibrary.isCustom(library.single().id))
    }
}
