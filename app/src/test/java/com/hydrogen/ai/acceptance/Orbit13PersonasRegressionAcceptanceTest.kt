package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaDraft
import com.hydrogen.ai.model.PersonaEditor
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.Personas
import com.hydrogen.ai.model.SharedPersona
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit13PersonasRegressionAcceptanceTest {

    private val chefDraft = PersonaDraft(name = "Chef", instructions = "You are a friendly chef.")

    private val shortWords = listOf("Ant", "Bee", "Cat", "Dog", "Elk")

    private fun saved(name: String, instructions: String = "Be $name.") =
        PersonaEditor.build(chefDraft.copy(name = name, instructions = instructions)).getOrThrow()

    private fun fullLibrary(): List<Persona> =
        (1..CustomPersonaLibrary.MAX_PERSONAS).map { PersonaShareCodec.toPersona(saved("P$it"), "custom-$it") }

    @Test
    fun exactlyTheStarterLimitBuildsWhenBlankFieldsSitBetweenThem() {
        val filled = shortWords.take(PersonaShareCodec.MAX_STARTERS)
        val fields = filled.flatMap { listOf("", it, "   ") }

        val built = PersonaEditor.build(chefDraft.copy(starterPrompts = fields)).getOrThrow()

        assertEquals(filled, built.starters.map { it.prompt })
        assertEquals(filled, built.starters.map { it.title })
    }

    @Test
    fun oneStarterOverTheLimitIsRefusedWithTheLimitMessageEvenAmongBlankFields() {
        val filled = shortWords.take(PersonaShareCodec.MAX_STARTERS + 1)
        val fields = filled.flatMap { listOf(" ", it, "") }

        val result = PersonaEditor.build(chefDraft.copy(starterPrompts = fields))

        assertEquals(
            "Add at most ${PersonaShareCodec.MAX_STARTERS} conversation starters.",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun starterTitlesThatDifferOnlyByCaseCountAsDuplicates() {
        val built = PersonaEditor.build(chefDraft.copy(starterPrompts = listOf("Plan dinner", "PLAN DINNER"))).getOrThrow()

        assertEquals(listOf("Plan dinner", "Idea 2"), built.starters.map { it.title })
        assertEquals("PLAN DINNER", built.starters[1].prompt)
        assertEquals("", built.starters[1].hint)
    }

    @Test
    fun longFirstWordsCutToTheSameTitleAreRenamed() {
        val first = "a".repeat(40) + "x"
        val second = "a".repeat(40) + "y"

        val built = PersonaEditor.build(chefDraft.copy(starterPrompts = listOf(first, second))).getOrThrow()

        val cut = "a".repeat(PersonaShareCodec.MAX_STARTER_TITLE - 1) + "…"
        assertEquals(listOf(cut, "Idea 2"), built.starters.map { it.title })
        assertEquals(listOf(first, second), built.starters.map { it.prompt })
    }

    @Test
    fun updatingAMissingAssistantReportsThatBeforeCheckingTheEdit() {
        val library = CustomPersonaLibrary.create(emptyList(), saved("Chef"), "custom-1").getOrThrow()
        val invalidEdit = SharedPersona(name = "", instructions = "Be nobody.")

        assertEquals(
            "This assistant no longer exists.",
            CustomPersonaLibrary.update(library, "custom-gone", invalidEdit).exceptionOrNull()?.message
        )
        assertEquals(
            "The persona needs a name.",
            CustomPersonaLibrary.update(library, "custom-1", invalidEdit).exceptionOrNull()?.message
        )
    }

    @Test
    fun fullLibraryReportsTheMostSpecificProblemBeforeTheCap() {
        val full = fullLibrary()

        assertEquals(
            "Custom persona id already exists: custom-3",
            CustomPersonaLibrary.create(full, saved("Fresh"), "custom-3").exceptionOrNull()?.message
        )
        assertEquals(
            "The persona needs a name.",
            CustomPersonaLibrary.create(full, SharedPersona(name = "", instructions = "Be new."), "custom-new")
                .exceptionOrNull()?.message
        )
        assertEquals(
            "You already have an assistant called P3.",
            CustomPersonaLibrary.create(full, saved("P3"), "custom-new").exceptionOrNull()?.message
        )
        assertEquals(
            "You can keep up to ${CustomPersonaLibrary.MAX_PERSONAS} assistants. Remove one first.",
            CustomPersonaLibrary.create(full, saved("Fresh"), "custom-new").exceptionOrNull()?.message
        )
    }

    @Test
    fun removedAssistantsIdCanBeReusedForANewAssistantPlacedFirst() {
        var library = CustomPersonaLibrary.create(emptyList(), saved("Chef"), "custom-1").getOrThrow()
        library = CustomPersonaLibrary.create(library, saved("Baker"), "custom-2").getOrThrow()
        library = CustomPersonaLibrary.remove(library, "custom-1")

        val reused = CustomPersonaLibrary.create(library, saved("Florist", "Arrange flowers."), "custom-1").getOrThrow()

        assertEquals(listOf("custom-1", "custom-2"), reused.map { it.id })
        assertEquals("Florist", reused.first().name)
        assertEquals("custom-1", Personas.matching("Arrange flowers.", reused)?.id)
        assertTrue(Personas.hasCustomInstructions("Be Chef.", reused))
    }

    @Test
    fun savingMoreThanTheCapKeepsOnlyTheFirstAssistantsOnReload() {
        val oversized = (1..CustomPersonaLibrary.MAX_PERSONAS + 1)
            .map { PersonaShareCodec.toPersona(saved("P$it"), "custom-$it") }

        val reloaded = CustomPersonaLibrary.decode(CustomPersonaLibrary.encode(oversized))

        assertEquals(oversized.take(CustomPersonaLibrary.MAX_PERSONAS), reloaded)
    }
}
