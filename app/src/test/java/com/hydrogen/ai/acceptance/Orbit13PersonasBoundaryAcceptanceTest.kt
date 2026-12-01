package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CustomPersonaLibrary
import com.hydrogen.ai.model.Persona
import com.hydrogen.ai.model.PersonaDraft
import com.hydrogen.ai.model.PersonaEditor
import com.hydrogen.ai.model.PersonaShareCodec
import com.hydrogen.ai.model.Personas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit13PersonasBoundaryAcceptanceTest {

    private val chef = PersonaDraft(name = "Chef", instructions = "You are a friendly chef.")

    private fun saved(name: String, id: String): Persona =
        PersonaShareCodec.toPersona(PersonaEditor.build(chef.copy(name = name)).getOrThrow(), id)

    @Test
    fun shortUnicodeStarterPromptsBecomeWholeTitlesWithNoHint() {
        // Each prompt is at most 14 UTF-16 chars, below the 16-char title that existing tests already show fits.
        val french = "\u00C9cris un po\u00E8me"
        val emoji = "\uD83C\uDF55 pizza night"
        val chinese = "\u5199\u4E00\u9996\u5173\u4E8E\u6D77\u7684\u8BD7"
        listOf(french, emoji, chinese).forEach { prompt ->
            assertEquals(prompt to "", PersonaEditor.splitStarter(prompt))
        }
    }

    @Test
    fun onlyTheFirstLineWithCollapsedSpacingMakesTheTitle() {
        assertEquals(
            "Plan dinner" to "",
            PersonaEditor.splitStarter("\n  Plan\t\tdinner \nwith lots of detail on the next line")
        )
    }

    @Test
    fun singleWordExactlyAtTheTitleLimitStaysWholeAndOneMoreCharacterIsCut() {
        val max = PersonaShareCodec.MAX_STARTER_TITLE
        val fits = "\u00E9".repeat(max)
        assertEquals(fits to "", PersonaEditor.splitStarter(fits))

        val (title, hint) = PersonaEditor.splitStarter("\u00E9".repeat(max + 1))
        assertEquals("\u00E9".repeat(max - 1) + "\u2026", title)
        assertEquals(max, title.length)
        assertEquals("", hint)
    }

    @Test
    fun hintExactlyAtTheHintLimitStaysWholeAndOneMoreCharacterIsShortened() {
        val title = "t".repeat(PersonaShareCodec.MAX_STARTER_TITLE)
        val maxHint = PersonaShareCodec.MAX_STARTER_HINT

        val exact = "h".repeat(maxHint)
        assertEquals(title to exact, PersonaEditor.splitStarter("$title $exact"))

        val (_, cut) = PersonaEditor.splitStarter("$title ${"h".repeat(maxHint + 1)}")
        assertEquals("h".repeat(maxHint - 1) + "\u2026", cut)
        assertEquals(maxHint, cut.length)
    }

    @Test
    fun editorWithOnlyBlankStarterFieldsBuildsWithNoStarters() {
        // More empty fields than the starter limit; blanks must not count toward it.
        val blanks = listOf("", " ", "\t", "\n", " \n\t ", "", "", "  ")
        assertTrue(blanks.size > PersonaShareCodec.MAX_STARTERS)
        val built = PersonaEditor.build(chef.copy(starterPrompts = blanks)).getOrThrow()
        assertTrue(built.starters.isEmpty())
    }

    @Test
    fun whitespaceOnlyTaglineAndGreetingFallBackToDefaults() {
        val built = PersonaEditor.build(chef.copy(tagline = "  \t", greeting = "\n ")).getOrThrow()
        assertEquals(PersonaEditor.DEFAULT_TAGLINE, built.tagline)
        assertEquals("Hi, I'm Chef. How can I help?", built.greeting)
    }

    @Test
    fun defaultGreetingUsesTheTrimmedUnicodeNameAndIsEmptyForBlankNames() {
        assertEquals("", PersonaEditor.defaultGreeting(""))
        assertEquals("", PersonaEditor.defaultGreeting("  \n\t"))
        assertEquals(
            "Hi, I'm Caf\u00E9 \u2615. How can I help?",
            PersonaEditor.defaultGreeting("  Caf\u00E9 \u2615 ")
        )
    }

    @Test
    fun builtStartersAreTrimmedKeepTheirOrderAndUseTheDefaultIcon() {
        val built = PersonaEditor.build(
            chef.copy(starterPrompts = listOf("  Write a haiku about the sea \n", "", "Plan dinner"))
        ).getOrThrow()
        assertEquals(listOf("Write a haiku about the sea", "Plan dinner"), built.starters.map { it.prompt })
        assertEquals(listOf("Write a haiku", "Plan dinner"), built.starters.map { it.title })
        assertTrue(built.starters.all { it.icon == PersonaShareCodec.DEFAULT_ICON })
    }

    @Test
    fun libraryOneShortOfTheCapAcceptsExactlyOneMore() {
        val max = CustomPersonaLibrary.MAX_PERSONAS
        val nearlyFull = (1 until max).map { saved("P$it", "custom-$it") }
        val built = PersonaEditor.build(chef).getOrThrow()

        val full = CustomPersonaLibrary.create(nearlyFull, built, "custom-new").getOrThrow()
        assertEquals(max, full.size)
        assertEquals("custom-new", full.first().id)
        assertEquals(nearlyFull, full.drop(1))

        val refused = CustomPersonaLibrary.create(full, built.copy(name = "Extra"), "custom-extra")
        assertEquals(
            "You can keep up to $max assistants. Remove one first.",
            refused.exceptionOrNull()?.message
        )
    }

    @Test
    fun updateLeavesTheOtherAssistantsUntouched() {
        val a = saved("Chef", "custom-a")
        val b = saved("Baker", "custom-b")
        val c = saved("Grill", "custom-c")
        val edited = PersonaEditor.build(chef.copy(name = "Pastry chef", instructions = "Bake gently.")).getOrThrow()

        val updated = CustomPersonaLibrary.update(listOf(a, b, c), "custom-b", edited).getOrThrow()
        assertEquals(3, updated.size)
        assertSame(a, updated[0])
        assertSame(c, updated[2])
        assertEquals("custom-b", updated[1].id)
        assertEquals("Pastry chef", updated[1].name)
    }

    @Test
    fun customIdPrefixIsExactAndCaseSensitive() {
        assertTrue(CustomPersonaLibrary.isCustom("custom-"))
        assertTrue(CustomPersonaLibrary.isCustom("custom-1"))
        assertFalse(CustomPersonaLibrary.isCustom("Custom-1"))
        assertFalse(CustomPersonaLibrary.isCustom(" custom-1"))
        assertFalse(CustomPersonaLibrary.isCustom(""))
        Personas.all.forEach { assertFalse(CustomPersonaLibrary.isCustom(it.id)) }
    }

    @Test
    fun assistantsSharingInstructionsResolveToTheOneListedFirst() {
        val first = CustomPersonaLibrary.create(emptyList(), PersonaEditor.build(chef).getOrThrow(), "custom-1")
            .getOrThrow()
        val both = CustomPersonaLibrary.create(
            first, PersonaEditor.build(chef.copy(name = "Cook")).getOrThrow(), "custom-2"
        ).getOrThrow()

        assertEquals("custom-2", Personas.matching(chef.instructions, both)?.id)
        assertFalse(Personas.hasCustomInstructions(chef.instructions, both))

        val afterRemove = CustomPersonaLibrary.remove(both, "custom-2")
        assertEquals("custom-1", Personas.matching(chef.instructions, afterRemove)?.id)
        assertFalse(Personas.hasCustomInstructions(chef.instructions, afterRemove))
    }
}
