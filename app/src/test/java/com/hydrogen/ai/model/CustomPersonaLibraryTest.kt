package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomPersonaLibraryTest {
    private fun shared(name: String, instructions: String = "Be $name.") = SharedPersona(name = name, instructions = instructions)

    @Test
    fun editorCopyRenameAndDeleteKeepUnicodeNamesAndInstructionMatching() {
        val limit = PersonaShareCodec.MAX_NAME
        val prefix = "a".repeat(limit - 5)
        val name = prefix + "\uD83D\uDE00xyz"
        val draft = PersonaDraft(
            name = name, instructions = "Original rules.",
            starterPrompts = listOf("", "Go \uD83D\uDE00", "   ")
        )
        val built = PersonaEditor.build(draft).getOrThrow()
        val original = CustomPersonaLibrary.create(emptyList(), built, "custom-original").getOrThrow()
        assertTrue(PersonaEditor.build(draft.copy(name = " ")).isFailure)
        assertTrue(CustomPersonaLibrary.create(original, built, "custom-duplicate").isFailure)
        val copy = PersonaEditor.fromPersona(original.single()).copy(instructions = "Copy rules.")
        val copied = CustomPersonaLibrary.add(original, PersonaEditor.build(copy).getOrThrow(), "custom-copy")
        assertEquals(prefix + " (2)", copied.first().name)
        assertEquals(listOf("custom-copy", "custom-original"), copied.map { it.id })
        assertEquals(listOf("Go \uD83D\uDE00"), copied.first().starters.map { it.prompt })
        assertEquals(copied.first(), Personas.matching("Copy rules.", copied))
        assertTrue(!Personas.hasCustomInstructions("Copy rules.", copied))
        val renamed = CustomPersonaLibrary.update(
            copied, "custom-copy",
            PersonaEditor.build(PersonaEditor.fromPersona(copied.first()).copy(name = "Copy \uD83D\uDE00")).getOrThrow()
        ).getOrThrow()
        assertEquals(copied.map { it.id }, renamed.map { it.id })
        assertEquals(original.single(), renamed[1])
        assertEquals(renamed.first(), Personas.matching("Copy rules.", renamed))
        assertTrue(CustomPersonaLibrary.update(renamed, "custom-copy", built).isFailure)
        val remaining = CustomPersonaLibrary.remove(renamed, "custom-copy")
        assertEquals(original, remaining)
        assertNull(Personas.matching("Copy rules.", remaining))
        assertTrue(Personas.hasCustomInstructions("Copy rules.", remaining))
        assertEquals(original.single(), Personas.matching("Original rules.", remaining))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val list = CustomPersonaLibrary.add(emptyList(), shared("Chef").copy(greeting = "Hungry?"), "custom-1")
        assertEquals(list, CustomPersonaLibrary.decode(CustomPersonaLibrary.encode(list)))
    }

    @Test
    fun brokenJsonIsNull() {
        assertNull(CustomPersonaLibrary.decode("{oops"))
    }

    @Test
    fun badEntriesAreDroppedAndGoodOnesKept() {
        val text = """[
            {"id":"tutor","persona":{"name":"Fake","instructions":"x"}},
            {"id":"custom-a","persona":{"name":"Good","instructions":"ok"}},
            {"id":"custom-a","persona":{"name":"Dupe","instructions":"ok"}},
            {"id":"custom-b","persona":{"name":"","instructions":"no name"}}
        ]"""
        assertEquals(listOf("Good"), CustomPersonaLibrary.decode(text)!!.map { it.name })
    }

    @Test
    fun invalidEntryDoesNotHideALaterValidEntryWithTheSameId() {
        val text = """[
            {"id":"custom-a","persona":{"name":"","instructions":"no name"}},
            {"id":"custom-a","persona":{"name":"Good","instructions":"ok"}}
        ]"""
        val decoded = CustomPersonaLibrary.decode(text)!!
        assertEquals(listOf("custom-a"), decoded.map { it.id })
        assertEquals(listOf("Good"), decoded.map { it.name })
    }

    @Test
    fun addPutsNewestFirstAndIgnoresExactDuplicates() {
        var list = CustomPersonaLibrary.add(emptyList(), shared("Chef"), "custom-1")
        list = CustomPersonaLibrary.add(list, shared("Pirate"), "custom-2")
        assertEquals(listOf("Pirate", "Chef"), list.map { it.name })
        assertSame(list, CustomPersonaLibrary.add(list, shared("chef", "Be Chef."), "custom-3"))
    }

    @Test
    fun nameClashesGetANumber() {
        var list = CustomPersonaLibrary.add(emptyList(), shared("Tutor", "Other rules."), "custom-1")
        assertEquals("Tutor (2)", list.first().name)
        list = CustomPersonaLibrary.add(list, shared("Tutor", "Third rules."), "custom-2")
        assertEquals("Tutor (3)", list.first().name)
    }

    @Test
    fun updateKeepsIdAndPositionAndAllowsItsOwnName() {
        var list = CustomPersonaLibrary.add(emptyList(), shared("Chef"), "custom-1")
        list = CustomPersonaLibrary.add(list, shared("Pirate"), "custom-2")
        val edited = CustomPersonaLibrary.update(list, "custom-1", shared("chef", "New rules.")).getOrThrow()
        assertEquals(listOf("custom-2", "custom-1"), edited.map { it.id })
        assertEquals(listOf("Pirate", "chef"), edited.map { it.name })
        assertEquals("New rules.", edited[1].instructions)
        val clash = CustomPersonaLibrary.update(list, "custom-1", shared("pirate"))
        assertTrue(clash.isFailure)
    }

    @Test
    fun capDropsTheOldest() {
        var list = emptyList<Persona>()
        (1..CustomPersonaLibrary.MAX_PERSONAS + 1).forEach { list = CustomPersonaLibrary.add(list, shared("P$it"), "custom-$it") }
        assertEquals(CustomPersonaLibrary.MAX_PERSONAS, list.size)
        assertEquals("P21", list.first().name)
        assertTrue(list.none { it.name == "P1" })
    }

    @Test
    fun removeById() {
        val list = CustomPersonaLibrary.add(emptyList(), shared("Chef"), "custom-1")
        assertTrue(CustomPersonaLibrary.remove(list, "custom-1").isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun addRejectsANonCustomId() {
        CustomPersonaLibrary.add(emptyList(), shared("Chef"), "tutor")
    }

    @Test
    fun matchingFindsCustomPersonas() {
        val list = CustomPersonaLibrary.add(emptyList(), shared("Chef"), "custom-1")
        assertEquals("custom-1", Personas.matching("Be Chef.", list)?.id)
        assertTrue(!Personas.hasCustomInstructions("Be Chef.", list))
        assertTrue(Personas.hasCustomInstructions("Be Chef."))
    }
}
