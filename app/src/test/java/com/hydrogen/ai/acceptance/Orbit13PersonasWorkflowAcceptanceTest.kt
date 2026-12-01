package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaDraft
import com.hydrogen.ai.model.PersonaEditor
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.Personas
import com.hydrogen.ai.model.SharedPersona
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit13PersonasWorkflowAcceptanceTest {

    private fun saved(name: String, instructions: String, starters: List<String> = emptyList()): SharedPersona =
        PersonaEditor.build(PersonaDraft(name = name, instructions = instructions, starterPrompts = starters)).getOrThrow()

    private fun library(vararg entries: Pair<String, SharedPersona>): List<Persona> {
        var list = emptyList<Persona>()
        entries.forEach { (id, persona) -> list = CustomPersonaLibrary.create(list, persona, id).getOrThrow() }
        return list
    }

    @Test
    fun savingACopyOfABuiltInNeedsItsOwnNameAndTheBuiltInStillOwnsTheChat() {
        val tutor = Personas.byId("tutor")!!
        val copy = saved("Tutor", tutor.instructions)

        val refused = CustomPersonaLibrary.create(emptyList(), copy, "custom-1")
        assertEquals("You already have an assistant called Tutor.", refused.exceptionOrNull()?.message)

        val list = CustomPersonaLibrary.create(emptyList(), copy.copy(name = "My tutor"), "custom-1").getOrThrow()
        assertEquals(listOf("My tutor"), list.map { it.name })
        // The chat header keeps showing the built-in, and a persona pick may still replace the chat's text.
        assertEquals("tutor", Personas.matching(tutor.instructions, list)?.id)
        assertFalse(Personas.hasCustomInstructions(tutor.instructions, list))
    }

    @Test
    fun assistantSavedFromPaddedChatInstructionsOwnsThatChat() {
        val chatPrompt = "  Answer like a pirate.\n\n"
        assertTrue(Personas.hasCustomInstructions(chatPrompt))

        val list = CustomPersonaLibrary.create(emptyList(), saved("Pirate", chatPrompt), "custom-1").getOrThrow()

        assertEquals("custom-1", Personas.matching(chatPrompt, list)?.id)
        assertFalse(Personas.hasCustomInstructions(chatPrompt, list))
        // Without the library the same chat still counts as user-written.
        assertTrue(Personas.hasCustomInstructions(chatPrompt))
    }

    @Test
    fun fullLibraryStillAllowsEditingAnExistingAssistant() {
        val full = (1..CustomPersonaLibrary.MAX_PERSONAS).map {
            PersonaShareCodec.toPersona(saved("P$it", "Be P$it."), "custom-$it")
        }
        val draft = PersonaEditor.fromPersona(full[4]).copy(instructions = "Be calmer.")

        val updated = CustomPersonaLibrary.update(full, "custom-5", PersonaEditor.build(draft).getOrThrow()).getOrThrow()

        assertEquals(full.map { it.id }, updated.map { it.id })
        assertEquals("Be calmer.", updated[4].instructions)
        assertEquals("custom-5", Personas.matching("Be calmer.", updated)?.id)
        val newOne = CustomPersonaLibrary.create(updated, saved("Fresh", "Be fresh."), "custom-new")
        assertEquals(
            "You can keep up to ${CustomPersonaLibrary.MAX_PERSONAS} assistants. Remove one first.",
            newOne.exceptionOrNull()?.message
        )
    }

    @Test
    fun savingAnEditAfterTheAssistantWasRemovedIsRefused() {
        val list = library("custom-1" to saved("Chef", "You are a friendly chef."))
        val openEditor = PersonaEditor.fromPersona(list.single())

        val afterRemove = CustomPersonaLibrary.remove(list, "custom-1")
        val edited = PersonaEditor.build(openEditor.copy(instructions = "Be quick.")).getOrThrow()
        val result = CustomPersonaLibrary.update(afterRemove, "custom-1", edited)

        assertEquals("This assistant no longer exists.", result.exceptionOrNull()?.message)
        assertTrue(afterRemove.isEmpty())
        assertTrue(Personas.hasCustomInstructions("Be quick.", afterRemove))
    }

    @Test
    fun blankingAStarterFieldDropsThatStarterOnSaveAndKeepsTheChatMatch() {
        val instructions = "You are a friendly chef."
        val list = library(
            "custom-a" to saved("Chef", instructions, listOf("Plan dinner for two", "Suggest a recipe with ", "Explain a technique")),
            "custom-b" to saved("Baker", "You bake bread.")
        )
        val chef = list.first { it.id == "custom-a" }
        val draft = PersonaEditor.fromPersona(chef)
        val blanked = draft.copy(starterPrompts = draft.starterPrompts.mapIndexed { i, p -> if (i == 1) "" else p })

        val updated = CustomPersonaLibrary.update(list, "custom-a", PersonaEditor.build(blanked).getOrThrow()).getOrThrow()

        assertEquals(listOf("custom-b", "custom-a"), updated.map { it.id })
        assertEquals(listOf("Plan dinner for two", "Explain a technique"), updated[1].starters.map { it.prompt })
        assertEquals("custom-a", Personas.matching(instructions, updated)?.id)
    }

    @Test
    fun editedLibrarySurvivesSaveAndReload() {
        val list = library(
            "custom-1" to saved("Chef", "You are a friendly chef."),
            "custom-2" to saved("Baker", "You bake bread.")
        )
        val renamed = PersonaEditor.build(PersonaEditor.fromPersona(list[1]).copy(name = "Head chef")).getOrThrow()
        val edited = CustomPersonaLibrary.update(list, "custom-1", renamed).getOrThrow()

        val reloaded = CustomPersonaLibrary.decode(CustomPersonaLibrary.encode(edited))

        assertNotNull(reloaded)
        assertEquals(edited, reloaded)
        assertEquals(listOf("Baker", "Head chef"), reloaded!!.map { it.name })
    }

    @Test
    fun removingABuiltInIdLeavesTheLibraryAndCatalogUnchanged() {
        val list = library("custom-1" to saved("Chef", "You are a friendly chef."))
        val coder = Personas.byId("coder")!!

        val after = CustomPersonaLibrary.remove(list, "coder")

        assertEquals(list, after)
        assertEquals(coder, Personas.byId("coder"))
        assertEquals("coder", Personas.matching(coder.instructions, after)?.id)
        assertFalse(CustomPersonaLibrary.isCustom("coder"))
    }

    @Test
    fun removingAnAssistantFreesItsNameForRenamingAnother() {
        val list = library(
            "custom-1" to saved("Chef", "You are a friendly chef."),
            "custom-2" to saved("Baker", "You bake bread.")
        )
        val chef = list.first { it.id == "custom-1" }
        val rename = PersonaEditor.build(PersonaEditor.fromPersona(chef).copy(name = "baker")).getOrThrow()
        assertTrue(CustomPersonaLibrary.update(list, "custom-1", rename).isFailure)

        val afterRemove = CustomPersonaLibrary.remove(list, "custom-2")
        val updated = CustomPersonaLibrary.update(afterRemove, "custom-1", rename).getOrThrow()

        assertEquals(listOf("custom-1"), updated.map { it.id })
        assertEquals("baker", updated.single().name)
        assertEquals("custom-1", Personas.matching("You are a friendly chef.", updated)?.id)
        assertTrue(Personas.hasCustomInstructions("You bake bread.", updated))
    }
}
